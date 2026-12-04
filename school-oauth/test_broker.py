import base64
from concurrent.futures import ThreadPoolExecutor
import hashlib
import http.client
import io
import json
from pathlib import Path
import tempfile
import threading
import unittest
from unittest.mock import MagicMock, patch
from urllib.parse import parse_qs, urlencode, urlsplit

from wsgiref.simple_server import make_server

from broker import APP_CALLBACK, CANVAS_HOST, TTL, Broker, Canvas, Flows, Problem, QuietHandler, Settings


def challenge(verifier):
    return base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).decode().rstrip("=")


class FakeCanvas:
    def __init__(self):
        self.calls = []
        self.fail = None
        self.entered = None
        self.release = None

    def tokens(self, grant, credential):
        self.calls.append((grant, credential))
        if self.entered:
            self.entered.set()
            assert self.release.wait(3)
        if self.fail:
            raise Problem(self.fail)
        return {"access_token": "example", "refresh_token": "placeholder", "expires_in": 3600}


class Tests(unittest.TestCase):
    verifier = "v" * 64

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.db = Path(self.temp.name) / "db"
        self.config = Settings("demo-client", "test-secret", "https://app.example/school/callback",
                               str(self.db), "url:GET|/api/v1/users/self/profile")
        self.clock = 1000
        self.provider = FakeCanvas()
        self.app = Broker(self.config, self.provider, lambda: self.clock)

    def request(self, path, body=None, query="", method=None):
        raw = b"" if body is None else json.dumps(body).encode()
        env = {"REQUEST_METHOD": method or ("GET" if body is None else "POST"), "PATH_INFO": path,
               "QUERY_STRING": query, "CONTENT_LENGTH": str(len(raw)), "CONTENT_TYPE": "application/json",
               "wsgi.input": io.BytesIO(raw)}
        response = []
        out = b"".join(self.app(env, lambda status, headers: response.extend([int(status[:3]), dict(headers)])))
        self.assertEqual(response[1]["Cache-Control"], "no-store")
        return response[0], json.loads(out) if out else None, response[1]

    def start(self):
        status, data, _ = self.request("/start", {"challenge": challenge(self.verifier)})
        self.assertEqual(status, 200)
        target = urlsplit(data["authorize_url"])
        self.assertEqual((target.scheme, target.netloc, target.path), ("https", CANVAS_HOST, "/login/oauth2/auth"))
        params = parse_qs(target.query)
        self.assertEqual(params["state"], [data["state"]])
        self.assertEqual(params["redirect_uri"], [self.config.redirect_uri])
        self.assertEqual(params["client_id"], [self.config.client_id])
        self.assertEqual(params["scope"], [self.config.scope])
        self.assertNotIn(self.config.client_secret, data["authorize_url"])
        return data["state"]

    def callback(self, state, **kw):
        return self.request("/callback", query=urlencode({"state": state, **kw}))

    def exchange(self, state, verifier=None):
        return self.request("/exchange", {"state": state, "verifier": verifier or self.verifier})

    def test_approval_bound_to_verifier_consumed_once_across_restart(self):
        state = self.start()
        self.assertEqual(self.exchange(state)[0], 202)
        status, _, headers = self.callback(state, code="test-code")
        self.assertEqual(status, 303)
        self.assertEqual(headers["Location"], APP_CALLBACK + "?state=" + state)
        self.assertEqual(self.callback(state, code="injected-code")[0], 400)
        self.assertEqual(self.exchange(state, "z" * 64)[0], 400)
        self.app = Broker(self.config, self.provider, lambda: self.clock)
        status, data, _ = self.exchange(state)
        self.assertEqual(status, 200)
        self.assertEqual(data["access_token"], "example")
        self.assertEqual(self.exchange(state)[0], 400)
        self.assertEqual(self.provider.calls, [("authorization_code", "test-code")])
        self.assertEqual(self.db.stat().st_mode & 0o777, 0o600)
        contents = self.db.read_bytes()
        for forbidden in ("test-secret", "example", "placeholder", "test-code", self.verifier):
            self.assertNotIn(forbidden.encode(), contents)

    def test_denial_and_expiry(self):
        state = self.start()
        self.assertEqual(self.callback(state, error="access_denied", error_description="sensitive")[0], 303)
        self.assertEqual(self.exchange(state)[:2], (403, {"error": "denied"}))
        self.assertEqual(self.exchange(state)[0], 400)
        state = self.start()
        self.callback(state, code="test-code")
        self.clock += TTL
        self.assertEqual(self.exchange(state)[0], 400)
        self.assertEqual(self.callback(state, code="injected")[0], 400)
        self.assertEqual(self.provider.calls, [])

    def test_transient_exchange_retries_terminal_failure_consumes(self):
        state = self.start()
        self.callback(state, code="test-code")
        self.provider.fail = 502
        self.assertEqual(self.exchange(state)[0], 502)
        self.provider.fail = None
        self.assertEqual(self.exchange(state)[0], 200)
        state = self.start()
        self.callback(state, code="expired-code")
        self.provider.fail = 400
        self.assertEqual(self.exchange(state)[0], 400)
        self.assertEqual(self.exchange(state)[0], 400)
        self.assertEqual(len(self.provider.calls), 3)

    def test_concurrent_exchange_calls_provider_once(self):
        state = self.start()
        self.callback(state, code="test-code")
        self.provider.entered = threading.Event()
        self.provider.release = threading.Event()
        with ThreadPoolExecutor(2) as pool:
            one = pool.submit(self.exchange, state)
            self.assertTrue(self.provider.entered.wait(3))
            try:
                self.assertEqual(self.exchange(state)[0], 202)
            finally:
                self.provider.release.set()
            self.assertEqual(one.result()[0], 200)
        self.assertEqual(self.exchange(state)[0], 400)
        self.assertEqual(len(self.provider.calls), 1)

    def test_malformed_and_unrecognized_requests(self):
        state = self.start()
        for q in ("state=" + state, "state=" + state + "&code=a&code=b",
                  "state=" + state + "&code=a&error=access_denied", "state=other&code=a"):
            self.assertEqual(self.request("/callback", query=q)[0], 400)
        self.assertEqual(self.request("/start", {"challenge": "x"})[0], 400)
        self.assertEqual(self.request("/start", {"challenge": ["x"]})[0], 400)
        self.assertEqual(self.request("/start", {"password": "test"})[0], 400)
        self.assertEqual(self.request("/start", {"challenge": challenge(self.verifier)}, query="client_id=x")[0], 400)
        self.assertEqual(self.request("/missing")[0], 404)
        self.assertEqual(self.request("/refresh")[0], 405)
        self.assertEqual(self.request("/refresh", {"refresh_token": "x\n"})[0], 400)
        self.assertEqual(self.provider.calls, [])

    def wire(self, response_status, data, grant="refresh_token"):
        conn = MagicMock()
        response = conn.getresponse.return_value
        response.status = response_status
        response.read.return_value = json.dumps(data).encode()
        with patch("broker.http.client.HTTPSConnection", return_value=conn) as opener:
            result = Canvas(self.config).tokens(grant, "sample")
        self.assertEqual(opener.call_args.args, (CANVAS_HOST,))
        args = conn.request.call_args.args
        self.assertEqual(args[:2], ("POST", "/login/oauth2/token"))
        form = parse_qs(args[2].decode())
        self.assertEqual(form["grant_type"], [grant])
        self.assertEqual(form["client_secret"], ["test-secret"])
        self.assertEqual(form["redirect_uri"], [self.config.redirect_uri])
        self.assertEqual(form["code" if grant == "authorization_code" else "refresh_token"], ["sample"])
        self.assertTrue(conn.close.called)
        return result

    def test_refresh_keeps_or_rotates_and_does_not_persist(self):
        for extra, expected in (({}, "sample"), ({"refresh_token": "rotated"}, "rotated")):
            result = self.wire(200, {"access_token": "new", "expires_in": 3600, **extra})
            self.assertEqual(result["refresh_token"], expected)
        self.assertEqual(self.request("/refresh", {"refresh_token": "sample"})[0], 200)
        self.assertEqual(self.provider.calls, [("refresh_token", "sample")])
        self.assertNotIn(b"sample", self.db.read_bytes())

    def test_upstream_errors_and_redirects(self):
        for upstream, fields, grant, expected in [
            (400, {"error": "invalid_grant"}, "refresh_token", 401),
            (400, {"error": "invalid_grant"}, "authorization_code", 400),
            (401, {"error": "invalid_client"}, "refresh_token", 502),
            (302, {"location": "https://elsewhere.example"}, "authorization_code", 502),
            (503, [], "authorization_code", 502),
            (200, {"access_token": "new", "expires_in": 3600}, "authorization_code", 502),
            (200, {"access_token": "new", "expires_in": True}, "refresh_token", 502),
        ]:
            with self.subTest(upstream=upstream, grant=grant, fields=fields), self.assertRaises(Problem) as ctx:
                self.wire(upstream, fields, grant)
            self.assertEqual(ctx.exception.status, expected)

    def test_loopback_wsgi_start_and_callback(self):
        with make_server("127.0.0.1", 0, self.app, handler_class=QuietHandler) as server:
            worker = threading.Thread(target=server.serve_forever, daemon=True)
            worker.start()
            conn = http.client.HTTPConnection("127.0.0.1", server.server_port, timeout=3)
            try:
                conn.request("POST", "/start", json.dumps({"challenge": challenge(self.verifier)}),
                             {"Content-Type": "application/json"})
                response = conn.getresponse()
                self.assertEqual(response.status, 200)
                state = json.load(response)["state"]
                conn.request("GET", "/callback?" + urlencode({"state": state, "code": "test-code"}))
                response = conn.getresponse()
                self.assertEqual(response.status, 303)
                self.assertEqual(response.getheader("Location"), APP_CALLBACK + "?state=" + state)
                self.assertEqual(response.read(), b"")
            finally:
                conn.close()
                server.shutdown()
                worker.join(3)

    def test_idle_purge_removes_expired_authorization_code(self):
        state = self.start()
        self.callback(state, code="test-idle-code")
        self.clock += TTL
        Flows(str(self.db), lambda: self.clock)
        self.assertNotIn(b"test-idle-code", self.db.read_bytes())
        self.assertEqual(self.exchange(state)[0], 400)

    def test_deployment_callback_must_be_https_and_unambiguous(self):
        for uri in ["http://site.example/callback", "https://me@site.example/callback",
                    "https://site.example/callback#code", "https://site.example/callback?x=y"]:
            with self.assertRaises(ValueError):
                Settings("id", "secret", uri, str(self.db))


if __name__ == "__main__":
    unittest.main()
