package org.deepmatcha.mad.ondevice.litert

import android.os.Build
import android.os.Process
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.ThinkingConfig
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.deepmatcha.mad.backend.ai.CitedSummary
import org.deepmatcha.mad.backend.ai.OnDeviceTextEngine
import org.deepmatcha.mad.backend.ai.SummaryFormat
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult

/** CPU inference using a local .litertlm model supplied by the app. */
class LiteRtTextEngine(
    override val modelId: String,
    private val modelFile: File,
    private val cacheDirectory: File? = null,
) : OnDeviceTextEngine {
    override suspend fun generate(prompt: String): ApiResult<String> {
        if (prompt.isBlank()) return failure(ApiErrorCode.INVALID_ARGUMENT)
        return withEngine(null) { engine ->
            val config = ConversationConfig(automaticToolCalling = false, maxOutputToken = 1024)
            val answer = engine.createConversation(config).use { it.generateText(prompt) }
            if (answer.isBlank()) failure(ApiErrorCode.PARSE_FAILED) else ApiResult.Success(answer)
        }
    }

    internal suspend fun summarize(text: String): ApiResult<String> = withEngine(2048) { engine ->
        val format = SummaryFormat.MATERIAL
        val facts = mutableListOf<List<String>>()
        for (passage in summaryPassages(text, maxBytes = 1200)) {
            facts += format.supportedSentences(passage, engine.summarizePassage(passage, format))
        }
        format.render(facts)
    }

    internal suspend fun summarizeNotice(source: String): ApiResult<CitedSummary> = withEngine(2048) { engine ->
        val passage = noticePassage(source)
        SummaryFormat.readNotice(passage, engine.summarizePassage(passage, SummaryFormat.NOTICE))
    }

    private suspend fun Engine.summarizePassage(passage: String, format: SummaryFormat): String {
        val config = ConversationConfig(
            systemInstruction = Contents.of(format.instruction),
            automaticToolCalling = false,
            thinkingConfig = ThinkingConfig(enableThinking = false),
            maxOutputToken = if (format == SummaryFormat.NOTICE) 160 else 352,
        )
        return createConversation(config).use { it.generateText(passage) }
    }

    internal suspend fun extractSchedules(
        title: String,
        sections: List<Pair<String, String>>,
    ): ApiResult<List<ScheduleEvidence>> = withEngine(2048) { engine ->
        val config = ConversationConfig(
            systemInstruction = Contents.of(scheduleInstruction),
            automaticToolCalling = false,
            thinkingConfig = ThinkingConfig(enableThinking = false),
            maxOutputToken = 256,
        )
        selectScheduleEvidence(title, sections) { passage ->
            engine.createConversation(config).use { it.generateText(passage) }
        }
    }

    private suspend fun <T> withEngine(
        contextSize: Int?,
        run: suspend (Engine) -> ApiResult<T>,
    ): ApiResult<T> = inferenceLock.withLock {
        withContext(Dispatchers.Default) {
            if (modelId.isBlank() || !modelFile.extension.equals("litertlm", ignoreCase = true)) {
                return@withContext failure(ApiErrorCode.INVALID_ARGUMENT)
            }
            if (!Process.is64Bit() || Build.SUPPORTED_64_BIT_ABIS.none { it in supportedAbis }) {
                return@withContext failure(ApiErrorCode.UNSUPPORTED, "on_device_abi")
            }
            if (!modelFile.isFile || !modelFile.canRead()) {
                return@withContext failure(ApiErrorCode.NOT_FOUND, "on_device_model_file")
            }
            if (cacheDirectory != null && (!cacheDirectory.isDirectory || !cacheDirectory.canWrite())) {
                return@withContext failure(ApiErrorCode.INVALID_ARGUMENT, "on_device_cache_directory")
            }

            try {
                Engine.setNativeMinLogSeverity(LogSeverity.INFINITY)
                val config = EngineConfig(
                    modelPath = modelFile.absolutePath,
                    backend = Backend.CPU(),
                    maxNumTokens = contextSize,
                    cacheDir = cacheDirectory?.absolutePath,
                )
                Engine(config).use { engine ->
                    engine.initialize()
                    run(engine)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: LinkageError) {
                failure(ApiErrorCode.UNSUPPORTED, "on_device_runtime")
            } catch (_: OutOfMemoryError) {
                failure(ApiErrorCode.SOURCE_UNAVAILABLE, "on_device_memory")
            } catch (_: Exception) {
                failure(ApiErrorCode.SOURCE_UNAVAILABLE, "on_device_inference")
            }
        }
    }

    private suspend fun Conversation.generateText(passage: String): String {
        val output = StringBuilder()
        val done = CompletableDeferred<String>()
        // The 0.16.1 Flow adapter calls a SendChannel method missing on Android at completion.
        sendMessageAsync(passage, object : MessageCallback {
            override fun onMessage(message: Message) {
                for (part in message.contents.contents) {
                    if (part is Content.Text) output.append(part.text)
                }
            }

            override fun onDone() {
                done.complete(output.toString().trim())
            }

            override fun onError(throwable: Throwable) {
                done.completeExceptionally(throwable)
            }
        })
        return try {
            done.await()
        } catch (cancelled: CancellationException) {
            cancelProcess()
            throw cancelled
        }
    }

    private fun failure(code: ApiErrorCode, detail: String? = null) =
        ApiResult.Failure(code, retryable = false, detail = detail)

    private companion object {
        val supportedAbis = setOf("arm64-v8a", "x86_64")
        val inferenceLock = Mutex()
    }
}
