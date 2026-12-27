"""WSGI service for MAD's CAU eClass sign-in. No student passwords are accepted."""
import argparse
import base64
from contextlib import closing
from dataclasses import dataclass
import hashlib
import hmac
import http.client
import json
import os
import re
import secrets
import sqlite3
import ssl
import time
from urllib.parse import parse_qs, urlencode, urlsplit
from wsgiref.simple_server import make_server, WSGIRequestHandler


CANVAS_HOST = "eclass3.cau.ac.kr"
APP_CALLBACK = "mad2026://school-login/callback"
STATE_OR_CHALLENGE = re.compile(r"[A-Za-z0-9_-]{43}")
VERIFIER = re.compile(r"[A-Za-z0-9._~-]{43,128}")
TTL = 600
ERRORS = {
    202: "pending", 400: "invalid", 401: "invalid_grant", 403: "denied",
    404: "not_found", 405: "method_not_allowed", 502: "temporarily_unavailable",
    503: "temporarily_unavailable",
}
STATUS = {
    200: "200 OK", 202: "202 Accepted", 303: "303 See Other", 400: "400 Bad Request",
    401: "401 Unauthorized", 403: "403 Forbidden", 404: "404 Not Found",
    405: "405 Method Not Allowed", 502: "502 Bad Gateway", 503: "503 Service Unavailable",
}


class Problem(Exception):
    """Carries a fixed HTTP status, never a credential or provider response body."""
    def __init__(self, status):
        self.status = status


def opaque(value):
    return isinstance(value, str) and 0 < len(value) <= 4096 and all(
        32 < ord(char) < 127 for char in value
    )


def matches(pattern, value):
    return isinstance(value, str) and pattern.fullmatch(value) is not None


@dataclass(frozen=True, repr=False)
class Settings:
    client_id: str
    client_secret: str
    redirect_uri: str
    database: str
    scope: str = ""

    def __post_init__(self):
        url = urlsplit(self.redirect_uri)
        if not (self.client_id and self.client_secret and self.database and
                url.scheme == "https" and url.hostname and url.username is None and
                url.password is None and not url.query and not url.fragment and
                url.path.endswith("/callback")):
            raise ValueError("Invalid school OAuth server configuration")


class Canvas:
    def __init__(self, config):
        self.config = config

    def tokens(self, grant, credential):
        config = self.config
        form = {"grant_type": grant, "client_id": config.client_id,
                "client_secret": config.client_secret, "redirect_uri": config.redirect_uri}
        form["code" if grant == "authorization_code" else "refresh_token"] = credential
        # Direct TLS connection to this university only. http.client never follows redirects.
        conn = http.client.HTTPSConnection(CANVAS_HOST, timeout=8, context=ssl.create_default_context())
        try:
            conn.request("POST", "/login/oauth2/token", urlencode(form).encode("ascii"), {
                "Content-Type": "application/x-www-form-urlencoded", "Accept": "application/json",
            })
            response = conn.getresponse()
            data = response.read(65537)
            if len(data) > 65536:
                raise Problem(502)
            payload = json.loads(data)
            if not isinstance(payload, dict):
                raise Problem(502)
            if response.status != 200:
                if response.status in (400, 401) and payload.get("error") == "invalid_grant":
                    raise Problem(401 if grant == "refresh_token" else 400)
                raise Problem(502)
            access = payload.get("access_token")
            refresh = payload.get("refresh_token", credential if grant == "refresh_token" else None)
            expires = payload.get("expires_in")
            if not (opaque(access) and opaque(refresh) and type(expires) is int and expires > 0):
                raise Problem(502)
            return {"access_token": access, "refresh_token": refresh, "expires_in": expires}
        except (OSError, http.client.HTTPException, ValueError, RecursionError) as exc:
            raise Problem(502) from exc
        finally:
            conn.close()


class Flows:
    def __init__(self, filename, clock):
        self.filename, self.clock = filename, clock
        # Create new databases privately even if the process uses a permissive umask.
        os.close(os.open(filename, os.O_CREAT | os.O_WRONLY, 0o600))
        with closing(self.open()) as db, db:
            db.execute("""CREATE TABLE IF NOT EXISTS flows (
                state TEXT PRIMARY KEY, challenge TEXT NOT NULL, expiry INTEGER NOT NULL,
                phase TEXT NOT NULL, code TEXT)""")
            db.execute("CREATE INDEX IF NOT EXISTS flow_expiry ON flows(expiry)")
            self.purge(db)

    def open(self):
        db = sqlite3.connect(self.filename, timeout=3)
        db.execute("PRAGMA secure_delete=ON")
        return db

    def purge(self, db):
        db.execute("DELETE FROM flows WHERE expiry <= ?", (int(self.clock()),))

    def create(self, challenge):
        state = secrets.token_urlsafe(32)
        with closing(self.open()) as db, db:
            self.purge(db)
            db.execute("INSERT INTO flows VALUES (?,?,?,'pending',NULL)",
                       (state, challenge, int(self.clock()) + TTL))
        return state

    def callback(self, state, code, error):
        phase = "ready" if code else ("denied" if error == "access_denied" else "failed")
        with closing(self.open()) as db, db:
            self.purge(db)
            result = db.execute("UPDATE flows SET phase=?, code=? WHERE state=? AND phase='pending'",
                                (phase, code, state))
        if result.rowcount != 1:
            raise Problem(400)

    def claim(self, state, verifier):
        expected = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode("ascii")).digest()).decode().rstrip("=")
        with closing(self.open()) as db, db:
            db.execute("BEGIN IMMEDIATE")
            self.purge(db)
            row = db.execute("SELECT challenge,phase,code FROM flows WHERE state=?", (state,)).fetchone()
            if not row or not hmac.compare_digest(row[0], expected):
                status = 400
            elif row[1] in ("pending", "working"):
                status = 202
            elif row[1] == "ready":
                db.execute("UPDATE flows SET phase='working', code=NULL WHERE state=?", (state,))
                return row[2]
            else:
                status = 403 if row[1] == "denied" else 502
                db.execute("DELETE FROM flows WHERE state=?", (state,))
        raise Problem(status)

    def finish(self, state, retry_code=None):
        with closing(self.open()) as db, db:
            self.purge(db)
            if retry_code is None:
                db.execute("DELETE FROM flows WHERE state=? AND phase='working'", (state,))
            else:
                db.execute("UPDATE flows SET phase='ready', code=? WHERE state=? AND phase='working'",
                           (retry_code, state))


def json_body(env, keys):
    if env.get("CONTENT_TYPE", "").split(";", 1)[0].strip().lower() != "application/json":
        raise Problem(400)
    try:
        size = int(env.get("CONTENT_LENGTH", ""))
        if not 0 < size <= 8192:
            raise Problem(400)
        data = env["wsgi.input"].read(size)
        if len(data) != size:
            raise Problem(400)
        body = json.loads(data)
    except (ValueError, RecursionError):
        raise Problem(400) from None
    if not isinstance(body, dict) or set(body) != keys:
        raise Problem(400)
    return body


def callback_args(query):
    if len(query) > 8192:
        raise Problem(400)
    try:
        fields = parse_qs(query, max_num_fields=12, keep_blank_values=True)
    except ValueError:
        raise Problem(400) from None
    if any(len(v) != 1 for v in fields.values()):
        raise Problem(400)
    state = fields.get("state", [None])[0]
    code = fields.get("code", [None])[0]
    error = fields.get("error", [None])[0]
    if not matches(STATE_OR_CHALLENGE, state) or (code is None) == (error is None):
        raise Problem(400)
    if not opaque(code if code is not None else error):
        raise Problem(400)
    return state, code, error


class Broker:
    def __init__(self, config, canvas=None, clock=time.time):
        self.config = config
        self.canvas = canvas if canvas is not None else Canvas(config)
        self.flows = Flows(config.database, clock)

    def dispatch(self, env):
        path = env.get("PATH_INFO", "")
        methods = {"/start": "POST", "/callback": "GET", "/exchange": "POST", "/refresh": "POST"}
        if path not in methods:
            raise Problem(404)
        if env.get("REQUEST_METHOD") != methods[path]:
            return 405, {"error": ERRORS[405]}, [("Allow", methods[path])]
        if path == "/callback":
            state, code, error = callback_args(env.get("QUERY_STRING", ""))
            self.flows.callback(state, code, error)
            return 303, None, [("Location", APP_CALLBACK + "?" + urlencode({"state": state}))]
        if env.get("QUERY_STRING"):
            raise Problem(400)
        if path == "/start":
            challenge = json_body(env, {"challenge"})["challenge"]
            if not matches(STATE_OR_CHALLENGE, challenge):
                raise Problem(400)
            state = self.flows.create(challenge)
            params = {"client_id": self.config.client_id, "response_type": "code",
                      "redirect_uri": self.config.redirect_uri, "state": state}
            if self.config.scope:
                params["scope"] = self.config.scope
            return 200, {"state": state, "authorize_url": "https://" + CANVAS_HOST +
                         "/login/oauth2/auth?" + urlencode(params)}, []
        if path == "/refresh":
            token = json_body(env, {"refresh_token"})["refresh_token"]
            if not opaque(token):
                raise Problem(400)
            return 200, self.canvas.tokens("refresh_token", token), []

        data = json_body(env, {"state", "verifier"})
        state, verifier = data["state"], data["verifier"]
        if not matches(STATE_OR_CHALLENGE, state) or not matches(VERIFIER, verifier):
            raise Problem(400)
        code = self.flows.claim(state, verifier)
        try:
            result = self.canvas.tokens("authorization_code", code)
        except Problem as exc:
            self.flows.finish(state, retry_code=code if exc.status >= 500 else None)
            raise
        self.flows.finish(state)
        return 200, result, []

    def __call__(self, environ, start_response):
        try:
            status, payload, headers = self.dispatch(environ)
        except Problem as exc:
            status, payload, headers = exc.status, {"error": ERRORS[exc.status]}, []
        except sqlite3.Error:
            status, payload, headers = 503, {"error": ERRORS[503]}, []
        body = b"" if payload is None else json.dumps(payload).encode("utf-8")
        headers.extend([("Cache-Control", "no-store"), ("Pragma", "no-cache"),
                        ("Referrer-Policy", "no-referrer"), ("Content-Type", "application/json"),
                        ("Content-Length", str(len(body)))])
        start_response(STATUS[status], headers)
        return [body]


def create_app():
    return Broker(Settings(os.environ["CANVAS_CLIENT_ID"], os.environ["CANVAS_CLIENT_SECRET"],
                           os.environ["CANVAS_REDIRECT_URI"], os.environ["SCHOOL_OAUTH_DB"],
                           os.environ.get("CANVAS_SCOPES", "")))


class QuietHandler(WSGIRequestHandler):
    def log_message(self, *_args):
        # The callback request line contains a short-lived authorization code.
        pass


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--purge-expired", action="store_true",
                        help="Remove expired sign-in flows and exit")
    if parser.parse_args().purge_expired:
        Flows(os.environ["SCHOOL_OAUTH_DB"], time.time)
    else:
        with make_server("127.0.0.1", int(os.environ.get("PORT", "8767")), create_app(),
                         handler_class=QuietHandler) as server:
            server.serve_forever()
