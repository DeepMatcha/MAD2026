package org.deepmatcha.mad.ui.sync

import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.Course
import org.deepmatcha.mad.contract.JobState
import org.deepmatcha.mad.contract.JobStatus
import org.deepmatcha.mad.contract.SyncState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val SyncKstZone: ZoneId = ZoneId.of("Asia/Seoul")

private val LastSyncedFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.ENGLISH)

internal fun syncStateLabel(
    state: SyncState,
    lastSuccessAt: Instant?,
): String = when (state) {
    SyncState.IDLE -> if (lastSuccessAt == null) "Not synced yet" else "Up to date"
    SyncState.SUCCESS -> "Up to date"
    SyncState.RUNNING -> "Syncing"
    SyncState.PARTIAL_SUCCESS -> "Partly failed"
    SyncState.FAILED -> "Failed"
    SyncState.AUTH_REQUIRED -> "Sign-in required"
    SyncState.UNSUPPORTED -> "Not available"
}

internal fun formatLastSynced(
    lastSuccessAt: Instant?,
    zone: ZoneId = SyncKstZone,
): String {
    if (lastSuccessAt == null) return "Never synced"
    val formatted = lastSuccessAt.atZone(zone).format(LastSyncedFormatter)
    return "Last synced $formatted"
}

internal fun syncErrorMessage(errorCode: ApiErrorCode?): String? = when (errorCode) {
    null -> null
    ApiErrorCode.NETWORK -> "Check your internet connection and try again."
    ApiErrorCode.SOURCE_UNAVAILABLE -> "eClass is temporarily unavailable. Try again later."
    ApiErrorCode.RATE_LIMIT -> "Too many requests. Wait a moment and try again."
    ApiErrorCode.UNAUTHENTICATED,
    ApiErrorCode.AUTH_EXPIRED -> "Your eClass session expired. Please sign in again."
    ApiErrorCode.UNSUPPORTED -> "Sync isn't available in demo mode."
    ApiErrorCode.CANCELLED -> "Sync was cancelled."
    else -> "Sync couldn't finish. Please try again."
}

internal fun isSyncJobActive(status: JobStatus?): Boolean =
    status == JobStatus.QUEUED || status == JobStatus.RUNNING

internal fun canCancelSyncJob(status: JobStatus?): Boolean =
    isSyncJobActive(status)

internal fun canRetrySyncJob(status: JobStatus?): Boolean =
    status == JobStatus.FAILED ||
        status == JobStatus.PARTIAL ||
        status == JobStatus.CANCELLED

internal fun formatSyncJobProgress(job: JobState): String? {
    val processed = job.processed ?: return null
    val total = job.total ?: return null
    if (total <= 0) return null
    return "$processed of $total courses"
}

/**
 * Returns only courses whose syncEnabled state differs from [selectedIds].
 */
internal fun changedCourseSyncIds(
    courses: List<Course>,
    selectedIds: Set<String>,
): List<Pair<String, Boolean>> = courses.mapNotNull { course ->
    val desired = course.id in selectedIds
    if (desired != course.syncEnabled) course.id to desired else null
}
