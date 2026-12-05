package org.deepmatcha.mad.ui.summary

import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.SummaryViewModel
import org.deepmatcha.mad.ondevice.litert.GemmaModel
import org.deepmatcha.mad.ui.components.MoaModelDownloadDialog
import org.deepmatcha.mad.ui.theme.MoaBlue
import org.deepmatcha.mad.ui.theme.MoaRed

private val SummaryText = Color(0xFF171923)
private val SummarySubtext = Color(0xFF818995)
private val SummaryBackground = Color(0xFFF8F9FB)

/** Compose UI for the existing model store and SummaryViewModel. No inference code lives here. */
@Composable
fun SummaryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = context as ComponentActivity
    val viewModel = remember(activity) {
        ViewModelProvider(activity)[SummaryViewModel::class.java]
    }
    val modelState by viewModel.models.collectAsState()
    val ui by viewModel.ui.collectAsState()
    val scope = rememberCoroutineScope()

    var selectedModel by remember(viewModel) { mutableStateOf(viewModel.choice) }
    var sourceText by remember(viewModel) { mutableStateOf(viewModel.draft) }
    var confirmDownload by remember { mutableStateOf<GemmaModel?>(null) }
    var sourceOptions by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var showSourcePicker by remember { mutableStateOf(false) }
    var sourceLoading by remember { mutableStateOf(false) }
    var sourceMessage by remember { mutableStateOf<String?>(null) }

    val download = modelState.download
    val busy = ui.downloading || ui.generating || download != null
    val ready = selectedModel != null && selectedModel == modelState.selected

    BackHandler(onBack = onBack)

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(SummaryBackground),
        contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 125.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로 가기")
                }
                Spacer(Modifier.width(5.dp))
                Column {
                    Text("AI 자료 요약", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = SummaryText)
                    Text("강의 자료를 간단하게 정리해 보세요", fontSize = 12.sp, color = SummarySubtext)
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("1. 모델 선택", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = SummaryText)
                    Text("처음 사용할 때 모델을 내려받습니다. Wi-Fi 환경을 권장해요.", fontSize = 12.sp, color = SummarySubtext)

                    GemmaModel.entries.forEach { option ->
                        val installed = option in modelState.installed
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (selectedModel == option) Color(0xFFEFF4FF) else Color(0xFFF8F9FB),
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable(enabled = !busy) {
                                    selectedModel = option
                                    viewModel.choice = option
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedModel == option,
                                enabled = !busy,
                                onClick = {
                                    selectedModel = option
                                    viewModel.choice = option
                                }
                            )
                            Spacer(Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(option.label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = SummaryText)
                                Text(
                                    "${Formatter.formatFileSize(context, option.sizeBytes)} · " +
                                        if (installed) "설치됨" else "다운로드 필요",
                                    fontSize = 12.sp,
                                    color = SummarySubtext
                                )
                            }
                            if (modelState.selected == option) {
                                Text("사용 중", fontSize = 11.sp, color = MoaBlue, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Button(
                        enabled = !busy && selectedModel != null && modelState.selected != selectedModel,
                        onClick = {
                            val model = selectedModel ?: return@Button
                            if (model in modelState.installed) {
                                viewModel.choice = model
                                viewModel.selectModel()
                            } else {
                                confirmDownload = model
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            when {
                                ready -> "현재 모델 사용 중"
                                selectedModel in modelState.installed -> "이 모델 선택"
                                else -> "다운로드 후 선택"
                            }
                        )
                    }
                    if (download != null) {
                        val progress = (download.bytes.toFloat() / download.model.sizeBytes.toFloat())
                            .coerceIn(0f, 1f)
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                        Text(
                            "${download.model.label}: ${Formatter.formatFileSize(context, download.bytes)} / " +
                                Formatter.formatFileSize(context, download.model.sizeBytes),
                            fontSize = 12.sp,
                            color = SummarySubtext
                        )
                    }
                    if (ui.downloading) {
                        OutlinedButton(onClick = viewModel::cancelDownload) {
                            Text("모델 다운로드 취소")
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("2. 요약할 자료", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = SummaryText)
                    Text("동기화한 자료를 선택하거나 본문을 직접 입력할 수 있어요.", fontSize = 12.sp, color = SummarySubtext)
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !sourceLoading && !ui.generating,
                        onClick = {
                            sourceLoading = true
                            sourceMessage = null
                            scope.launch {
                                try {
                                    val school = (activity.application as MadApplication).dependencies.school
                                    sourceOptions = school.observeCourses().first().flatMap { course ->
                                        school.observeResources(course.id).first().mapNotNull { resource ->
                                            val body = resource.contentText?.takeIf { it.isNotBlank() }
                                                ?: return@mapNotNull null
                                            "${course.name} · ${resource.title}" to "${resource.title}\n\n$body"
                                        }
                                    }
                                    if (sourceOptions.isEmpty()) {
                                        sourceMessage = "불러올 자료가 없어요. 아래 입력란에 텍스트를 붙여넣어 주세요."
                                    } else {
                                        showSourcePicker = true
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    sourceMessage = "자료를 불러오지 못했어요. 다시 시도해 주세요."
                                } finally {
                                    sourceLoading = false
                                }
                            }
                        }
                    ) {
                        if (sourceLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                        }
                        Text("학교 자료에서 선택")
                    }
                    if (sourceMessage != null) {
                        Text(sourceMessage.orEmpty(), color = SummarySubtext, fontSize = 12.sp)
                    }
                    OutlinedTextField(
                        value = sourceText,
                        onValueChange = {
                            sourceText = it
                            viewModel.edit(it)
                        },
                        enabled = !ui.generating,
                        label = { Text("요약할 텍스트") },
                        placeholder = { Text("공지나 강의 내용을 붙여넣어 주세요.") },
                        modifier = Modifier.fillMaxWidth().height(190.dp),
                        shape = RoundedCornerShape(14.dp)
                    )
                }
            }
        }

        item {
            Button(
                onClick = { viewModel.summarize() },
                enabled = !busy && ready && sourceText.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                if (ui.generating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text(if (ui.generating) "요약 중..." else "요약하기")
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("3. 요약 결과", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = SummaryText)
                    HorizontalDivider(color = Color(0xFFEDF0F5))
                    if (ui.generating) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("요약을 생성하고 있어요.", fontSize = 13.sp, color = SummarySubtext)
                        }
                    }
                    if (ui.feedback.isNotBlank()) {
                        Text(ui.feedback, color = if (ui.generating) SummarySubtext else MoaRed, fontSize = 13.sp)
                    }
                    Text(
                        text = ui.answer.ifBlank { "요약을 실행하면 이곳에 결과가 표시돼요." },
                        color = if (ui.answer.isBlank()) SummarySubtext else SummaryText,
                        fontSize = 14.sp,
                        lineHeight = 22.sp
                    )
                }
            }
        }
    }

    val pendingModel = confirmDownload
    if (pendingModel != null) {
        MoaModelDownloadDialog(
            modelName = pendingModel.label,
            sizeLabel = Formatter.formatFileSize(context, pendingModel.sizeBytes),
            onConfirm = {
                viewModel.choice = pendingModel
                viewModel.selectModel()
                confirmDownload = null
            },
            onDismiss = { confirmDownload = null },
        )
    }

    if (showSourcePicker) {
        AlertDialog(
            onDismissRequest = { showSourcePicker = false },
            title = { Text("요약할 학교 자료 선택") },
            text = {
                Column(
                    modifier = Modifier.height(360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    sourceOptions.forEach { (title, body) ->
                        Text(
                            title,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    sourceText = body
                                    viewModel.edit(body)
                                    showSourcePicker = false
                                }
                                .padding(vertical = 10.dp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 14.sp
                        )
                        HorizontalDivider(color = Color(0xFFF2F4F7))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSourcePicker = false }) { Text("닫기") } }
        )
    }
}
