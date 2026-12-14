package org.deepmatcha.mad.backend.ai

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonPrimitive
import com.google.gson.Strictness
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI
import java.net.URISyntaxException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.ConnectionTestResult

internal class PersonalServerConfig(
    val baseUrl: String,
    val modelId: String?,
    val key: String,
) {
    fun endpoint(path: String): URI = URI.create("$baseUrl/$path")
}

internal class PersonalServerClient(
    private val transport: PersonalServerTransport = PersonalServerHttpTransport,
) {
    fun validate(baseUrl: String, apiKey: String, modelId: String?): ApiResult<PersonalServerConfig> {
        val parsed = try {
            URI(baseUrl.trim())
        } catch (_: URISyntaxException) {
            return invalidArgument("invalid_ai_server_url")
        }
        val scheme = parsed.scheme?.lowercase(Locale.ROOT)
        val path = parsed.rawPath.orEmpty().trimEnd('/')
        if (scheme !in setOf("http", "https") || parsed.host == null || parsed.rawUserInfo != null ||
            parsed.rawQuery != null || parsed.rawFragment != null ||
            (parsed.port != -1 && parsed.port !in 1..65535) ||
            parsed.path.orEmpty().split('/').any { it == "." || it == ".." }
        ) {
            return invalidArgument("invalid_ai_server_url")
        }

        val credential = apiKey.trim()
        if (credential.any { it.code !in 33..126 }) return invalidArgument("invalid_ai_server_key")
        val apiPath = if (path.endsWith("/v1")) path else "$path/v1"
        val normalized = "$scheme://${parsed.rawAuthority}$apiPath"
        return ApiResult.Success(PersonalServerConfig(normalized, modelId?.trim()?.ifEmpty { null }, credential))
    }

    suspend fun test(config: PersonalServerConfig): ApiResult<ConnectionTestResult> =
        ApiResult.Success(
            when (val result = models(config)) {
                is ApiResult.Failure -> ConnectionTestResult(false, emptySet(), result.code)
                is ApiResult.Success -> {
                    val available = if (config.modelId == null) result.data.isNotEmpty() else config.modelId in result.data
                    if (available) ConnectionTestResult(true, setOf("models"), null)
                    else ConnectionTestResult(false, setOf("models"), ApiErrorCode.NOT_FOUND)
                }
            },
        )

    suspend fun summarize(
        config: PersonalServerConfig,
        source: String,
        format: SummaryFormat,
        permitted: () -> Boolean = { true },
    ): ApiResult<String> {
        if (format == SummaryFormat.NOTICE) return summarizeNotice(config, source, permitted).summaryText()
        return when (val result = generate(config, source, format.instruction, permitted)) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> format.render(listOf(format.supportedSentences(source, result.data)))
        }
    }

    suspend fun summarizeNotice(
        config: PersonalServerConfig,
        source: String,
        permitted: () -> Boolean,
    ): ApiResult<CitedSummary> = when (val result = generate(
        config, source, SummaryFormat.NOTICE.instruction, permitted, briefNotice = true
    )) {
        is ApiResult.Failure -> result
        is ApiResult.Success -> SummaryFormat.readNotice(source, result.data)
    }

    suspend fun generate(
        config: PersonalServerConfig,
        prompt: String,
        system: String? = null,
        permitted: () -> Boolean = { true },
        briefNotice: Boolean = false,
    ): ApiResult<String> {
        currentCoroutineContext().ensureActive()
        if (!permitted()) return ApiResult.Failure(ApiErrorCode.CANCELLED, false)
        val model = when (val result = resolveModel(config)) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.data
        }
        val messages = JsonArray().apply {
            system?.let { add(chatMessage("system", it)) }
            add(chatMessage("user", prompt))
        }
        // Discovery may have suspended while the user changed account, provider or transfer consent.
        currentCoroutineContext().ensureActive()
        if (!permitted()) return ApiResult.Failure(ApiErrorCode.CANCELLED, false)
        // Keep the Qwen fast path specific to a single announcement. Some strict
        // OpenAI-compatible hosts reject template options, so retry only a rejected request.
        val shortMode = briefNotice && model.contains("qwen", ignoreCase = true)
        var result = chat(config, model, messages, disableThinking = shortMode)
        if (shortMode && result is ApiResult.Failure && result.code == ApiErrorCode.INVALID_ARGUMENT) {
            currentCoroutineContext().ensureActive()
            if (!permitted()) return ApiResult.Failure(ApiErrorCode.CANCELLED, false)
            result = chat(config, model, messages)
        }
        currentCoroutineContext().ensureActive()
        if (!permitted()) return ApiResult.Failure(ApiErrorCode.CANCELLED, false)
        return when (result) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> {
                val choice = result.data
                when (choice.text("finish_reason")) {
                    "content_filter" -> return ApiResult.Failure(ApiErrorCode.FORBIDDEN, retryable = false)
                    "length", "tool_calls", "function_call" -> return parseFailure()
                }
                val message = choice.get("message") as? JsonObject ?: return parseFailure()
                val content = message.text("content")?.takeIf { it.isNotBlank() } ?: return parseFailure()
                ApiResult.Success(content)
            }
        }
    }

    suspend fun resolveModel(config: PersonalServerConfig): ApiResult<String> {
        config.modelId?.let { return ApiResult.Success(it) }
        return when (val result = models(config)) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> result.data.firstOrNull()?.let { ApiResult.Success(it) }
                ?: ApiResult.Failure(ApiErrorCode.NOT_FOUND, retryable = false)
        }
    }

    suspend fun chat(
        config: PersonalServerConfig,
        model: String,
        messages: JsonArray,
        tools: JsonArray? = null,
        disableThinking: Boolean = false,
    ): ApiResult<JsonObject> {
        val body = JsonObject().apply {
            addProperty("model", model)
            addProperty("stream", false)
            add("messages", messages)
            tools?.let { add("tools", it) }
            if (disableThinking) add("chat_template_kwargs", JsonObject().apply { addProperty("enable_thinking", false) })
        }
        return when (val result = request(config, "chat/completions", body.toString())) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> (result.data.array("choices")?.firstOrNull() as? JsonObject)
                ?.let { ApiResult.Success(it) } ?: parseFailure()
        }
    }

    private suspend fun models(config: PersonalServerConfig): ApiResult<List<String>> {
        return when (val result = request(config, "models")) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> {
                val rows = result.data.array("data") ?: return parseFailure()
                val models = rows.mapNotNull { row -> (row as? JsonObject)?.text("id")?.takeIf { it.isNotBlank() } }
                if (models.size == rows.size()) ApiResult.Success(models) else parseFailure()
            }
        }
    }

    private suspend fun request(
        config: PersonalServerConfig,
        path: String,
        body: String? = null,
    ): ApiResult<JsonObject> {
        val response = when (val result = transport.execute(config.endpoint(path), config.key, body)) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.data
        }
        if (response.status !in 200..299) return httpFailure(response.status)
        val decoded = try {
            STRICT_GSON.fromJson(response.body, JsonElement::class.java)
        } catch (_: JsonParseException) {
            return parseFailure()
        }
        return if (decoded is JsonObject) ApiResult.Success(decoded) else parseFailure()
    }
}

internal data class PersonalServerResponse(val status: Int, val body: String)

internal fun interface PersonalServerTransport {
    suspend fun execute(uri: URI, credential: String, body: String?): ApiResult<PersonalServerResponse>
}

private object PersonalServerHttpTransport : PersonalServerTransport {
    override suspend fun execute(uri: URI, credential: String, body: String?) = withContext(Dispatchers.IO) {
        try {
            // Keep cleartext requests on a direct connection to the configured endpoint.
            val url = uri.toURL()
            val connection = (if (uri.scheme == "http") url.openConnection(Proxy.NO_PROXY) else url.openConnection())
                as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 10_000
                connection.readTimeout = 60_000
                connection.requestMethod = if (body == null) "GET" else "POST"
                connection.setRequestProperty("Accept", "application/json")
                if (credential.isNotEmpty()) connection.setRequestProperty("Authorization", "Bearer " + credential)
                if (body != null) {
                    val bytes = body.toByteArray(Charsets.UTF_8)
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    connection.setFixedLengthStreamingMode(bytes.size)
                    connection.outputStream.use { it.write(bytes) }
                }
                val status = connection.responseCode
                if (status !in 200..299) return@withContext ApiResult.Success(PersonalServerResponse(status, ""))
                val response = connection.inputStream.use { it.readBounded() } ?: return@withContext parseFailure()
                ApiResult.Success(PersonalServerResponse(status, response))
            } finally {
                connection.disconnect()
            }
        } catch (_: IOException) {
            ApiResult.Failure(ApiErrorCode.NETWORK, retryable = true)
        }
    }
}

private val STRICT_GSON = GsonBuilder().setStrictness(Strictness.STRICT).create()
private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024

private fun InputStream.readBounded(): String? {
    val output = ByteArrayOutputStream()
    val chunk = ByteArray(8192)
    while (true) {
        val count = read(chunk)
        if (count < 0) return output.toString(Charsets.UTF_8.name())
        if (count > MAX_RESPONSE_BYTES - output.size()) return null
        output.write(chunk, 0, count)
    }
}

private fun JsonObject.array(name: String): JsonArray? = get(name) as? JsonArray

private fun JsonObject.text(name: String): String? =
    (get(name) as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.asString

internal fun chatMessage(role: String, content: String) = JsonObject().apply {
    addProperty("role", role)
    addProperty("content", content)
}

private fun invalidArgument(detail: String) = ApiResult.Failure(
    ApiErrorCode.INVALID_ARGUMENT, retryable = false, detail = detail,
)

private fun parseFailure() = ApiResult.Failure(ApiErrorCode.PARSE_FAILED, retryable = false)

private fun httpFailure(status: Int) = when (status) {
    400, 422 -> ApiResult.Failure(ApiErrorCode.INVALID_ARGUMENT, retryable = false)
    401 -> ApiResult.Failure(ApiErrorCode.UNAUTHENTICATED, retryable = false)
    403 -> ApiResult.Failure(ApiErrorCode.FORBIDDEN, retryable = false)
    404 -> ApiResult.Failure(ApiErrorCode.NOT_FOUND, retryable = false)
    408 -> ApiResult.Failure(ApiErrorCode.NETWORK, retryable = true)
    429 -> ApiResult.Failure(ApiErrorCode.RATE_LIMIT, retryable = true)
    else -> ApiResult.Failure(ApiErrorCode.SOURCE_UNAVAILABLE, retryable = status in 500..599)
}
