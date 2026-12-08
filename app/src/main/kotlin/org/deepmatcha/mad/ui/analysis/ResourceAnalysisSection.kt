package org.deepmatcha.mad.ui.analysis

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.deepmatcha.mad.contract.AIReadiness
import org.deepmatcha.mad.contract.AnalysisResult
import org.deepmatcha.mad.contract.AnalysisState
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.ExtractedItem
import org.deepmatcha.mad.contract.ExtractedKind
import org.deepmatcha.mad.contract.JobState
import org.deepmatcha.mad.contract.JobStatus
import org.deepmatcha.mad.contract.MadDependencies
import org.deepmatcha.mad.ui.theme.MoaBlue
import org.deepmatcha.mad.ui.theme.MoaRed

private val SectionInk = Color(0xFF171923)
private val SectionSub = Color(0xFF8A8A99)
private val SectionBorder = Color(0xFFE6E6EC)
private val SoftBlue = Color(0xFFEEF3FA)
private val SoftAmber = Color(0xFFFFF6E5)
private val AmberInk = Color(0xFF9A5B13)
private val SoftRed = Color(0xFFFDECEC)
private val SoftGreen = Color(0xFFEAF7EF)
private val GreenInk = Color(0xFF24804B)
private val QuoteBg = Color(0xFFF4F6FA)

@Composable
internal fun ResourceAnalysisSection(
    resourceId: String,
    dependencies: MadDependencies,
    onOpenReviews: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()

    var readiness by remember(resourceId) { mutableStateOf(AIReadiness.DISABLED) }
    var readinessLoaded by remember(resourceId) { mutableStateOf(false) }

    var activeJobId by rememberSaveable(resourceId) { mutableStateOf<String?>(null) }
    var starting by remember(resourceId) { mutableStateOf(false) }
    var analysisResult by remember(resourceId) { mutableStateOf<AnalysisResult?>(null) }
    var errorMessage by remember(resourceId) { mutableStateOf<String?>(null) }
    var fetchedJobId by remember(resourceId) { mutableStateOf<String?>(null) }

    LaunchedEffect(resourceId, dependencies) {
        when (val result = dependencies.analysis.getAIConfig()) {
            is ApiResult.Success -> readiness = result.data.readiness
            is ApiResult.Failure -> readiness = AIReadiness.DISABLED
        }
        readinessLoaded = true
    }

    val jobState: JobState? by remember(dependencies, activeJobId) {
        val jobId = activeJobId
        if (jobId != null) {
            dependencies.analysis.observeAnalysisJob(jobId)
        } else {
            flowOf(null)
        }
    }.collectAsState(initial = null)

    LaunchedEffect(activeJobId, jobState?.state) {
        val jobId = activeJobId ?: return@LaunchedEffect
        val state = jobState?.state ?: return@LaunchedEffect
        if (isAnalysisJobActive(state) || fetchedJobId == jobId) return@LaunchedEffect

        fetchedJobId = jobId
        when (state) {
            JobStatus.SUCCEEDED, JobStatus.PARTIAL -> {
                when (val result = dependencies.analysis.getAnalysisResult(jobId)) {
                    is ApiResult.Success -> {
                        analysisResult = result.data
                        errorMessage = if (result.data.state == AnalysisState.FAILED) {
                            analysisErrorMessage(jobState?.errorCode)
                        } else {
                            null
                        }
                    }
                    is ApiResult.Failure -> {
                        analysisResult = null
                        errorMessage = analysisErrorMessage(result.code)
                    }
                }
            }
            JobStatus.FAILED, JobStatus.CANCELLED -> {
                analysisResult = null
                errorMessage = analysisErrorMessage(jobState?.errorCode)
            }
            else -> Unit
        }
    }

    val ready = isAiReadyForAnalysis(readiness)
    val running = starting || isAnalysisJobActive(jobState?.state)

    fun startAnalysis() {
        if (!ready || running) return
        scope.launch {
            starting = true
            errorMessage = null
            analysisResult = null
            fetchedJobId = null
            when (val result = dependencies.analysis.analyzeResource(resourceId)) {
                is ApiResult.Success -> {
                    activeJobId = result.data
                }
                is ApiResult.Failure -> {
                    errorMessage = analysisErrorMessage(result.code)
                }
            }
            starting = false
        }
    }

    val cardShape = RoundedCornerShape(18.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(Color.White)
            .border(1.dp, SectionBorder, cardShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = if (ready) MoaBlue else SectionSub,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "AI Analysis",
                color = SectionInk,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        val buttonEnabled = readinessLoaded && ready && !running
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (buttonEnabled) MoaBlue else MoaBlue.copy(alpha = 0.35f))
                .clickable(enabled = buttonEnabled, onClick = ::startAnalysis)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (running) "Analyzing…" else "Analyze with AI",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        if (readinessLoaded && !ready) {
            Text(
                text = "Set up AI analysis in Settings",
                color = SectionSub,
                fontSize = 12.sp,
            )
        }

        if (running) {
            val progress = jobState?.progress
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(100.dp)),
                    color = MoaBlue,
                    trackColor = SoftBlue,
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(100.dp)),
                    color = MoaBlue,
                    trackColor = SoftBlue,
                )
            }
        }

        if (errorMessage != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SoftRed)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = errorMessage.orEmpty(),
                    modifier = Modifier.weight(1f),
                    color = MoaRed,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.width(8.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White)
                        .clickable(enabled = buttonEnabled, onClick = ::startAnalysis)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        tint = MoaRed,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Retry",
                        color = MoaRed,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        val currentResult = analysisResult
        if (currentResult != null && errorMessage == null) {
            when (currentResult.state) {
                AnalysisState.SUCCEEDED -> {
                    if (currentResult.candidates.isEmpty()) {
                        Text(
                            text = "No dates or tasks found",
                            color = SectionSub,
                            fontSize = 13.sp,
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            currentResult.candidates.forEach { candidate ->
                                ExtractedCandidateCard(candidate = candidate)
                            }
                        }
                    }
                }
                AnalysisState.MANUAL_REVIEW -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(SoftAmber)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Needs your review",
                            color = AmberInk,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White)
                                .clickable(onClick = onOpenReviews)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = "Open review",
                                color = AmberInk,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                AnalysisState.FAILED -> Unit
            }
        }
    }
}

@Composable
internal fun ExtractedCandidateCard(
    candidate: ExtractedItem,
    modifier: Modifier = Modifier,
) {
    val isEvent = candidate.kind == ExtractedKind.EVENT
    val chipBg = if (isEvent) SoftBlue else SoftGreen
    val chipFg = if (isEvent) MoaBlue else GreenInk
    val datesLabel = formatCandidateDates(candidate)
    val quote = candidate.evidence
        .mapNotNull { it.quote?.trim()?.takeIf { q -> q.isNotEmpty() } }
        .firstOrNull()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFF9FAFD))
            .border(1.dp, SectionBorder, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = extractedKindLabel(candidate.kind),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(chipBg)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                color = chipFg,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = candidate.title?.trim()?.takeIf { it.isNotEmpty() } ?: "Untitled",
                color = SectionInk,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
        }

        if (datesLabel != null) {
            Text(
                text = datesLabel,
                color = SectionSub,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }

        if (quote != null) {
            Text(
                text = "“$quote”",
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(QuoteBg)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                color = SectionSub,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
        }
    }
}
