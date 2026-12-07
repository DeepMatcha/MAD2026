package org.deepmatcha.mad.ui.sync

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.Course
import org.deepmatcha.mad.contract.JobState
import org.deepmatcha.mad.contract.Provider
import org.deepmatcha.mad.contract.SyncState
import org.deepmatcha.mad.contract.SyncStatus
import org.deepmatcha.mad.ui.theme.MoaBlue
import org.deepmatcha.mad.ui.theme.MoaRed
import java.time.Instant

private val SyncBg = Color(0xFFF8F9FB)
private val SyncInk = Color(0xFF171923)
private val SyncSub = Color(0xFF8A8A99)
private val SyncBorder = Color(0xFFE6E6EC)
private val SoftBlue = Color(0xFFEEF3FA)
private val SoftGreen = Color(0xFFEAF7EF)
private val GreenInk = Color(0xFF24804B)
private val SoftAmber = Color(0xFFFFF6E5)
private val AmberInk = Color(0xFF9A5B13)
private val SoftRed = Color(0xFFFDECEC)
private val SoftGray = Color(0xFFF1F2F6)

internal data class SyncBadgePalette(val bg: Color, val fg: Color)

internal fun syncBadgePalette(
    state: SyncState,
    lastSuccessAt: Instant?,
): SyncBadgePalette = when (state) {
    SyncState.IDLE -> if (lastSuccessAt == null) {
        SyncBadgePalette(SoftGray, SyncSub)
    } else {
        SyncBadgePalette(SoftGreen, GreenInk)
    }
    SyncState.SUCCESS -> SyncBadgePalette(SoftGreen, GreenInk)
    SyncState.RUNNING -> SyncBadgePalette(SoftBlue, MoaBlue)
    SyncState.PARTIAL_SUCCESS, SyncState.AUTH_REQUIRED -> SyncBadgePalette(SoftAmber, AmberInk)
    SyncState.FAILED -> SyncBadgePalette(SoftRed, MoaRed)
    SyncState.UNSUPPORTED -> SyncBadgePalette(SoftGray, SyncSub)
}

@Composable
fun SyncStatusScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val dependencies = remember(context.applicationContext) {
        (context.applicationContext as MadApplication).dependencies
    }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val syncStatus by remember(dependencies) {
        dependencies.sync.observeSyncStatus(Provider.SCHOOL)
    }.collectAsState(initial = SyncStatus(SyncState.IDLE, null, null, null))

    val courses by remember(dependencies) {
        dependencies.school.observeCourses()
    }.collectAsState(initial = emptyList())

    var activeJobId by rememberSaveable { mutableStateOf<String?>(null) }
    var actionBusy by remember { mutableStateOf(false) }

    val jobState: JobState? by remember(dependencies, activeJobId) {
        val jobId = activeJobId
        if (jobId != null) {
            dependencies.sync.observeSyncJob(jobId)
        } else {
            flowOf(null)
        }
    }.collectAsState(initial = null)

    val isUnsupported = syncStatus.state == SyncState.UNSUPPORTED
    val isJobActive = isSyncJobActive(jobState?.state) || syncStatus.state == SyncState.RUNNING
    val showCancel = activeJobId != null && canCancelSyncJob(jobState?.state)
    val showRetryRemaining = !isUnsupported && activeJobId != null && canRetrySyncJob(jobState?.state)

    fun startSync(courseIds: List<String>? = null) {
        if (isUnsupported || actionBusy) return
        scope.launch {
            actionBusy = true
            val result = dependencies.sync.startSync(
                provider = Provider.SCHOOL,
                courseIds = courseIds
            )
            actionBusy = false
            when (result) {
                is ApiResult.Success -> activeJobId = result.data
                is ApiResult.Failure -> {
                    snackbarHostState.showSnackbar(
                        syncErrorMessage(result.code) ?: "Couldn't start sync."
                    )
                }
            }
        }
    }

    fun cancelCurrentJob() {
        val jobId = activeJobId ?: return
        if (actionBusy) return
        scope.launch {
            actionBusy = true
            val result = dependencies.sync.cancelSync(jobId)
            actionBusy = false
            if (result is ApiResult.Failure) {
                snackbarHostState.showSnackbar("Couldn't cancel sync.")
            }
        }
    }

    fun retryRemainingJob() {
        val jobId = activeJobId ?: return
        if (isUnsupported || actionBusy) return
        scope.launch {
            actionBusy = true
            val result = dependencies.sync.retrySync(jobId)
            actionBusy = false
            when (result) {
                is ApiResult.Success -> activeJobId = result.data
                is ApiResult.Failure -> {
                    snackbarHostState.showSnackbar(
                        syncErrorMessage(result.code) ?: "Couldn't retry sync."
                    )
                }
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = SyncBg,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "Back",
                        tint = SyncInk,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Text(
                    text = "School Sync",
                    color = SyncInk,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item(key = "sync-overview") {
                    SyncOverviewCard(
                        status = syncStatus,
                        jobState = jobState,
                        isUnsupported = isUnsupported,
                        isJobActive = isJobActive,
                        actionBusy = actionBusy,
                        showCancel = showCancel,
                        showRetryRemaining = showRetryRemaining,
                        onSyncNow = { startSync(null) },
                        onCancel = ::cancelCurrentJob,
                        onRetryRemaining = ::retryRemainingJob
                    )
                }

                item(key = "courses-header") {
                    Text(
                        text = "Courses",
                        color = SyncSub,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 6.dp, top = 4.dp)
                    )
                }

                if (courses.isEmpty()) {
                    item(key = "courses-empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.White)
                                .border(1.dp, SyncBorder, RoundedCornerShape(18.dp))
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No courses available yet.",
                                color = SyncSub,
                                fontSize = 14.sp
                            )
                        }
                    }
                } else {
                    items(courses, key = { it.id }) { course ->
                        val courseSync by remember(dependencies, course.id) {
                            dependencies.sync.observeCourseSyncStatus(course.id)
                        }.collectAsState(initial = course.sync)

                        CourseSyncRow(
                            course = course,
                            courseSync = courseSync,
                            syncSupported = !isUnsupported,
                            retryEnabled = !isUnsupported && !isJobActive && !actionBusy,
                            onToggleSync = { enabled ->
                                scope.launch {
                                    val result = dependencies.school.setCourseSyncEnabled(
                                        courseId = course.id,
                                        enabled = enabled
                                    )
                                    if (result is ApiResult.Failure) {
                                        snackbarHostState.showSnackbar(
                                            "Couldn't update sync setting for ${course.name}."
                                        )
                                    }
                                }
                            },
                            onRetryCourse = { startSync(listOf(course.id)) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncOverviewCard(
    status: SyncStatus,
    jobState: JobState?,
    isUnsupported: Boolean,
    isJobActive: Boolean,
    actionBusy: Boolean,
    showCancel: Boolean,
    showRetryRemaining: Boolean,
    onSyncNow: () -> Unit,
    onCancel: () -> Unit,
    onRetryRemaining: () -> Unit
) {
    val palette = syncBadgePalette(status.state, status.lastSuccessAt)
    val errorText = if (isUnsupported) {
        "Sync isn't available in demo mode"
    } else {
        syncErrorMessage(status.errorCode) ?: syncErrorMessage(jobState?.errorCode)
    }
    val progressLabel = jobState?.let(::formatSyncJobProgress)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Color.White)
            .border(1.dp, SyncBorder, RoundedCornerShape(20.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "eClass Sync",
                    color = SyncInk,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = formatLastSynced(status.lastSuccessAt),
                    color = SyncSub,
                    fontSize = 13.sp
                )
            }
            Text(
                text = syncStateLabel(status.state, status.lastSuccessAt),
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.bg)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                color = palette.fg,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (jobState != null && isSyncJobActive(jobState.state)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val fraction = jobState.progress
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(100.dp)),
                        color = MoaBlue,
                        trackColor = SoftBlue
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(100.dp)),
                        color = MoaBlue,
                        trackColor = SoftBlue
                    )
                }
                if (progressLabel != null) {
                    Text(
                        text = progressLabel,
                        color = SyncSub,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        if (errorText != null) {
            Text(
                text = errorText,
                color = if (isUnsupported) SyncSub else MoaRed,
                fontSize = 13.sp,
                lineHeight = 18.sp
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (showCancel) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(SoftRed)
                        .clickable(enabled = !actionBusy, onClick = onCancel),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Cancel",
                        color = MoaRed,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else {
                val syncEnabled = !isUnsupported && !isJobActive && !actionBusy
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (syncEnabled) MoaBlue else MoaBlue.copy(alpha = 0.35f))
                        .clickable(enabled = syncEnabled, onClick = onSyncNow),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isJobActive) "Syncing…" else "Sync now",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (showRetryRemaining) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(SoftBlue)
                        .clickable(enabled = !actionBusy, onClick = onRetryRemaining),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Retry remaining",
                        color = MoaBlue,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun CourseSyncRow(
    course: Course,
    courseSync: SyncStatus,
    syncSupported: Boolean,
    retryEnabled: Boolean,
    onToggleSync: (Boolean) -> Unit,
    onRetryCourse: () -> Unit
) {
    val isFailed = courseSync.state == SyncState.FAILED ||
        courseSync.state == SyncState.PARTIAL_SUCCESS ||
        courseSync.state == SyncState.AUTH_REQUIRED

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White)
            .border(1.dp, SyncBorder, RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .alpha(if (course.syncEnabled) 1f else 0.45f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = course.name,
                    color = SyncInk,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (course.syncEnabled) {
                        formatLastSynced(courseSync.lastSuccessAt)
                    } else {
                        "Sync paused"
                    },
                    color = SyncSub,
                    fontSize = 12.sp
                )
            }

            Switch(
                checked = course.syncEnabled,
                onCheckedChange = onToggleSync,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = MoaBlue
                )
            )
        }

        if (course.syncEnabled && isFailed) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SoftRed)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = syncErrorMessage(courseSync.errorCode)
                        ?: syncStateLabel(courseSync.state, courseSync.lastSuccessAt),
                    modifier = Modifier.weight(1f),
                    color = MoaRed,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (syncSupported) {
                    Spacer(Modifier.size(8.dp))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White)
                            .clickable(enabled = retryEnabled, onClick = onRetryCourse)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            tint = MoaRed,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Retry",
                            color = MoaRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
