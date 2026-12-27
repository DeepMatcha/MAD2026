package org.deepmatcha.mad

import android.app.Application
import android.text.format.Formatter
import androidx.lifecycle.AndroidViewModel
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.deepmatcha.mad.backend.ai.PersonalAiWorkspace
import org.deepmatcha.mad.backend.ai.WebViewPageReader
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.ondevice.litert.GemmaIntegrityException
import org.deepmatcha.mad.ondevice.litert.GemmaModel
import org.deepmatcha.mad.ondevice.litert.GemmaModelStore
import org.deepmatcha.mad.ondevice.litert.GemmaStorageException
import org.deepmatcha.mad.ondevice.litert.OnDeviceSummarizer

internal data class SummaryUiState(
    val downloading: Boolean = false,
    val generating: Boolean = false,
    val cancellable: Boolean = false,
    val feedback: String = "",
    val answer: String = "",
    val saved: Boolean = false,
)

internal enum class AiMode { DEVICE, SERVER, CRAWL }

class SummaryViewModel(private val app: Application) : AndroidViewModel(app) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store = GemmaModelStore.get(app)
    private val summarizer = OnDeviceSummarizer(app)
    private val mutableUi = MutableStateFlow(SummaryUiState())
    internal val ui = mutableUi.asStateFlow()
    val models = store.state
    private val personal = PersonalAiWorkspace(app)
    internal var mode = AiMode.DEVICE
        private set
    var crawlUrl = ""
    var crawlGoal = ""
    private var seeded = false
    private var request: Job? = null
    val serverSettings get() = personal.settings()
    var draft = ""
        private set
    private var downloadJob: Job? = null

    fun edit(text: String) {
        if (draft == text) return
        draft = text
        mutableUi.value = mutableUi.value.copy(answer = "", feedback = "")
    }

    internal fun switchMode(selected: AiMode) {
        if (mode == selected) return
        mode = selected
        mutableUi.value = SummaryUiState()
    }

    internal suspend fun seedAssignment(assignmentId: String) {
        if (seeded || draft.isNotBlank()) return
        val result = (app as MadApplication).dependencies.school.getAssignment(assignmentId)
        seeded = true
        if (result is ApiResult.Success && draft.isBlank() && !mutableUi.value.generating) {
            val assignment = result.data
            edit(listOfNotNull(assignment.title, assignment.description).joinToString("\n\n"))
        }
    }

    fun selectModel() {
        val model = GemmaModel.E4B
        if (mutableUi.value.downloading || mutableUi.value.generating) return
        mutableUi.value = SummaryUiState(downloading = true)
        downloadJob = scope.launch {
            var feedback = ""
            try {
                store.select(model)
            } catch (cancelled: CancellationException) {
                feedback = app.getString(R.string.download_cancelled)
                throw cancelled
            } catch (error: GemmaStorageException) {
                feedback = app.getString(R.string.storage_error,
                    Formatter.formatFileSize(app, error.requiredBytes),
                    Formatter.formatFileSize(app, error.availableBytes))
            } catch (_: GemmaIntegrityException) {
                feedback = app.getString(R.string.integrity_error)
            } catch (_: IOException) {
                feedback = app.getString(R.string.download_failed)
            } finally {
                mutableUi.value = SummaryUiState(feedback = feedback)
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
    }

    fun summarize() {
        if (models.value.selected != GemmaModel.E4B || draft.isBlank() || mutableUi.value.downloading || mutableUi.value.generating) return
        val input = draft
        mutableUi.value = SummaryUiState(generating = true, cancellable = true, feedback = app.getString(R.string.generating))
        request = scope.launch {
            mutableUi.value = when (val result = summarizer.summarize(input)) {
                is ApiResult.Success -> SummaryUiState(answer = result.data)
                is ApiResult.Failure -> {
                    val message = when (result.code) {
                        ApiErrorCode.INVALID_ARGUMENT -> R.string.input_error
                        ApiErrorCode.NOT_FOUND -> R.string.model_missing
                        ApiErrorCode.UNSUPPORTED -> R.string.model_unsupported
                        else -> R.string.inference_failed
                    }
                    SummaryUiState(feedback = app.getString(message))
                }
            }
        }
    }

    internal fun saveServer(url: String, model: String, key: String?) = runServer {
        when (val result = personal.save(url, model, key)) {
            is ApiResult.Success -> SummaryUiState(feedback = app.getString(R.string.server_saved), saved = true)
            is ApiResult.Failure -> serverFailure(result)
        }
    }

    internal fun acknowledgeSave() {
        mutableUi.value = mutableUi.value.copy(saved = false)
    }

    internal fun testServer() = runServer {
        when (val result = personal.testConnection()) {
            is ApiResult.Success -> when (val error = result.data.errorCode) {
                null -> SummaryUiState(feedback = app.getString(R.string.server_checked))
                else -> serverFailure(ApiResult.Failure(error, false))
            }
            is ApiResult.Failure -> serverFailure(result)
        }
    }

    internal fun summarizeOnServer() {
        val source = draft
        runServer(cancellable = true) {
            when (val result = personal.summarize(source)) {
                is ApiResult.Success -> SummaryUiState(answer = result.data)
                is ApiResult.Failure -> serverFailure(result)
            }
        }
    }

    internal fun crawl() {
        val url = crawlUrl
        val goal = crawlGoal
        runServer(cancellable = true) {
            when (val result = personal.crawl(url, goal, WebViewPageReader(app))) {
                is ApiResult.Success -> SummaryUiState(
                    answer = buildString {
                        append(result.data.answer)
                        append("\n\n")
                        appendLine(app.getString(R.string.crawl_sources))
                        append(result.data.visitedUrls.joinToString("\n"))
                    },
                )
                is ApiResult.Failure -> serverFailure(result)
            }
        }
    }

    internal fun cancelRequest() {
        request?.cancel()
        mutableUi.value = SummaryUiState(feedback = app.getString(R.string.operation_cancelled))
    }

    private fun runServer(cancellable: Boolean = false, action: suspend () -> SummaryUiState) {
        if (mutableUi.value.generating || mutableUi.value.downloading) return
        mutableUi.value = SummaryUiState(generating = true, cancellable = cancellable, feedback = app.getString(R.string.server_working))
        request = scope.launch { mutableUi.value = action() }
    }

    private fun serverFailure(result: ApiResult.Failure): SummaryUiState {
        val message = when (result.detail) {
            "ai_server_not_configured" -> R.string.server_config_required
            "invalid_crawl_target" -> R.string.crawl_target_invalid
            "crawl_document_unavailable", "crawl_render_timeout", "crawl_render_failed" -> R.string.crawl_page_failed
            "crawl_step_limit" -> R.string.crawl_step_limit
            "summary_input" -> R.string.input_error
            else -> when (result.code) {
                ApiErrorCode.INVALID_ARGUMENT -> R.string.server_invalid
                ApiErrorCode.NOT_FOUND -> R.string.server_missing_model
                ApiErrorCode.UNAUTHENTICATED, ApiErrorCode.FORBIDDEN -> R.string.server_access
                ApiErrorCode.RATE_LIMIT -> R.string.server_rate_limit
                ApiErrorCode.PARSE_FAILED -> R.string.server_response
                else -> R.string.server_failed
            }
        }
        return SummaryUiState(feedback = app.getString(message))
    }

    override fun onCleared() {
        scope.cancel()
        super.onCleared()
    }
}
