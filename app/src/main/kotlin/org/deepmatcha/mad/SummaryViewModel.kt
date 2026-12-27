package org.deepmatcha.mad

import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.withContext
import org.deepmatcha.mad.backend.ai.ComparisonPdf
import org.deepmatcha.mad.backend.ai.visibleSchoolText
import org.deepmatcha.mad.backend.school.readPdfDocument
import org.deepmatcha.mad.contract.SchoolDocumentRef
import org.deepmatcha.mad.ondevice.litert.ScheduleEvidence
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.deepmatcha.mad.contract.DocumentSection
import org.deepmatcha.mad.contract.MadDependencies
import org.deepmatcha.mad.contract.ResourceKind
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.deepmatcha.mad.backend.ai.PersonalAiSettings
import org.deepmatcha.mad.backend.ai.PersonalAiWorkspace
import org.deepmatcha.mad.backend.ai.SchoolResearchResult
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
    val resultCourse: String? = null,
    val markdownAnswer: Boolean = false,
)

internal data class SummaryDraft(val text: String = "", val course: String? = null)

class SummaryViewModel(private val app: Application) : AndroidViewModel(app) {
    private val mad get() = app as MadApplication
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store = GemmaModelStore.get(app)
    private val summarizer = OnDeviceSummarizer(app)
    private val mutableUi = MutableStateFlow(SummaryUiState())
    internal val ui = mutableUi.asStateFlow()
    private val mutableCanvasResearch = MutableStateFlow<SummaryUiState?>(null)
    internal val canvasResearch = mutableCanvasResearch.asStateFlow()
    internal val aiUsage get() = mad.aiUsage
    val models = store.state
    private val personal = PersonalAiWorkspace(app)
    internal val canvasSettingsRevision get() = mad.canvasSettingsRevision
    private val mutableCanvasSession = MutableStateFlow(mad.noticeOwner to mad.activeDependencies)
    internal val canvasSession = mutableCanvasSession.asStateFlow()
    internal val canvasOwnerKey get() = mad.noticeOwner
    internal val canvasDefault get() = canvasOwnerKey?.let(mad::canvasServerFor) != null
    private val mutableMaterialOnly = MutableStateFlow(false)
    internal val materialOnly = mutableMaterialOnly.asStateFlow()
    private val mutableQuestion = MutableStateFlow("")
    internal val canvasQuestion = mutableQuestion.asStateFlow()
    internal val usesCanvasQuestion get() = aiUsage.value.activeProvider == SummaryProvider.SERVER &&
        canvasDefault && !materialOnly.value && !hasInput
    internal fun setMaterialOnly(value: Boolean) { mutableMaterialOnly.value = value }
    internal fun editCanvasQuestion(value: String) { mutableQuestion.value = value }
    internal fun setCanvasDefault(owner: String, server: PersonalAiSettings, enabled: Boolean) {
        if (server.copy(hasCredential = false) == serverSettings?.copy(hasCredential = false)) {
            mad.setCanvasServer(owner, server.takeIf { enabled })
        }
    }
    private var researchOwnerKey: String? = null
    internal val mode get() = aiUsage.value.advancedMode
    internal val modelChoice = GemmaModel.E4B
    internal var documentTitle = ""
        private set
    private var documentCourse: String? = null
    private var documentHeading = ""
    private var documentSections = emptyList<DocumentSection>()
    internal val hasDocument get() = documentSections.isNotEmpty()
    internal val hasInput get() = hasDocument || draft.isNotBlank()
    internal val documentPreview get() = documentSections.firstOrNull()?.text?.take(500).orEmpty()
    private var schoolOwner: MadDependencies? = null
    private var comparisonFiles = emptyMap<Uri, String>()
    internal val comparisonTitles get() = comparisonFiles.values.toList()
    var crawlUrl = ""
    var crawlGoal = ""
    private var seeded = false
    private var request: Job? = null
    private var canvasRequest: Job? = null
    private var canvasOwner: MadDependencies? = null
    private var popupOwnerKey: String? = null
    val serverSettings get() = personal.settings()
    private val mutableDraft = MutableStateFlow(SummaryDraft())
    internal val sourceDraft = mutableDraft.asStateFlow()
    val draft get() = sourceDraft.value.text
    internal val sourceCourse get() = if (hasDocument) documentCourse else sourceDraft.value.course
    private var downloadJob: Job? = null

    init {
        scope.launch {
            aiUsage.map { it.activeProvider }.distinctUntilChanged().drop(1).collect {
                request?.cancel()
                mutableUi.value = SummaryUiState(downloading = mutableUi.value.downloading)
                if (!aiUsage.value.enabled) closeCanvasResearch()
            }
        }
        scope.launch {
            var previousKey = canvasOwnerKey
            mad.canvasSession.collect { session ->
                mutableCanvasSession.value = session
                val owner = session.second
                if (previousKey != canvasOwnerKey) {
                    mutableQuestion.value = ""
                    mutableMaterialOnly.value = false
                    previousKey = canvasOwnerKey
                }
                if (canvasOwner != null && (canvasOwner !== owner || canvasOwnerKey != popupOwnerKey)) closeCanvasResearch()
                if (researchOwnerKey != null && (researchOwnerKey != canvasOwnerKey || schoolOwner !== owner)) forgetSchoolData()
            }
        }
    }

    fun edit(text: String) {
        if (draft != text) setDraft(SummaryDraft(text))
    }

    private fun setDraft(value: SummaryDraft) {
        mutableDraft.value = value
        mutableUi.value = mutableUi.value.copy(answer = "", resultCourse = null, markdownAnswer = false, feedback = "")
    }

    internal fun switchMode(selected: AiMode) {
        if (mode == selected) return
        request?.cancel()
        mad.selectAiMode(selected)
        mutableUi.value = SummaryUiState()
    }

    internal fun setAiEnabled(enabled: Boolean) = mad.setAiEnabled(enabled)

    private fun rejectIfAiDisabled(): Boolean {
        if (aiUsage.value.enabled) return false
        mutableUi.value = mutableUi.value.copy(
            generating = false,
            cancellable = false,
            feedback = app.getString(R.string.ai_disabled_notice),
        )
        return true
    }

    internal suspend fun seedAssignment(assignmentId: String) {
        if (seeded || hasInput) return
        val account = mad.awaitActiveDependencies() ?: return
        val assignment = (account.school.getAssignment(assignmentId) as? ApiResult.Success)?.data ?: return
        val course = courseName(account, assignment.courseId)
        if (!hasInput && !mutableUi.value.generating) {
            val source = listOfNotNull(assignment.title, assignment.description?.let(::visibleSchoolText)).joinToString("\n\n")
            seeded = editSchoolDraft(account, source, course)
        }
    }

    internal suspend fun seedNotice(noticeId: String, expectedOwner: String?): Boolean {
        if (seeded || hasInput) return true
        val account = mad.awaitActiveDependencies() ?: return false
        if (expectedOwner == null || expectedOwner != mad.noticeOwner) return false
        val resource = (account.school.getResource(noticeId) as? ApiResult.Success)?.data ?: return false
        if (resource.kind != ResourceKind.NOTICE) return false
        val course = courseName(account, resource.courseId)
        if (expectedOwner != mad.noticeOwner || account !== mad.activeDependencies) return false
        if (hasInput || mutableUi.value.generating) return true
        val body = listOfNotNull(resource.title, resource.contentText)
            .map(::visibleSchoolText).filter(String::isNotBlank).joinToString("\n\n")
        seeded = editSchoolDraft(account, body, course)
        return seeded
    }

    private suspend fun courseName(account: MadDependencies, id: String): String =
        (account.school.getCourse(id) as? ApiResult.Success)?.data?.name?.takeIf(String::isNotBlank) ?: app.getString(R.string.unknown_course_name)

    internal fun editSchoolDraft(owner: MadDependencies, text: String, course: String): Boolean {
        if (owner !== mad.activeDependencies) return false
        schoolOwner = owner
        setDraft(SummaryDraft(text, course))
        return true
    }

    fun selectModel() {
        if (rejectIfAiDisabled() || aiUsage.value.provider != SummaryProvider.DEVICE) return
        val model = modelChoice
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

    private fun sourceText(): String = if (hasDocument) {
        documentTitle + "\n\n" + documentSections.joinToString("\n\n") { it.text }
    } else draft

    fun summarize() {
        if (rejectIfAiDisabled() || aiUsage.value.provider != SummaryProvider.DEVICE) return
        if (models.value.selected != modelChoice || !hasInput) return
        val input = sourceText()
        runOperation(R.string.generating, R.string.inference_failed, cancellable = true) {
            when (val result = summarizer.summarize(input)) {
                is ApiResult.Success -> summaryAnswer(result.data)
                is ApiResult.Failure -> deviceFailure(result)
            }
        }
    }

    fun extractSchedules() {
        if (rejectIfAiDisabled() || mode != AiMode.DEVICE || aiUsage.value.provider != SummaryProvider.DEVICE) return
        if (models.value.selected != modelChoice || !hasInput) return
        val body = app.getString(R.string.document_body)
        val sections = if (hasDocument) labeledSections(documentSections, documentHeading) else listOf(body to draft)
        val title = documentTitle.ifBlank { app.getString(R.string.entered_text) }
        runOperation(R.string.extracting, R.string.extract_failed, cancellable = true) {
            when (val result = summarizer.extractSchedules(title, sections)) {
                is ApiResult.Failure -> deviceFailure(result, extracting = true)
                is ApiResult.Success -> if (result.data.isEmpty()) {
                    SummaryUiState(feedback = app.getString(R.string.no_schedule_found))
                } else {
                    SummaryUiState(answer = formatEvidence(title, result.data), resultCourse = sourceCourse)
                }
            }
        }
    }

    private fun labeledSections(sections: List<DocumentSection>, heading: String) = sections.mapIndexed { index, section ->
        when {
            section.page != null -> app.getString(R.string.document_page, section.page) to section.text
            index == 0 && heading.isNotBlank() && !section.text.startsWith(heading) ->
                app.getString(R.string.document_heading_body) to (heading + "\n" + section.text)
            else -> app.getString(R.string.document_body) to section.text
        }
    }

    private fun formatEvidence(title: String, items: List<ScheduleEvidence>) =
        title + "\n\n" + items.joinToString("\n\n") { it.section + "\n" + it.quote }

    internal fun scanCourseDocuments(owner: MadDependencies, course: String, documents: List<SchoolDocumentRef>) {
        if (rejectIfAiDisabled() || mode != AiMode.DEVICE || aiUsage.value.provider != SummaryProvider.DEVICE) return
        if (documents.isEmpty() || models.value.selected != modelChoice) return
        schoolOwner = owner
        runOperation(R.string.extracting, R.string.extract_failed, cancellable = true) {
            val results = mutableListOf<String>()
            var matched = 0
            var failed = 0
            for ((index, doc) in documents.withIndex()) {
                currentCoroutineContext().ensureActive()
                if (owner !== (app as MadApplication).activeDependencies) return@runOperation SummaryUiState()
                mutableUi.value = mutableUi.value.copy(
                    feedback = app.getString(R.string.scan_progress, index + 1, documents.size, doc.title),
                    answer = results.joinToString("\n\n"),
                )
                when (val source = owner.school.readDocument(doc.id)) {
                    is ApiResult.Failure -> {
                        failed++
                        results.add(doc.title + " · " + app.getString(documentError(source.detail)))
                    }
                    is ApiResult.Success -> when (val found = summarizer.extractSchedules(doc.title, labeledSections(source.data, doc.title))) {
                        is ApiResult.Failure -> {
                            failed++
                            results.add(doc.title + " · " + deviceFailure(found, extracting = true).feedback)
                        }
                        is ApiResult.Success -> if (found.data.isNotEmpty()) {
                            matched++
                            results.add(formatEvidence(doc.title, found.data))
                        } else Unit
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            if (owner !== (app as MadApplication).activeDependencies) return@runOperation SummaryUiState()
            SummaryUiState(answer = results.joinToString("\n\n"), resultCourse = course,
                feedback = app.getString(R.string.scan_done, matched, documents.size - matched - failed, failed))
        }
    }

    private fun deviceFailure(result: ApiResult.Failure, extracting: Boolean = false): SummaryUiState {
        if (result.detail == "summary_no_evidence") return SummaryUiState(feedback = app.getString(R.string.summary_no_evidence))
        val message = when (result.code) {
            ApiErrorCode.INVALID_ARGUMENT -> R.string.input_error
            ApiErrorCode.NOT_FOUND -> R.string.model_missing
            ApiErrorCode.UNSUPPORTED -> R.string.model_unsupported
            else -> if (extracting) R.string.extract_failed else R.string.inference_failed
        }
        return SummaryUiState(feedback = app.getString(message))
    }

    internal fun clearDocument() {
        documentCourse = null
        documentTitle = ""
        documentHeading = ""
        documentSections = emptyList()
        mutableUi.value = SummaryUiState()
    }

    internal fun openSchoolDocument(owner: MadDependencies, doc: SchoolDocumentRef, course: String) {
        schoolOwner = owner
        loadDocument(owner, doc.title, course) { doc.title to owner.school.readDocument(doc.id) }
    }

    internal fun openPdf(uri: Uri) {
        if (uri.scheme != "content") return
        loadDocument(null, "") { pdfName(uri) to readPdf(uri) }
    }

    private suspend fun pdfName(uri: Uri): String = withContext(Dispatchers.IO) {
        val name = try {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        } catch (_: RuntimeException) { null }
        name?.replace(Regex("""[\p{Cntrl}]"""), " ")?.trim()?.take(160)?.takeIf(String::isNotBlank)
            ?: app.getString(R.string.pdf_document)
    }

    private suspend fun readPdf(uri: Uri) = readPdfDocument(app) { app.contentResolver.openInputStream(uri) }

    private fun loadDocument(owner: MadDependencies?, heading: String, course: String? = null, load: suspend () -> Pair<String, ApiResult<List<DocumentSection>>>) {
        runOperation(R.string.reading_document, R.string.resources_failed, cancellable = true) {
            documentCourse = null
            documentTitle = ""
            documentHeading = ""
            documentSections = emptyList()
            val (title, result) = load()
            if (owner != null && owner !== (app as MadApplication).activeDependencies) {
                return@runOperation SummaryUiState()
            }
            when (result) {
                is ApiResult.Failure -> SummaryUiState(feedback = app.getString(documentError(result.detail)))
                is ApiResult.Success -> if (result.data.none { it.text.isNotBlank() }) {
                    SummaryUiState(feedback = app.getString(R.string.pdf_no_text))
                } else {
                    documentSections = result.data.filter { it.text.isNotBlank() }
                    documentHeading = heading
                    documentCourse = course
                    documentTitle = title
                    SummaryUiState()
                }
            }
        }
    }

    internal fun addComparisonFiles(uris: List<Uri>) {
        val newFiles = uris.filter { it.scheme == "content" && it !in comparisonFiles }.distinct()
        if (newFiles.isEmpty()) return
        if (comparisonFiles.size + newFiles.size > 8) {
            mutableUi.value = SummaryUiState(feedback = app.getString(R.string.compare_file_limit))
            return
        }
        val owner = (app as MadApplication).activeDependencies
        if (owner != null) schoolOwner = owner
        runOperation(R.string.reading_document, R.string.resources_failed) {
            comparisonFiles = comparisonFiles + newFiles.associateWith { pdfName(it) }
            SummaryUiState()
        }
    }

    internal fun clearComparisonFiles() {
        comparisonFiles = emptyMap()
        mutableUi.value = SummaryUiState()
    }

    internal fun accountChanged(account: MadDependencies?): Boolean {
        if (schoolOwner == null || schoolOwner === account) return false
        forgetSchoolData()
        return true
    }

    private fun documentError(detail: String?): Int = when (detail) {
        "pdf_access" -> R.string.pdf_access
        "document_no_text" -> R.string.no_resources
        "pdf_no_text" -> R.string.pdf_no_text
        "pdf_encrypted" -> R.string.pdf_encrypted
        "document_too_large" -> R.string.document_too_large
        "pdf_invalid" -> R.string.pdf_invalid
        else -> R.string.resources_failed
    }

    internal fun saveServer(url: String, model: String, key: String?) {
        runOperation {
            when (val result = personal.save(url, model, key)) {
                is ApiResult.Success -> {
                    (app as MadApplication).noticeSettingsChanged()
                    SummaryUiState(feedback = app.getString(R.string.server_saved), saved = true)
                }
                is ApiResult.Failure -> serverFailure(result)
            }
        }
    }

    internal fun acknowledgeSave() {
        mutableUi.value = mutableUi.value.copy(saved = false)
    }

    internal fun testServer() {
        if (rejectIfAiDisabled()) return
        runOperation {
            when (val result = personal.testConnection()) {
                is ApiResult.Success -> when (val error = result.data.errorCode) {
                    null -> SummaryUiState(feedback = app.getString(R.string.server_checked))
                    else -> serverFailure(ApiResult.Failure(error, false))
                }
                is ApiResult.Failure -> serverFailure(result)
            }
        }
    }

    internal fun summarizeOnServer() {
        if (rejectIfAiDisabled() || aiUsage.value.provider != SummaryProvider.SERVER) return
        if (usesCanvasQuestion) {
            val owner = canvasOwnerKey ?: return
            val account = mad.activeDependencies ?: return
            val destination = mad.canvasServerFor(owner) ?: return
            val revision = canvasSettingsRevision.value
            val goal = canvasQuestion.value.ifBlank { app.getString(R.string.canvas_default_goal) }
            schoolOwner = account
            researchOwnerKey = owner
            runOperation(R.string.canvas_research_working, cancellable = true) {
                val allowed = { mad.noticeOwner == owner && account === mad.activeDependencies &&
                    aiUsage.value.activeProvider == SummaryProvider.SERVER && canvasSettingsRevision.value == revision &&
                    mad.canvasServerFor(owner) == destination }
                val result = personal.askCanvas(goal, account, mad.inDemo.value, destination, allowed)
                if (allowed()) schoolResearchAnswer(result) else SummaryUiState()
            }
            return
        }
        if (!hasInput) return
        val source = sourceText()
        runOperation(cancellable = true) {
            when (val result = personal.summarize(source)) {
                is ApiResult.Success -> summaryAnswer(result.data)
                is ApiResult.Failure -> serverFailure(result)
            }
        }
    }

    internal fun researchSchool() {
        if (rejectIfAiDisabled() || mode !in setOf(AiMode.SCHOOL, AiMode.COMPARE)) return
        val application = app as MadApplication
        val account = application.activeDependencies
        val comparing = mode == AiMode.COMPARE
        if (account == null && (!comparing || comparisonFiles.size < 2)) {
            mutableUi.value = SummaryUiState(feedback = app.getString(R.string.school_connection_required))
            return
        }
        schoolOwner = account
        val goal = if (comparing) crawlGoal.ifBlank { app.getString(R.string.compare_default_goal) } else crawlGoal
        runOperation(cancellable = true) {
            val result = if (comparing) {
                val extras = comparisonFiles.map { (uri, name) -> ComparisonPdf(name) { readPdf(uri) } }
                personal.compareSchoolSchedules(goal, account?.school, extras)
            } else {
                val destination = serverSettings ?: return@runOperation SummaryUiState(feedback = app.getString(R.string.server_config_required))
                val owner = canvasOwnerKey
                if (owner == null && !mad.inDemo.value) return@runOperation SummaryUiState(feedback = app.getString(R.string.school_connection_required))
                researchOwnerKey = owner
                personal.askCanvas(goal, requireNotNull(account), mad.inDemo.value, destination) {
                    account === mad.activeDependencies && owner == canvasOwnerKey && aiUsage.value.enabled
                }
            }
            if (account !== application.activeDependencies) return@runOperation SummaryUiState()
            schoolResearchAnswer(result)
        }
    }

    internal fun startCanvasResearch() {
        if (mutableCanvasResearch.value != null) return
        val account = mad.activeDependencies
        val owner = canvasOwnerKey
        val destination = serverSettings
        val issue = when {
            !aiUsage.value.enabled -> R.string.ai_disabled_notice
            account == null || owner == null && !mad.inDemo.value -> R.string.school_connection_required
            destination == null -> R.string.server_config_required
            else -> null
        }
        if (issue != null) {
            mutableCanvasResearch.value = SummaryUiState(feedback = app.getString(issue))
            return
        }
        checkNotNull(account)
        canvasOwner = account
        popupOwnerKey = owner
        mutableCanvasResearch.value = SummaryUiState(generating = true, feedback = app.getString(R.string.canvas_research_working))
        canvasRequest = scope.launch {
            val result = try {
                schoolResearchAnswer(personal.askCanvas(app.getString(R.string.canvas_research_goal), account, mad.inDemo.value,
                    checkNotNull(destination)) {
                    account === mad.activeDependencies && canvasOwnerKey == owner && aiUsage.value.enabled
                })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                SummaryUiState(feedback = app.getString(R.string.server_failed))
            }
            currentCoroutineContext().ensureActive()
            if (account === mad.activeDependencies && canvasOwnerKey == owner && aiUsage.value.enabled) mutableCanvasResearch.value = result
            else closeCanvasResearch()
        }
    }

    internal fun closeCanvasResearch() {
        canvasRequest?.cancel()
        canvasRequest = null
        canvasOwner = null
        popupOwnerKey = null
        mutableCanvasResearch.value = null
    }

    private fun schoolResearchAnswer(result: ApiResult<SchoolResearchResult>): SummaryUiState = when (result) {
        is ApiResult.Success -> SummaryUiState(markdownAnswer = true, answer = buildString {
            appendLine(result.data.answer)
            if (result.data.sources.isNotEmpty()) {
                appendLine()
                appendLine(app.getString(R.string.school_sources))
                append(result.data.sources.joinToString("\n"))
            }
        })
        is ApiResult.Failure -> serverFailure(result)
    }

    internal fun forgetSchoolData() {
        request?.cancel()
        schoolOwner = null
        researchOwnerKey = null
        mutableQuestion.value = ""
        comparisonFiles = emptyMap()
        documentSections = emptyList()
        documentTitle = ""
        documentHeading = ""
        mutableDraft.value = SummaryDraft()
        documentCourse = null
        crawlGoal = ""
        mutableUi.value = SummaryUiState()
    }

    internal fun crawl() {
        if (rejectIfAiDisabled() || mode != AiMode.CRAWL) return
        val url = crawlUrl
        val goal = crawlGoal
        runOperation(progress = R.string.crawl_working, cancellable = true) {
            val reader = WebViewPageReader(app)
            var pages = 0
            val result = personal.crawl(url, goal) { page ->
                withContext(Dispatchers.Main.immediate) {
                    mutableUi.value = mutableUi.value.copy(feedback = app.getString(R.string.crawl_reading, ++pages, page.toString()))
                }
                reader.read(page)
            }
            when (result) {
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
        mutableUi.value = mutableUi.value.copy(generating = false, cancellable = false,
            feedback = app.getString(R.string.operation_cancelled))
    }

    private fun runOperation(
        progress: Int = R.string.server_working,
        failure: Int = R.string.server_failed,
        cancellable: Boolean = false,
        action: suspend () -> SummaryUiState,
    ) {
        if (mutableUi.value.generating || mutableUi.value.downloading) return
        mutableUi.value = SummaryUiState(generating = true, cancellable = cancellable, feedback = app.getString(progress))
        request = scope.launch {
            mutableUi.value = try {
                action().also { currentCoroutineContext().ensureActive() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                SummaryUiState(feedback = app.getString(failure))
            }
        }
    }

    private fun summaryAnswer(answer: String): SummaryUiState =
        if (answer.isBlank()) SummaryUiState(feedback = app.getString(R.string.quick_summary_empty_result))
        else SummaryUiState(answer = answer, resultCourse = sourceCourse, markdownAnswer = true)

    private fun serverFailure(result: ApiResult.Failure): SummaryUiState {
        val message = when (result.detail) {
            "canvas_roster_failed" -> R.string.canvas_roster_failed
            "canvas_consent_changed" -> R.string.operation_cancelled
            "school_compare_sources" -> R.string.compare_sources
            "school_compare_no_evidence" -> R.string.compare_no_evidence
            "pdf_access", "pdf_no_text", "pdf_encrypted", "document_too_large", "pdf_invalid" -> documentError(result.detail)
            "school_research_no_evidence" -> R.string.school_no_evidence
            "school_research_question" -> R.string.school_shorter_question
            "school_cache_empty" -> R.string.school_cache_empty
            "ai_server_not_configured" -> R.string.server_config_required
            "invalid_crawl_target" -> R.string.crawl_target_invalid
            "crawl_document_unavailable", "crawl_render_timeout", "crawl_render_failed" -> R.string.crawl_page_failed
            "crawl_step_limit" -> R.string.crawl_step_limit
            "crawl_tool_batch_too_large" -> R.string.crawl_tool_batch_too_large
            "crawl_tool_response_invalid" -> R.string.crawl_tool_response_invalid
            "crawl_incomplete_response" -> R.string.crawl_incomplete_response
            "summary_input" -> R.string.input_error
            "summary_no_evidence" -> R.string.summary_no_evidence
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
