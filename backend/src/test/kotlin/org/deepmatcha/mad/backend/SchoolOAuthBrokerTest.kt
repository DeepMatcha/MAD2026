package org.deepmatcha.mad.backend

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.junit.Assert.*
import org.junit.Test

class SchoolOAuthBrokerTest {
    private val base = "https://login.example.edu/mad/oauth"
    private val state = "a".repeat(43)
    private val verifier = "b".repeat(43)
    private val challenge = "c".repeat(43)

    // The application interceptor supplies every response without opening a network connection.
    private fun broker(body: String = "{}", status: Int = 200, inspect: (Request) -> Unit = {}): SchoolOAuthBroker {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            inspect(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("fixture")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        return SchoolOAuthBroker(base, client)
    }

    private fun assertPost(request: Request, path: String, fields: Map<String, String>) {
        assertEquals("POST", request.method)
        assertEquals(base + path, request.url.toString())
        assertNull(request.header("Authorization"))
        val buffer = Buffer()
        requireNotNull(request.body).writeTo(buffer)
        val actual = JsonParser.parseString(buffer.readUtf8()).asJsonObject
        assertEquals(fields, actual.entrySet().associate { it.key to it.value.asString })
    }

    private fun authorization(builder: HttpUrl.Builder.() -> Unit = {}): HttpUrl =
        "https://eclass3.cau.ac.kr/login/oauth2/auth".toHttpUrl().newBuilder()
            .addQueryParameter("client_id", "100")
            .addQueryParameter("response_type", "code")
            .addQueryParameter("redirect_uri", "$base/callback")
            .addQueryParameter("state", state)
            .apply(builder).build()

    private fun startBody(url: HttpUrl, returnedState: String = state) = JsonObject().apply {
        addProperty("state", returnedState)
        addProperty("authorize_url", url.toString())
    }.toString()

    @Test fun startsWithBodyChallengeAndValidSchoolAuthorization() = runBlocking {
        val url = authorization { addQueryParameter("scope", "url:GET|/api/v1/users/self") }
        val client = broker(startBody(url)) { assertPost(it, "/start", mapOf("challenge" to challenge)) }
        val grant = (client.start(challenge) as ApiResult.Success).data
        assertEquals(state, grant.state)
        assertEquals(url.toString(), grant.url)
    }

    @Test fun rejectsUnexpectedSchoolUrlOrChangedAuthorizationParameters() = runBlocking {
        val rejected = listOf(
            authorization { scheme("http") },
            authorization { host("login.example.edu") },
            authorization { port(444) },
            authorization { encodedPath("/login") },
            authorization { fragment("fragment") },
            authorization { setQueryParameter("state", "d".repeat(43)) },
            authorization { addQueryParameter("state", state) },
            authorization { setQueryParameter("redirect_uri", "https://login.example.edu/callback") },
            authorization { addQueryParameter("redirect_uri", "$base/callback") },
            authorization { setQueryParameter("response_type", "token") },
            authorization { removeAllQueryParameters("client_id") },
            authorization { addQueryParameter("client_id", "100") },
            authorization { addQueryParameter("scope", "one"); addQueryParameter("scope", "two") },
            authorization { addQueryParameter("refresh_token", "fixture-only") },
        )
        for (url in rejected) {
            val result = broker(startBody(url)).start(challenge) as ApiResult.Failure
            assertEquals(url.toString(), ApiErrorCode.PARSE_FAILED, result.code)
        }
        val short = broker(startBody(authorization { setQueryParameter("state", "short") }, "short"))
        assertEquals(ApiErrorCode.PARSE_FAILED, (short.start(challenge) as ApiResult.Failure).code)
    }

    @Test fun pendingCanRetryButDenialAndExpirationAreTerminal() = runBlocking {
        val pending = broker(status = 202).exchange(state, verifier) as ApiResult.Failure
        assertEquals(ApiErrorCode.CONFLICT, pending.code)
        assertEquals("school_login_pending", pending.detail)
        assertTrue(pending.retryable)
        val denied = broker(status = 403).exchange(state, verifier) as ApiResult.Failure
        assertEquals(ApiErrorCode.FORBIDDEN, denied.code)
        assertFalse(denied.retryable)
        val expired = broker(status = 401).refresh("old-refresh") as ApiResult.Failure
        assertEquals(ApiErrorCode.AUTH_EXPIRED, expired.code)
        assertFalse(expired.retryable)
    }

    @Test fun exchangesVerifierInBodyAndHandlesOptionalRefreshRotation() = runBlocking {
        val rotated = """{"access_token":"access","refresh_token":"rotated","expires_in":3600}"""
        val initial = broker(rotated) { assertPost(it, "/exchange", mapOf("state" to state, "verifier" to verifier)) }
        val tokens = (initial.exchange(state, verifier) as ApiResult.Success).data
        assertEquals("access", tokens.accessToken)
        assertEquals("rotated", tokens.refreshToken)
        assertEquals(3600L, tokens.expiresInSeconds)

        val renewal = broker("""{"access_token":"next","expires_in":600}""") {
            assertPost(it, "/refresh", mapOf("refresh_token" to "old-refresh"))
        }
        val renewed = (renewal.refresh("old-refresh") as ApiResult.Success).data
        assertEquals("next", renewed.accessToken)
        assertNull(renewed.refreshToken)
        assertEquals(600L, renewed.expiresInSeconds)
        assertEquals("rotated", (broker(rotated).refresh("old-refresh") as ApiResult.Success).data.refreshToken)
    }

    @Test fun rejectsMalformedTokenResponsesInsteadOfOpeningAnUnusableSession() = runBlocking {
        val invalid = listOf(
            "[]", "not-json",
            """{"access_token":"ok","expires_in":3600}""",
            """{"access_token":7,"refresh_token":"r","expires_in":3600}""",
            """{"access_token":"","refresh_token":"r","expires_in":3600}""",
            """{"access_token":"ok","refresh_token":"","expires_in":3600}""",
            """{"access_token":"ok","refresh_token":"r"}""",
        ) + listOf("0", "-1", "1.2", "\"3600\"", "true", "{}", "9223372036854775808").map { ttl ->
            """{"access_token":"ok","refresh_token":"r","expires_in":$ttl}"""
        }
        for (body in invalid) {
            assertEquals(ApiErrorCode.PARSE_FAILED, (broker(body).exchange(state, verifier) as ApiResult.Failure).code)
        }
        for (value in listOf("7", "\"\"", "null")) {
            val body = """{"access_token":"ok","refresh_token":$value,"expires_in":600}"""
            assertEquals(ApiErrorCode.PARSE_FAILED, (broker(body).refresh("old-refresh") as ApiResult.Failure).code)
        }
    }
}
