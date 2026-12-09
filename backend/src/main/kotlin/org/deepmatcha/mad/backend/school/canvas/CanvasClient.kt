package org.deepmatcha.mad.backend.school.canvas

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.Strictness
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.deepmatcha.mad.backend.CanvasCredentialException
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult

/** Collects an entire Canvas REST list before a source can apply any of its rows. */
internal class CanvasClient(
    private val credential: suspend () -> String?,
    private val transport: CanvasTransport = UrlConnectionCanvasTransport,
) {
    suspend fun getList(path: String, maxPages: Int = Int.MAX_VALUE): ApiResult<List<JsonObject>> {
        val requested = parseUri(path)?.takeIf { !it.isAbsolute && it.rawAuthority == null }
            ?.let(CANVAS_ORIGIN::resolve)?.takeIf(::isCanvasApi)
            ?: return ApiResult.Failure(ApiErrorCode.INVALID_ARGUMENT, retryable = false)
        val supplied = when (val result = bearer()) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.data
        }

        val seen = mutableSetOf<URI>()
        val rows = mutableListOf<JsonObject>()
        val resourcePath = requested.rawPath.removeSuffix(".json")
        var page: URI? = requested
        while (page != null) {
            currentCoroutineContext().ensureActive()
            if (seen.size >= maxPages) return ApiResult.Failure(ApiErrorCode.SOURCE_UNAVAILABLE, false, "canvas_page_limit")
            if (!seen.add(page)) return parseFailure()
            val response = when (val result = request(page, supplied)) {
                is ApiResult.Failure -> return result
                is ApiResult.Success -> result.data
            }
            val parsed = parse(response.body)
            if (parsed !is JsonArray) return parseFailure()
            for (entry in parsed) {
                if (entry !is JsonObject) return parseFailure()
                rows += entry
            }

            val next = try {
                nextLink(response.links)
            } catch (_: InvalidLink) {
                return parseFailure()
            }
            page = if (next == null) null else {
                parseUri(next)?.takeIf { isCanvasApi(it) && it.rawPath.removeSuffix(".json") == resourcePath }
                    ?: return parseFailure()
            }
        }
        return ApiResult.Success(rows)
    }

    suspend fun fileMetadata(id: String): ApiResult<JsonObject> {
        if (!fileNumber.matches(id)) return parseFailure()
        val supplied = when (val result = bearer()) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.data
        }
        return when (val response = request(CANVAS_ORIGIN.resolve("/api/v1/files/$id"), supplied)) {
            is ApiResult.Failure -> response
            is ApiResult.Success -> (parse(response.data.body) as? JsonObject)?.takeIf { it.fileField("id") == id }
                ?.let { ApiResult.Success(it) } ?: parseFailure()
        }
    }

    suspend fun readPdf(context: android.content.Context, course: String, id: String, metadata: JsonObject):
        ApiResult<List<org.deepmatcha.mad.contract.DocumentSection>> {
        val supplied = when (val result = bearer()) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.data
        }
        return downloadCanvasPdf(context, course, id, metadata, supplied)
    }

    /** Identifies the owner of this credential without retaining any profile fields. */
    suspend fun accountId(): ApiResult<String> {
        val supplied = when (val result = bearer()) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.data
        }
        val uri = CANVAS_ORIGIN.resolve("/api/v1/users/self/profile")
        val response = when (val result = request(uri, supplied)) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.data
        }
        val id = (parse(response.body) as? JsonObject)?.get("id")
        if (id == null || !id.isJsonPrimitive) return parseFailure()
        val value = id.asString
        return if (ACCOUNT_ID.matches(value)) ApiResult.Success(value) else parseFailure()
    }

    private suspend fun bearer(): ApiResult<String> {
        val supplied = try {
            credential()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: CanvasCredentialException) {
            return error.failure.copy(detail = CREDENTIAL_UNVERIFIED)
        } catch (_: Exception) {
            return ApiResult.Failure(ApiErrorCode.INTERNAL, retryable = true, detail = CREDENTIAL_UNVERIFIED)
        }
        if (supplied.isNullOrBlank()) {
            return ApiResult.Failure(ApiErrorCode.UNAUTHENTICATED, retryable = false, detail = "canvas_credential_missing")
        }
        if (!BEARER_VALUE.matches(supplied)) {
            return ApiResult.Failure(ApiErrorCode.UNAUTHENTICATED, retryable = false, detail = "canvas_credential_invalid")
        }
        return ApiResult.Success(supplied)
    }

    private suspend fun request(url: URI, token: String): ApiResult<CanvasResponse> {
        val response = try {
            transport.get(url, token)
        } catch (error: CanvasCredentialException) {
            return error.failure.copy(detail = CREDENTIAL_UNVERIFIED)
        } catch (_: IOException) {
            return ApiResult.Failure(ApiErrorCode.NETWORK, retryable = true)
        }
        return if (response.status == 200) ApiResult.Success(response) else httpFailure(response.status)
    }

    private fun parse(body: String): JsonElement? = try {
        STRICT_GSON.fromJson(body, JsonElement::class.java)
    } catch (_: JsonParseException) {
        null
    }

    private fun httpFailure(status: Int): ApiResult.Failure = when (status) {
        401 -> canvasHttpUnauthorized()
        403 -> ApiResult.Failure(ApiErrorCode.FORBIDDEN, retryable = false)
        429 -> ApiResult.Failure(ApiErrorCode.RATE_LIMIT, retryable = true)
        else -> ApiResult.Failure(ApiErrorCode.SOURCE_UNAVAILABLE, retryable = status == 408 || status in 500..599)
    }

    private fun parseFailure() = ApiResult.Failure(ApiErrorCode.PARSE_FAILED, retryable = false)
}

internal const val CANVAS_WEB = "https://eclass3.cau.ac.kr"
private const val CREDENTIAL_UNVERIFIED = "canvas_credential_unverified"
internal fun canvasHttpUnauthorized() = ApiResult.Failure(ApiErrorCode.UNAUTHENTICATED, false, "canvas_unauthorized")
internal val ApiResult.Failure.blocksCanvasQuestion: Boolean get() = detail == CREDENTIAL_UNVERIFIED ||
    code == ApiErrorCode.UNAUTHENTICATED || code == ApiErrorCode.AUTH_EXPIRED || code == ApiErrorCode.CANCELLED
private val CANVAS_ORIGIN = URI.create(CANVAS_WEB)
private val ACCOUNT_ID = Regex("[1-9][0-9]{0,19}")
private val BEARER_VALUE = Regex("[A-Za-z0-9._~+/-]+=*")
private val AUTH_QUERY_KEYS = setOf("access_token", "api_key", "oauth_token", "authorization", "token")
private val STRICT_GSON = GsonBuilder().setStrictness(Strictness.STRICT).create()

private fun parseUri(value: String): URI? = try {
    URI(value)
} catch (_: URISyntaxException) {
    null
}

private fun isCanvasApi(uri: URI): Boolean {
    val path = uri.rawPath ?: return false
    return uri.scheme.equals("https", ignoreCase = true) &&
        uri.host.equals(CANVAS_ORIGIN.host, ignoreCase = true) &&
        (uri.port == -1 || uri.port == 443) &&
        uri.rawUserInfo == null && uri.rawFragment == null &&
        path.startsWith("/api/v1/") && path == uri.path && path == uri.normalize().rawPath &&
        uri.rawQuery.orEmpty().split('&', ';').none { parameter ->
            URLDecoder.decode(parameter.substringBefore('='), Charsets.UTF_8.name()).lowercase() in AUTH_QUERY_KEYS
        }
}

// Parse commas and semicolons as separators only outside the URL and quoted parameters.
private const val LINK_PARAMETER_PATTERN = """\s*;\s*([\w.-]+)(?:\s*=\s*(?:"((?:\\.|[^"\\])*)"|([^\s;,"]+)))?"""
private val LINK_PARAMETER = Regex(LINK_PARAMETER_PATTERN)
private val LINK = Regex("""\s*<([^<>]+)>((?:$LINK_PARAMETER_PATTERN)*)\s*(?:,|$)""")
private val RELATION_SEPARATOR = Regex("\\s+")

private fun nextLink(headers: List<String>): String? {
    var next: String? = null
    for (header in headers) {
        val value = header.trim()
        var offset = 0
        while (offset < value.length) {
            val link = LINK.matchAt(value, offset) ?: throw InvalidLink()
            offset = link.range.last + 1
            val relation = LINK_PARAMETER.findAll(link.groupValues[2])
                .filter { it.groupValues[1].equals("rel", ignoreCase = true) }
                .singleOrNull() ?: throw InvalidLink()
            val kinds = relation.groupValues[2].ifEmpty { relation.groupValues[3] }
            if (kinds.isBlank()) throw InvalidLink()
            if (kinds.split(RELATION_SEPARATOR).any { it.equals("next", ignoreCase = true) }) {
                if (next != null) throw InvalidLink()
                next = link.groupValues[1]
            }
        }
    }
    return next
}

private class InvalidLink : Exception()
