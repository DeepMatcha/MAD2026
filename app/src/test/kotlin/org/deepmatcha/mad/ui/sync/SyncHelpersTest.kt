package org.deepmatcha.mad.ui.sync

import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.Course
import org.deepmatcha.mad.contract.JobKind
import org.deepmatcha.mad.contract.JobState
import org.deepmatcha.mad.contract.JobStatus
import org.deepmatcha.mad.contract.Provider
import org.deepmatcha.mad.contract.SourceRef
import org.deepmatcha.mad.contract.SyncState
import org.deepmatcha.mad.contract.SyncStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class SyncHelpersTest {

    @Test
    fun syncStateLabelMapsEveryState() {
        val syncedAt = Instant.parse("2026-12-05T05:32:00Z")
        assertEquals("Not synced yet", syncStateLabel(SyncState.IDLE, null))
        assertEquals("Up to date", syncStateLabel(SyncState.IDLE, syncedAt))
        assertEquals("Up to date", syncStateLabel(SyncState.SUCCESS, syncedAt))
        assertEquals("Up to date", syncStateLabel(SyncState.SUCCESS, null))
        assertEquals("Syncing", syncStateLabel(SyncState.RUNNING, null))
        assertEquals("Partly failed", syncStateLabel(SyncState.PARTIAL_SUCCESS, syncedAt))
        assertEquals("Failed", syncStateLabel(SyncState.FAILED, null))
        assertEquals("Sign-in required", syncStateLabel(SyncState.AUTH_REQUIRED, null))
        assertEquals("Not available", syncStateLabel(SyncState.UNSUPPORTED, null))
    }

    @Test
    fun formatLastSyncedFormatsKstTimestampAndHandlesNull() {
        assertEquals("Never synced", formatLastSynced(null))
        // 2026-12-05T05:32:00Z == 2026-12-05 14:32 KST (+09:00)
        val instant = Instant.parse("2026-12-05T05:32:00Z")
        assertEquals("Last synced Dec 5, 14:32", formatLastSynced(instant))
    }

    @Test
    fun syncErrorMessageMapsKnownCodesAndFallback() {
        assertNull(syncErrorMessage(null))
        assertNotNull(syncErrorMessage(ApiErrorCode.NETWORK))
        assertNotNull(syncErrorMessage(ApiErrorCode.SOURCE_UNAVAILABLE))
        assertNotNull(syncErrorMessage(ApiErrorCode.RATE_LIMIT))
        assertEquals(
            syncErrorMessage(ApiErrorCode.UNAUTHENTICATED),
            syncErrorMessage(ApiErrorCode.AUTH_EXPIRED)
        )
        assertEquals(
            "Sync isn't available in demo mode.",
            syncErrorMessage(ApiErrorCode.UNSUPPORTED)
        )
        assertNotNull(syncErrorMessage(ApiErrorCode.INTERNAL))
    }

    @Test
    fun jobStatusControlsCancelAndRetryButtons() {
        assertTrue(canCancelSyncJob(JobStatus.QUEUED))
        assertTrue(canCancelSyncJob(JobStatus.RUNNING))
        assertFalse(canCancelSyncJob(JobStatus.SUCCEEDED))
        assertFalse(canCancelSyncJob(JobStatus.PARTIAL))
        assertFalse(canCancelSyncJob(JobStatus.FAILED))
        assertFalse(canCancelSyncJob(JobStatus.CANCELLED))
        assertFalse(canCancelSyncJob(null))

        assertFalse(canRetrySyncJob(JobStatus.QUEUED))
        assertFalse(canRetrySyncJob(JobStatus.RUNNING))
        assertFalse(canRetrySyncJob(JobStatus.SUCCEEDED))
        assertTrue(canRetrySyncJob(JobStatus.PARTIAL))
        assertTrue(canRetrySyncJob(JobStatus.FAILED))
        assertTrue(canRetrySyncJob(JobStatus.CANCELLED))
        assertFalse(canRetrySyncJob(null))
    }

    @Test
    fun formatSyncJobProgressShowsProcessedOfTotalOnlyWhenValid() {
        val withCounts = JobState("j1", JobKind.SYNC, JobStatus.RUNNING, 0.6f, 3, 5, null)
        assertEquals("3 of 5 courses", formatSyncJobProgress(withCounts))

        val noCounts = JobState("j2", JobKind.SYNC, JobStatus.RUNNING, null, null, null, null)
        assertNull(formatSyncJobProgress(noCounts))

        val zeroTotal = JobState("j3", JobKind.SYNC, JobStatus.RUNNING, null, 0, 0, null)
        assertNull(formatSyncJobProgress(zeroTotal))
    }

    @Test
    fun changedCourseSyncIdsReturnsOnlyToggledCourses() {
        val src = SourceRef(Provider.SCHOOL, "1", null, null)
        val idle = SyncStatus(SyncState.IDLE, null, null, null)
        val courses = listOf(
            Course("c1", "Algorithms", src, syncEnabled = true, sync = idle),
            Course("c2", "OS", src, syncEnabled = true, sync = idle),
            Course("c3", "Networks", src, syncEnabled = false, sync = idle),
        )

        val changed = changedCourseSyncIds(courses, selectedIds = setOf("c1", "c3"))
        assertEquals(listOf("c2" to false, "c3" to true), changed)
    }
}
