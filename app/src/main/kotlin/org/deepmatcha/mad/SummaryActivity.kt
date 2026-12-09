package org.deepmatcha.mad

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.Formatter
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.CheckBox
import android.widget.RadioGroup
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.deepmatcha.mad.backend.ai.PersonalAiSettings
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.ResourceKind
import org.deepmatcha.mad.contract.SchoolDocumentRef
import org.deepmatcha.mad.contract.MadDependencies
import org.deepmatcha.mad.ondevice.litert.GemmaModelState
import org.deepmatcha.mad.ui.summary.SummaryScreen
import org.deepmatcha.mad.ui.summary.summaryMarkdownRenderer
import org.deepmatcha.mad.ui.theme.MoaTheme

class SummaryActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.withEnglishUi())
    }

    private val model by lazy { ViewModelProvider(this)[SummaryViewModel::class.java] }
    private val summaryRenderer by lazy { summaryMarkdownRenderer(this) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observing: Job? = null
    private var picking: Job? = null
    private var picker: AlertDialog? = null
    private var observedAccount: MadDependencies? = null
    private val mad get() = application as MadApplication
    private val quick get() = intent.getBooleanExtra(QUICK, false)
    private var quickServer by mutableStateOf<PersonalAiSettings?>(null)

    private val openPdf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.openPdf(uri)
    }
    private val comparePdfs = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        model.addComparisonFiles(uris)
    }

    private lateinit var source: EditText
    private lateinit var serverUrl: EditText
    private lateinit var serverModel: EditText
    private lateinit var serverKey: EditText
    private lateinit var removeKey: CheckBox

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (quick) {
            quickServer = model.serverSettings
            setContent {
                MoaTheme {
                    SummaryScreen(
                        viewModel = model,
                        noticeId = intent.getStringExtra(NOTICE_ID),
                        noticeOwner = intent.getStringExtra(NOTICE_OWNER),
                        server = quickServer,
                        onBack = ::finish,
                        onOpenAdvanced = { mode ->
                            startActivity(Intent(this, SummaryActivity::class.java).putExtra(OPEN_MODE, mode?.name))
                        },
                    )
                }
            }
            return
        }
        if (savedInstanceState == null) {
            AiMode.entries.find { it.name == intent.getStringExtra(OPEN_MODE) }?.let(model::switchMode)
        }
        setContentView(R.layout.activity_summary)
        findViewById<View>(R.id.analysis_back).setOnClickListener { finish() }
        source = findViewById(R.id.source_text)
        serverUrl = findViewById(R.id.server_url)
        serverModel = findViewById(R.id.server_model)
        serverKey = findViewById(R.id.server_key)
        removeKey = findViewById(R.id.remove_server_key)
        loadServerFields()
        findViewById<EditText>(R.id.canvas_question).apply {
            setText(model.canvasQuestion.value)
            doAfterTextChanged { model.editCanvasQuestion(it.toString()) }
        }
        findViewById<CheckBox>(R.id.canvas_material_only).setOnClickListener {
            model.setMaterialOnly((it as CheckBox).isChecked)
            renderCurrent()
        }
        source.setText(model.draft)
        source.doAfterTextChanged {
            model.edit(it.toString())
            renderCurrent()
        }
        for (field in listOf(serverUrl, serverModel, serverKey)) {
            field.doAfterTextChanged { renderCurrent() }
        }
        removeKey.setOnCheckedChangeListener { _, _ -> renderCurrent() }
        findViewById<EditText>(R.id.crawl_url).apply {
            setText(model.crawlUrl)
            doAfterTextChanged {
                model.crawlUrl = it.toString()
                renderCurrent()
            }
        }
        findViewById<EditText>(R.id.crawl_goal).apply {
            setText(model.crawlGoal)
            doAfterTextChanged {
                model.crawlGoal = it.toString()
                renderCurrent()
            }
        }
        findViewById<Switch>(R.id.ai_enabled_toggle).setOnClickListener { view ->
            model.setAiEnabled((view as Switch).isChecked)
            renderCurrent()
        }
        findViewById<RadioGroup>(R.id.ai_modes).apply {
            isSaveFromParentEnabled = false
            check(modeButton(model.mode))
            setOnCheckedChangeListener { _, id ->
                model.switchMode(when (id) {
                    R.id.mode_server -> AiMode.SERVER
                    R.id.mode_school -> AiMode.SCHOOL
                    R.id.mode_compare -> AiMode.COMPARE
                    R.id.mode_crawl -> AiMode.CRAWL
                    R.id.mode_device -> AiMode.DEVICE
                    else -> return@setOnCheckedChangeListener
                })
                renderCurrent()
            }
        }
        findViewById<Button>(R.id.pick_pdf).setOnClickListener { openPdf.launch(arrayOf("application/pdf")) }
        findViewById<Button>(R.id.add_compare_files).setOnClickListener { comparePdfs.launch(arrayOf("application/pdf")) }
        findViewById<Button>(R.id.clear_compare_files).setOnClickListener { model.clearComparisonFiles(); renderCurrent() }
        findViewById<Button>(R.id.clear_document).setOnClickListener { model.clearDocument(); renderCurrent() }
        findViewById<Button>(R.id.extract_schedule).setOnClickListener { model.extractSchedules() }
        findViewById<Button>(R.id.use_model).setOnClickListener { model.selectModel() }
        findViewById<Button>(R.id.cancel_download).setOnClickListener { model.cancelDownload() }
        findViewById<Button>(R.id.cancel_generation).setOnClickListener { model.cancelRequest() }
        findViewById<Button>(R.id.summarize).setOnClickListener {
            when (model.mode) {
                AiMode.DEVICE -> model.summarize()
                AiMode.SERVER -> model.summarizeOnServer()
                AiMode.SCHOOL, AiMode.COMPARE -> model.researchSchool()
                AiMode.CRAWL -> model.crawl()
            }
        }
        findViewById<Button>(R.id.save_server).setOnClickListener {
            val key = if (removeKey.isChecked) "" else serverKey.text.toString().takeUnless(String::isBlank)
            model.saveServer(serverUrl.text.toString(), serverModel.text.toString(), key)
        }
        findViewById<Button>(R.id.test_server).setOnClickListener { model.testServer() }
        findViewById<Button>(R.id.pick_source).setOnClickListener { pickResource() }
        findViewById<Button>(R.id.scan_course).setOnClickListener { pickResource(batch = true) }
        intent.getStringExtra(ASSIGNMENT_ID)?.let { id ->
            scope.launch {
                model.seedAssignment(id)
                if (source.text.toString() != model.draft) source.setText(model.draft)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (quick) quickServer = model.serverSettings
    }

    override fun onStart() {
        super.onStart()
        if (quick) {
            observing = scope.launch {
                val owner = mad.awaitActiveDependencies()
                mad.accountSession.state.combine(mad.inDemo) { _, _ -> mad.activeDependencies }.collect { account ->
                    if (account !== owner || model.accountChanged(account)) {
                        model.forgetSchoolData()
                        finish()
                    }
                }
            }
            return
        }
        observing = scope.launch {
            launch {
                mad.accountSession.state.combine(mad.inDemo) { _, _ -> mad.activeDependencies }.collect { account ->
                    val lostOwner = model.accountChanged(account)
                    if (lostOwner || (observedAccount != null && observedAccount !== account)) {
                        picker?.dismiss()
                        picking?.cancel()
                        if (!lostOwner) model.forgetSchoolData()
                        source.text.clear()
                        findViewById<EditText>(R.id.canvas_question).text.clear()
                        findViewById<EditText>(R.id.crawl_goal).text.clear()
                    }
                    observedAccount = account
                    renderCurrent()
                }
            }
            combine(model.models, model.ui, model.aiUsage) { models, ui, usage -> Triple(models, ui, usage) }
                .collect { (models, ui, usage) ->
                    if (ui.saved) {
                        model.acknowledgeSave()
                        loadServerFields()
                    }
                    render(models, ui, usage.enabled)
                }
        }
    }

    private fun renderCurrent() = render(model.models.value, model.ui.value, model.aiUsage.value.enabled)

    private fun modeButton(mode: AiMode) = when (mode) {
        AiMode.DEVICE -> R.id.mode_device
        AiMode.SERVER -> R.id.mode_server
        AiMode.SCHOOL -> R.id.mode_school
        AiMode.COMPARE -> R.id.mode_compare
        AiMode.CRAWL -> R.id.mode_crawl
    }

    private fun loadServerFields() {
        val saved = model.serverSettings
        serverUrl.setText(saved?.baseUrl.orEmpty())
        serverModel.setText(saved?.modelId.orEmpty())
        serverKey.text.clear()
        serverKey.setHint(if (saved?.hasCredential == true) R.string.server_key_saved else R.string.server_key)
        removeKey.isChecked = false
        removeKey.isVisible = saved?.hasCredential == true
    }

    private fun render(models: GemmaModelState, ui: SummaryUiState, aiEnabled: Boolean) {
        findViewById<RadioGroup>(R.id.ai_modes).check(modeButton(model.mode))
        val downloading = ui.downloading || models.download != null
        val busy = downloading || ui.generating
        val onDevice = model.mode == AiMode.DEVICE
        val web = model.mode == AiMode.CRAWL
        val school = model.mode == AiMode.SCHOOL
        val comparing = model.mode == AiMode.COMPARE
        val searching = web || school || comparing
        val choice = model.modelChoice
        val installed = choice in models.installed
        val server = model.serverSettings
        val serverSaved = server != null && serverUrl.text.toString().trim() == server.baseUrl &&
            serverModel.text.toString().trim() == server.modelId.orEmpty() &&
            serverKey.text.isBlank() && !removeKey.isChecked
        findViewById<Switch>(R.id.ai_enabled_toggle).apply {
            isChecked = aiEnabled
            isEnabled = !downloading
        }
        findViewById<View>(R.id.ai_disabled_notice).isVisible = !aiEnabled
        findViewById<View>(R.id.device_config).isVisible = onDevice
        findViewById<View>(R.id.server_config).isVisible = !onDevice
        findViewById<View>(R.id.server_http_notice).isVisible =
            serverUrl.text.toString().trim().startsWith("http://", ignoreCase = true)
        findViewById<View>(R.id.summary_input).isVisible = !searching
        findViewById<View>(R.id.crawl_input).isVisible = searching
        findViewById<View>(R.id.crawl_url).isVisible = web
        findViewById<TextView>(R.id.search_notice).setText(when {
            comparing -> R.string.compare_notice
            !school -> R.string.crawl_notice
            mad.activeDependencies == null -> R.string.school_connection_required
            else -> R.string.school_research_notice
        })
        for (id in listOf(R.id.mode_device, R.id.mode_server, R.id.mode_school, R.id.mode_compare, R.id.mode_crawl, R.id.server_url,
            R.id.server_model, R.id.remove_server_key, R.id.crawl_url, R.id.crawl_goal,
            R.id.pick_pdf, R.id.clear_document, R.id.add_compare_files, R.id.clear_compare_files)
        ) {
            findViewById<View>(id).isEnabled = !busy
        }
        serverKey.isEnabled = !busy && !removeKey.isChecked
        findViewById<Button>(R.id.save_server).isEnabled = !busy && serverUrl.text.isNotBlank() && !serverSaved
        findViewById<Button>(R.id.test_server).isEnabled = aiEnabled && !busy && serverSaved
        renderNoticeConsent(server.takeIf { serverSaved }, canChange = !busy)
        val size = getString(R.string.model_option, choice.label, Formatter.formatFileSize(this, choice.sizeBytes))
        findViewById<TextView>(R.id.model_size).text =
            if (installed) getString(R.string.model_installed, size) else size
        findViewById<Button>(R.id.use_model).apply {
            isEnabled = aiEnabled && !busy && choice != models.selected
            text = if (installed) getString(R.string.select_installed) else getString(R.string.download_model, choice.name)
        }
        val transfer = models.download
        findViewById<TextView>(R.id.model_status).text = when {
            transfer != null && transfer.bytes >= transfer.model.sizeBytes -> getString(R.string.download_verify, transfer.model.label)
            transfer != null -> getString(R.string.download_status, transfer.model.label,
                Formatter.formatFileSize(this, transfer.bytes), Formatter.formatFileSize(this, choice.sizeBytes))
            models.selected == choice -> getString(R.string.selected_model, choice.label)
            else -> getString(R.string.no_model)
        }
        findViewById<ProgressBar>(R.id.download_progress).apply {
            isVisible = ui.downloading
            isIndeterminate = transfer == null || transfer.bytes >= transfer.model.sizeBytes
            if (transfer != null) progress = (100 * transfer.bytes / transfer.model.sizeBytes).toInt()
        }
        findViewById<Button>(R.id.cancel_download).isVisible = ui.downloading
        findViewById<Button>(R.id.cancel_generation).isVisible = ui.cancellable
        source.isEnabled = !busy
        val asking = model.mode == AiMode.SERVER && model.usesCanvasQuestion
        val owner = model.canvasOwnerKey
        val canSetCanvas = model.mode == AiMode.SERVER && owner != null && server != null && serverSaved
        findViewById<CheckBox>(R.id.allow_canvas_questions).apply {
            isVisible = canSetCanvas
            isEnabled = aiEnabled && !busy && canSetCanvas
            isChecked = canSetCanvas && model.canvasDefault
            setOnClickListener {
                if (owner != null && server != null) model.setCanvasDefault(owner, server, isChecked)
                renderCurrent()
            }
        }
        findViewById<TextView>(R.id.canvas_consent).apply {
            isVisible = canSetCanvas
            if (server != null) text = getString(R.string.canvas_default_consent, server.baseUrl)
        }
        findViewById<CheckBox>(R.id.canvas_material_only).apply {
            isVisible = model.mode == AiMode.SERVER && model.canvasDefault && !model.hasInput
            isChecked = model.materialOnly.value
            isEnabled = !busy
        }
        findViewById<EditText>(R.id.canvas_question).apply {
            isVisible = asking
            isEnabled = !busy
        }
        source.isVisible = !model.hasDocument && !asking
        findViewById<TextView>(R.id.document_preview).apply {
            isVisible = model.hasDocument
            if (model.hasDocument) text = model.documentTitle + "\n" + model.documentPreview
        }
        findViewById<TextView>(R.id.source_course).apply {
            val course = model.sourceCourse
            isVisible = course != null
            text = course?.let { getString(R.string.summary_course, it) }
        }
        findViewById<View>(R.id.clear_document).isVisible = model.hasDocument
        findViewById<View>(R.id.compare_files).isVisible = comparing
        val names = model.comparisonTitles
        findViewById<TextView>(R.id.compare_file_names).apply {
            isVisible = names.isNotEmpty()
            text = names.joinToString("\n")
        }
        findViewById<View>(R.id.clear_compare_files).isVisible = names.isNotEmpty()
        findViewById<Button>(R.id.extract_schedule).apply {
            isVisible = onDevice
            isEnabled = aiEnabled && !busy && choice == models.selected && model.hasInput
        }
        findViewById<Button>(R.id.scan_course).apply {
            isVisible = onDevice
            isEnabled = aiEnabled && !busy && choice == models.selected && mad.activeDependencies != null
        }
        findViewById<EditText>(R.id.crawl_goal).setHint(if (comparing) R.string.compare_goal else R.string.crawl_goal)
        findViewById<Button>(R.id.pick_source).isEnabled = !busy && mad.activeDependencies != null
        findViewById<Button>(R.id.summarize).apply {
            setText(when {
                web -> R.string.start_web_research
                comparing -> R.string.compare_run
                asking -> R.string.canvas_question_send
                searching -> R.string.start_crawl
                else -> R.string.summarize
            })
            isEnabled = aiEnabled && !busy && when (model.mode) {
                AiMode.DEVICE -> models.selected == choice && model.hasInput
                AiMode.SERVER -> serverSaved && (model.hasInput || asking)
                AiMode.SCHOOL -> serverSaved && mad.activeDependencies != null && model.crawlGoal.isNotBlank()
                AiMode.COMPARE -> serverSaved && (mad.activeDependencies != null || names.size >= 2)
                AiMode.CRAWL -> serverSaved && model.crawlUrl.isNotBlank() && model.crawlGoal.isNotBlank()
            }
        }
        findViewById<TextView>(R.id.feedback).apply {
            text = ui.feedback
            isVisible = ui.feedback.isNotBlank()
        }
        findViewById<TextView>(R.id.result_course).apply {
            isVisible = ui.resultCourse != null && ui.answer.isNotEmpty()
            text = ui.resultCourse?.let { getString(R.string.summary_course, it) }
        }
        findViewById<TextView>(R.id.answer).apply {
            val content = ui.markdownAnswer to ui.answer
            if (tag != content) {
                if (ui.markdownAnswer) summaryRenderer.setMarkdown(this, ui.answer) else text = ui.answer
                tag = content
            }
        }
    }

    private fun renderNoticeConsent(server: PersonalAiSettings?, canChange: Boolean) {
        val check = findViewById<CheckBox>(R.id.allow_notice_server)
        val owner = mad.noticeOwner
        check.isVisible = model.mode == AiMode.SERVER && owner != null
        if (!check.isVisible || owner == null || server == null) {
            check.isChecked = false
            check.isEnabled = false
            check.setOnClickListener(null)
            return
        }
        val destination = server.copy(hasCredential = false)
        check.isChecked = mad.noticeServerFor(owner)?.copy(hasCredential = false) == destination
        check.isEnabled = canChange
        check.setOnClickListener {
            if (mad.noticeOwner == owner && model.serverSettings?.copy(hasCredential = false) == destination) {
                mad.setNoticeServer(owner, if (check.isChecked) destination else null)
            }
            renderCurrent()
        }
    }

    private fun pickResource(batch: Boolean = false) {
        if (picking?.isActive == true) return
        picking = scope.launch {
            try {
                val account = mad.awaitActiveDependencies() ?: return@launch
                val school = account.school
                val entries = mutableListOf<Pair<String, SchoolDocumentRef>>()
                var incomplete = false
                for (course in school.observeCourses().first()) {
                    when (val result = school.listDocuments(course.id)) {
                        is ApiResult.Failure -> incomplete = true
                        is ApiResult.Success -> entries.addAll(result.data.map { doc -> course.name.ifBlank { getString(R.string.unknown_course_name) } to doc })
                    }
                }
                entries.sortWith(compareByDescending<Pair<String, SchoolDocumentRef>> { it.second.kind == ResourceKind.FILE }
                    .thenByDescending { it.second.textLength }
                    .thenBy { it.second.title })
                if (account !== mad.activeDependencies) return@launch
                if (incomplete) Toast.makeText(this@SummaryActivity, R.string.partial_documents, Toast.LENGTH_LONG).show()
                if (entries.isEmpty()) {
                    if (!incomplete) Toast.makeText(this@SummaryActivity, R.string.no_resources, Toast.LENGTH_SHORT).show()
                    return@launch
                }
                if (batch) {
                    val courses = entries.groupBy { it.second.courseId }.values.toList()
                    picker = AlertDialog.Builder(this@SummaryActivity)
                        .setTitle(R.string.scan_course)
                        .setItems(courses.map { it.first().first }.toTypedArray()) { _, which ->
                            val group = courses[which]
                            if (account === mad.activeDependencies) {
                                selectDocuments(account, group.first().first, group.map { it.second })
                            }
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                    return@launch
                }
                picker = AlertDialog.Builder(this@SummaryActivity)
                    .setTitle(R.string.pick_source)
                    .setItems(entries.map { (course, doc) ->
                        course + " · " + documentLabel(doc)
                    }.toTypedArray()) { _, which ->
                        if (account === mad.activeDependencies) {
                            val (course, doc) = entries[which]
                            model.openSchoolDocument(account, doc, course)
                        }
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(this@SummaryActivity, R.string.resources_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun documentLabel(doc: SchoolDocumentRef): String = when (doc.kind) {
        ResourceKind.FILE -> "PDF · " + doc.title
        else -> getString(R.string.document_with_length, doc.title, doc.textLength)
    }

    private fun selectDocuments(account: MadDependencies, course: String, documents: List<SchoolDocumentRef>) {
        val selected = BooleanArray(documents.size) { i ->
            documents[i].kind == ResourceKind.FILE || documents[i].textLength >= 400
        }
        val labels = documents.map(::documentLabel)
        val dialog = AlertDialog.Builder(this)
            .setTitle(course)
            .setMultiChoiceItems(labels.toTypedArray(), selected) { dialog, index, checked ->
                selected[index] = checked
                (dialog as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = selected.any { it }
            }
            .setPositiveButton(R.string.scan_selected) { _, _ ->
                if (account === mad.activeDependencies) {
                    model.scanCourseDocuments(account, course, documents.filterIndexed { index, _ -> selected[index] })
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = selected.any { it }
        picker = dialog
    }

    override fun onStop() {
        observing?.cancel()
        picking?.cancel()
        picker?.dismiss()
        picker = null
        super.onStop()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
    companion object {
        private const val ASSIGNMENT_ID = "assignment_id"
        private const val NOTICE_ID = "notice_id"
        private const val QUICK = "quick_summary"
        private const val NOTICE_OWNER = "notice_owner"
        private const val OPEN_MODE = "open_mode"

        internal fun quickIntent(context: Context, notice: LatestNoticeBrief?) =
            Intent(context, SummaryActivity::class.java).putExtra(QUICK, true)
                .putExtra(NOTICE_ID, notice?.noticeId)
                .putExtra(NOTICE_OWNER, (context.applicationContext as MadApplication).noticeOwner)

        fun intent(context: Context, assignmentId: String): Intent =
            Intent(context, SummaryActivity::class.java).putExtra(ASSIGNMENT_ID, assignmentId)
    }
}
