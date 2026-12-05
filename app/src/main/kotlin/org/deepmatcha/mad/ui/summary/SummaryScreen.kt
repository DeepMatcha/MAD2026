package org.deepmatcha.mad.ui.summary

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.deepmatcha.mad.AiMode
import org.deepmatcha.mad.BuildConfig
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.R
import org.deepmatcha.mad.SummaryViewModel
import org.deepmatcha.mad.isAllowedForBuild
import org.deepmatcha.mad.backend.ai.PersonalAiSettings
import org.deepmatcha.mad.backend.ai.visibleSchoolText
import org.deepmatcha.mad.contract.MadDependencies
import org.deepmatcha.mad.ui.components.MoaModelDownloadDialog

@Composable
internal fun SummaryScreen(
    viewModel: SummaryViewModel,
    noticeId: String?,
    server: PersonalAiSettings?,
    onBack: () -> Unit,
    onServerSettings: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as MadApplication
    val models by viewModel.models.collectAsState()
    val ui by viewModel.ui.collectAsState()
    val aiEnabled by viewModel.aiEnabled.collectAsState()
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val listState = rememberLazyListState()
    var mode by remember(viewModel) { mutableStateOf(viewModel.mode) }
    var source by remember(viewModel) { mutableStateOf(viewModel.draft) }
    var downloadPrompt by remember { mutableStateOf(false) }
    var choosingSource by remember { mutableStateOf(false) }
    var sourceOptions by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var sourceOwner by remember { mutableStateOf<MadDependencies?>(null) }
    var sourceMessage by remember { mutableStateOf<Int?>(null) }

    val model = viewModel.modelChoice
    val size = Formatter.formatFileSize(context, model.sizeBytes)
    val downloaded = model in models.installed
    val deviceReady = models.selected == model
    val downloading = ui.downloading || models.download != null
    val busy = ui.generating || downloading
    val serverReady = server?.isAllowedForBuild() == true

    LaunchedEffect(noticeId) {
        if (noticeId != null) {
            if (viewModel.seedNotice(noticeId)) source = viewModel.draft
            else sourceMessage = R.string.resources_failed
        }
    }
    LaunchedEffect(ui.answer) {
        if (ui.answer.isNotBlank()) listState.animateScrollToItem(3)
    }

    fun setSource(value: String) {
        source = value
        viewModel.edit(value)
    }

    fun chooseSource() {
        if (choosingSource) return
        choosingSource = true
        sourceMessage = null
        scope.launch {
            try {
                val owner = app.awaitActiveDependencies() ?: return@launch
                val courses = owner.school.observeCourses().first()
                val options = courses.flatMap { course ->
                    owner.school.observeResources(course.id).first().mapNotNull { resource ->
                        val body = resource.contentText?.let(::visibleSchoolText)?.takeIf(String::isNotBlank)
                            ?: return@mapNotNull null
                        val title = visibleSchoolText(resource.title)
                        "${course.name} · $title" to "$title\n\n$body"
                    }
                }
                if (owner !== app.activeDependencies) return@launch
                if (options.isEmpty()) {
                    sourceMessage = R.string.quick_no_resources
                } else {
                    sourceOwner = owner
                    sourceOptions = options
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                sourceMessage = R.string.resources_failed
            } finally {
                choosingSource = false
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding(),
        state = listState,
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.quick_back))
                }
                Text(stringResource(R.string.quick_summary_title), style = MaterialTheme.typography.headlineSmall)
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(stringResource(R.string.ai_enabled_toggle), style = MaterialTheme.typography.titleMedium)
                        Switch(
                            checked = aiEnabled,
                            enabled = !downloading,
                            onCheckedChange = viewModel::setAiEnabled,
                        )
                    }
                    if (!aiEnabled) {
                        Text(stringResource(R.string.ai_disabled_notice), style = MaterialTheme.typography.bodySmall)
                    }
                    Text(stringResource(R.string.quick_summary_model), style = MaterialTheme.typography.titleMedium)
                    Column(Modifier.selectableGroup()) {
                        SummaryModelOption(
                            stringResource(R.string.model_option, model.label, size),
                            mode == AiMode.DEVICE,
                            !busy,
                        ) { mode = AiMode.DEVICE; viewModel.switchMode(mode) }
                        SummaryModelOption(
                            stringResource(R.string.quick_server_label),
                            mode == AiMode.SERVER,
                            !busy,
                        ) { mode = AiMode.SERVER; viewModel.switchMode(mode) }
                    }
                    if (mode == AiMode.DEVICE) {
                        if (deviceReady) Text(stringResource(R.string.selected_model, model.label))
                        else TextButton(
                            enabled = aiEnabled && !busy,
                            onClick = { if (downloaded) viewModel.selectModel() else downloadPrompt = true },
                        ) {
                            Text(
                                if (downloaded) stringResource(R.string.select_installed)
                                else stringResource(R.string.download_model, model.name)
                            )
                        }
                        if (ui.downloading) {
                            val bytes = models.download?.bytes
                            if (bytes == null || bytes >= model.sizeBytes) LinearProgressIndicator(Modifier.fillMaxWidth())
                            else {
                                LinearProgressIndicator(
                                    progress = { (bytes.toDouble() / model.sizeBytes).toFloat().coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(stringResource(R.string.download_status, model.label, Formatter.formatFileSize(context, bytes), size))
                            }
                            TextButton(onClick = viewModel::cancelDownload) { Text(stringResource(R.string.cancel_download)) }
                        } else if (!deviceReady && !ui.generating && ui.feedback.isNotBlank()) Text(ui.feedback)
                    } else {
                        if (server != null) {
                            Text(server.modelId ?: stringResource(R.string.quick_server_default_model))
                            Text(
                                stringResource(
                                    if (serverReady) R.string.quick_server_consent
                                    else if (BuildConfig.DEBUG) R.string.server_https_required_debug
                                    else R.string.server_https_required
                                )
                            )
                        }
                        TextButton(onClick = onServerSettings, enabled = !busy) { Text(stringResource(R.string.quick_server_settings)) }
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (app.activeDependencies != null) {
                    TextButton(onClick = ::chooseSource, enabled = !busy && !choosingSource) {
                        Text(stringResource(R.string.quick_source_picker))
                    }
                }
                sourceMessage?.let { Text(stringResource(it)) }
                OutlinedTextField(
                    value = source,
                    onValueChange = ::setSource,
                    label = { Text(stringResource(R.string.quick_summary_source)) },
                    minLines = 4,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        focusManager.clearFocus()
                        if (mode == AiMode.SERVER) viewModel.summarizeOnServer() else viewModel.summarize()
                    },
                    enabled = aiEnabled && !busy && source.isNotBlank() &&
                        if (mode == AiMode.SERVER) serverReady else deviceReady,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.quick_summarize)) }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.quick_summary_result), style = MaterialTheme.typography.titleMedium)
                    if (ui.generating) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (ui.feedback.isNotBlank() && (ui.generating || mode == AiMode.SERVER || deviceReady)) {
                        Text(ui.feedback)
                    }
                    if (ui.answer.isNotBlank()) {
                        SelectionContainer { Text(ui.answer) }
                    } else if (!ui.generating && ui.feedback.isBlank()) {
                        Text(stringResource(R.string.quick_summary_placeholder))
                    }
                    if (ui.cancellable) {
                        TextButton(onClick = viewModel::cancelRequest) { Text(stringResource(android.R.string.cancel)) }
                    }
                }
            }
        }
    }

    if (downloadPrompt) {
        MoaModelDownloadDialog(
            modelName = model.label,
            sizeLabel = size,
            onConfirm = { downloadPrompt = false; viewModel.selectModel() },
            onDismiss = { downloadPrompt = false },
        )
    }
    sourceOptions?.let { options ->
        AlertDialog(
            title = { Text(stringResource(R.string.quick_source_picker)) },
            text = {
                LazyColumn {
                    items(options) { (title, body) ->
                        TextButton(onClick = {
                            val owner = sourceOwner
                            if (owner != null && viewModel.editSchoolDraft(owner, body)) {
                                source = viewModel.draft
                            }
                            sourceOptions = null
                        }) { Text(title) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { sourceOptions = null }) { Text(stringResource(android.R.string.cancel)) } },
            onDismissRequest = { sourceOptions = null },
        )
    }
}

@Composable
private fun SummaryModelOption(text: String, selected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Text(text)
    }
}
