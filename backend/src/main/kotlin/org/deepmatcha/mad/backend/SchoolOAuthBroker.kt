package org.deepmatcha.mad.backend

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult

class SchoolAuthorization(val state: String, val url: String)

/** The broker holds the registered Canvas developer secret. Only its public base URL is in the app. */
class SchoolOAuthBroker internal constructor(val baseUrl: String, private val calls: Call.Factory) {
    constructor(baseUrl: String) : this(baseUrl, OkHttpClient.Builder()
        .cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(20, TimeUnit.SECONDS).build())

    init {
        val url = requireNotNull(baseUrl.toHttpUrlOrNull())
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() &&
            url.query == null && url.fragment == null &&
            baseUrl == url.toString().removeSuffix("/"))
    }

    suspend fun start(challenge: String): ApiResult<SchoolAuthorization> =
        post("/start", mapOf("challenge" to challenge)) { json ->
            val state = json.string("state")?.takeIf { STATE.matches(it) } ?: return@post null
            val url = json.string("authorize_url")?.toHttpUrlOrNull() ?: return@post null
            if (!url.isHttps || url.host != "eclass3.cau.ac.kr" || url.port != 443 ||
                url.username.isNotEmpty() || url.password.isNotEmpty() || url.fragment != null ||
                url.encodedPath != "/login/oauth2/auth" ||
                !AUTH_FIELDS.containsAll(url.queryParameterNames) || url.queryParameterValues("scope").size > 1 ||
                url.queryParameterValues("state") != listOf(state) ||
                url.queryParameterValues("redirect_uri") != listOf("$baseUrl/callback") ||
                url.queryParameterValues("response_type") != listOf("code") ||
                url.queryParameterValues("client_id").singleOrNull().isNullOrBlank()) return@post null
            SchoolAuthorization(state, url.toString())
        }

    suspend fun exchange(state: String, verifier: String): ApiResult<CanvasOAuthTokens> =
        post("/exchange", mapOf("state" to state, "verifier" to verifier)) { tokens(it, initial = true) }

    suspend fun refresh(token: String): ApiResult<CanvasOAuthTokens> =
        post("/refresh", mapOf("refresh_token" to token)) { tokens(it, initial = false) }

    private fun tokens(json: JsonObject, initial: Boolean): CanvasOAuthTokens? {
        val access = json.string("access_token")?.takeIf { it.isNotBlank() } ?: return null
        val refresh = json.string("refresh_token")?.takeIf { it.isNotBlank() }
        if (refresh == null && (initial || json.has("refresh_token"))) return null
        val ttl = json.get("expires_in")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asString?.toLongOrNull()
            ?.takeIf { it > 0 } ?: return null
        return CanvasOAuthTokens(access, refresh, ttl)
    }

    private suspend fun <T> post(path: String, fields: Map<String, String>, parse: (JsonObject) -> T?): ApiResult<T> =
        withContext(Dispatchers.IO) {
            val body = JsonObject().apply { fields.forEach { (key, value) -> addProperty(key, value) } }
            val req = Request.Builder().url(baseUrl + path).header("Cache-Control", "no-store")
                .post(body.toString().toRequestBody("application/json".toMediaType())).build()
            try {
                calls.newCall(req).execute().use { response ->
                    when (response.code) {
                        200 -> {
                            val source = response.body.source()
                            if (source.request(65537)) return@use invalid()
                            val obj = JsonParser.parseString(source.readUtf8())
                            if (!obj.isJsonObject) return@use invalid()
                            val value = parse(obj.asJsonObject) ?: return@use invalid()
                            ApiResult.Success(value)
                        }
                        202 -> ApiResult.Failure(ApiErrorCode.CONFLICT, true, "school_login_pending")
                        401 -> ApiResult.Failure(ApiErrorCode.AUTH_EXPIRED, false)
                        403 -> ApiResult.Failure(ApiErrorCode.FORBIDDEN, false)
                        400, 404, 410 -> ApiResult.Failure(ApiErrorCode.INVALID_ARGUMENT, false)
                        429 -> ApiResult.Failure(ApiErrorCode.RATE_LIMIT, true)
                        else -> ApiResult.Failure(ApiErrorCode.SOURCE_UNAVAILABLE, response.code >= 500)
                    }
                }
            } catch (_: IOException) {
                ApiResult.Failure(ApiErrorCode.NETWORK, true)
            } catch (_: com.google.gson.JsonParseException) {
                invalid()
            }
        }

    private fun JsonObject.string(key: String): String? = get(key)?.takeIf {
        it.isJsonPrimitive && it.asJsonPrimitive.isString
    }?.asString

    private fun invalid() = ApiResult.Failure(ApiErrorCode.PARSE_FAILED, false)

    private companion object {
        val AUTH_FIELDS = setOf("client_id", "state", "redirect_uri", "response_type", "scope")
        val STATE = Regex("[A-Za-z0-9_-]{32,128}")
    }
}
