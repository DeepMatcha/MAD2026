package org.deepmatcha.mad

import org.deepmatcha.mad.backend.ai.visibleSchoolText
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
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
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
import org.deepmatcha.mad.contract.MadDependencies
import org.deepmatcha.mad.ondevice.litert.GemmaModel
import org.deepmatcha.mad.ondevice.litert.GemmaModelState

class SummaryActivity : ComponentActivity() {
    private val model by lazy { ViewModelProvider(this)[SummaryViewModel::class.java] }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observing: Job? = null
    private var picking: Job? = null
    private var picker: AlertDialog? = null
    private var observedAccount: MadDependencies? = null
    private val mad get() = application as MadApplication

    private lateinit var source: EditText
    private lateinit var serverUrl: EditText
    private lateinit var serverModel: EditText
    private lateinit var serverKey: EditText
    private lateinit var removeKey: CheckBox

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_summary)
        source = findViewById(R.id.source_text)
        serverUrl = findViewById(R.id.server_url)
        serverModel = findViewById(R.id.server_model)
        serverKey = findViewById(R.id.server_key)
        removeKey = findViewById(R.id.remove_server_key)
        loadServerFields()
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
        findViewById<RadioGroup>(R.id.ai_modes).apply {
            isSaveEnabled = false
            check(when (model.mode) {
                AiMode.DEVICE -> R.id.mode_device
                AiMode.SERVER -> R.id.mode_server
                AiMode.SCHOOL -> R.id.mode_school
                AiMode.CRAWL -> R.id.mode_crawl
            })
            setOnCheckedChangeListener { _, id ->
                model.switchMode(when (id) {
                    R.id.mode_server -> AiMode.SERVER
                    R.id.mode_school -> AiMode.SCHOOL
                    R.id.mode_crawl -> AiMode.CRAWL
                    else -> AiMode.DEVICE
                })
                renderCurrent()
            }
        }
        findViewById<Button>(R.id.use_model).setOnClickListener { model.selectModel() }
        findViewById<Button>(R.id.cancel_download).setOnClickListener { model.cancelDownload() }
        findViewById<Button>(R.id.cancel_generation).setOnClickListener { model.cancelRequest() }
        findViewById<Button>(R.id.summarize).setOnClickListener {
            when (model.mode) {
                AiMode.DEVICE -> model.summarize()
                AiMode.SERVER -> model.summarizeOnServer()
                AiMode.SCHOOL -> model.researchSchool()
                AiMode.CRAWL -> model.crawl()
            }
        }
        findViewById<Button>(R.id.save_server).setOnClickListener {
            val key = if (removeKey.isChecked) "" else serverKey.text.toString().takeUnless(String::isBlank)
            model.saveServer(serverUrl.text.toString(), serverModel.text.toString(), key)
        }
        findViewById<Button>(R.id.test_server).setOnClickListener { model.testServer() }
        findViewById<Button>(R.id.pick_source).setOnClickListener { pickResource() }
        intent.getStringExtra(ASSIGNMENT_ID)?.let { id ->
            scope.launch {
                model.seedAssignment(id)
                if (source.text.toString() != model.draft) source.setText(model.draft)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        observing = scope.launch {
            launch {
                mad.accountSession.state.combine(mad.inDemo) { _, _ -> mad.activeDependencies }.collect { account ->
                    if (observedAccount != null && observedAccount !== account) {
                        picker?.dismiss()
                        picking?.cancel()
                        model.forgetSchoolData()
                        source.text.clear()
                        findViewById<EditText>(R.id.crawl_goal).text.clear()
                    }
                    observedAccount = account
                    renderCurrent()
                }
            }
            model.models.combine(model.ui) { models, ui -> models to ui }
                .collect { (models, ui) ->
                    if (ui.saved) {
                        model.acknowledgeSave()
                        loadServerFields()
                    }
                    render(models, ui)
                }
        }
    }

    private fun renderCurrent() = render(model.models.value, model.ui.value)

    private fun loadServerFields() {
        val saved = model.serverSettings
        serverUrl.setText(saved?.baseUrl.orEmpty())
        serverModel.setText(saved?.modelId.orEmpty())
        serverKey.text.clear()
        serverKey.setHint(if (saved?.hasCredential == true) R.string.server_key_saved else R.string.server_key)
        removeKey.isChecked = false
        removeKey.isVisible = saved?.hasCredential == true
    }

    private fun render(models: GemmaModelState, ui: SummaryUiState) {
        val busy = ui.downloading || ui.generating || models.download != null
        val onDevice = model.mode == AiMode.DEVICE
        val web = model.mode == AiMode.CRAWL
        val school = model.mode == AiMode.SCHOOL
        val searching = web || school
        val e4b = GemmaModel.E4B
        val installed = e4b in models.installed
        val server = model.serverSettings
        val serverSaved = server != null && serverUrl.text.toString().trim() == server.baseUrl &&
            serverModel.text.toString().trim() == server.modelId.orEmpty() &&
            serverKey.text.isBlank() && !removeKey.isChecked
        findViewById<View>(R.id.device_config).isVisible = onDevice
        findViewById<View>(R.id.server_config).isVisible = !onDevice
        findViewById<View>(R.id.summary_input).isVisible = !searching
        findViewById<View>(R.id.crawl_input).isVisible = searching
        findViewById<View>(R.id.crawl_url).isVisible = web
        findViewById<TextView>(R.id.search_notice).setText(when {
            !school -> R.string.crawl_notice
            mad.activeDependencies == null -> R.string.school_connection_required
            else -> R.string.school_research_notice
        })
        for (id in listOf(R.id.mode_device, R.id.mode_server, R.id.mode_school, R.id.mode_crawl, R.id.server_url,
            R.id.server_model, R.id.remove_server_key, R.id.crawl_url, R.id.crawl_goal)
        ) {
            findViewById<View>(id).isEnabled = !busy
        }
        serverKey.isEnabled = !busy && !removeKey.isChecked
        findViewById<Button>(R.id.save_server).isEnabled = !busy && serverUrl.text.isNotBlank() && !serverSaved
        findViewById<Button>(R.id.test_server).isEnabled = !busy && serverSaved
        val size = getString(R.string.model_option, e4b.label, Formatter.formatFileSize(this, e4b.sizeBytes))
        findViewById<TextView>(R.id.model_size).text =
            if (installed) getString(R.string.model_installed, size) else size
        findViewById<Button>(R.id.use_model).apply {
            isEnabled = !busy && e4b != models.selected
            setText(if (installed) R.string.select_installed else R.string.download_model)
        }
        val transfer = models.download
        findViewById<TextView>(R.id.model_status).text = when {
            transfer != null && transfer.bytes >= transfer.model.sizeBytes -> getString(R.string.download_verify, e4b.label)
            transfer != null -> getString(R.string.download_status, e4b.label,
                Formatter.formatFileSize(this, transfer.bytes), Formatter.formatFileSize(this, e4b.sizeBytes))
            models.selected == e4b -> getString(R.string.selected_model, e4b.label)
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
        findViewById<Button>(R.id.pick_source).isEnabled = !busy && mad.activeDependencies != null
        findViewById<Button>(R.id.summarize).apply {
            setText(if (searching) R.string.start_crawl else R.string.summarize)
            isEnabled = !busy && when (model.mode) {
                AiMode.DEVICE -> models.selected == e4b && model.draft.isNotBlank()
                AiMode.SERVER -> serverSaved && model.draft.isNotBlank()
                AiMode.SCHOOL -> serverSaved && mad.activeDependencies != null && model.crawlGoal.isNotBlank()
                AiMode.CRAWL -> serverSaved && model.crawlUrl.isNotBlank() && model.crawlGoal.isNotBlank()
            }
        }
        findViewById<TextView>(R.id.feedback).text = ui.feedback
        findViewById<TextView>(R.id.answer).text = ui.answer
    }

    private fun pickResource() {
        if (picking?.isActive == true) return
        picking = scope.launch {
            try {
                val account = mad.awaitActiveDependencies() ?: return@launch
                val school = account.school
                val entries = school.observeCourses().first().flatMap { course ->
                    school.observeResources(course.id).first().mapNotNull { resource ->
                        val body = resource.contentText?.let(::visibleSchoolText)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        "${course.name} · ${resource.title}" to "${resource.title}\n\n$body"
                    }
                }
                if (account !== mad.activeDependencies) return@launch
                if (entries.isEmpty()) {
                    Toast.makeText(this@SummaryActivity, R.string.no_resources, Toast.LENGTH_SHORT).show()
                    return@launch
                }
                picker = AlertDialog.Builder(this@SummaryActivity)
                    .setTitle(R.string.pick_source)
                    .setItems(entries.map { it.first }.toTypedArray()) { _, which -> source.setText(entries[which].second) }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(this@SummaryActivity, R.string.resources_failed, Toast.LENGTH_SHORT).show()
            }
        }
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

        fun intent(context: Context, assignmentId: String): Intent =
            Intent(context, SummaryActivity::class.java).putExtra(ASSIGNMENT_ID, assignmentId)
    }
}
