package org.deepmatcha.mad.ui.analysis

import org.deepmatcha.mad.contract.AIMode
import org.deepmatcha.mad.contract.AIReadiness
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ExtractedItem
import org.deepmatcha.mad.contract.ExtractedKind
import org.deepmatcha.mad.contract.JobStatus
import org.deepmatcha.mad.contract.KstMoment
import org.deepmatcha.mad.contract.ReviewReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class AnalysisHelpersTest {

    @Test
    fun aiReadinessLabelMapsEveryStateAndReadyCheck() {
        assertEquals("Off", aiReadinessLabel(AIReadiness.DISABLED))
        assertEquals("Unavailable on this device", aiReadinessLabel(AIReadiness.UNAVAILABLE))
        assertEquals("Needs setup", aiReadinessLabel(AIReadiness.NEEDS_SETUP))
        assertEquals("Configured", aiReadinessLabel(AIReadiness.CONFIGURED))
        assertEquals("Connected", aiReadinessLabel(AIReadiness.CONNECTED))

        assertFalse(isAiReadyForAnalysis(AIReadiness.DISABLED))
        assertFalse(isAiReadyForAnalysis(AIReadiness.UNAVAILABLE))
        assertFalse(isAiReadyForAnalysis(AIReadiness.NEEDS_SETUP))
        assertTrue(isAiReadyForAnalysis(AIReadiness.CONFIGURED))
        assertTrue(isAiReadyForAnalysis(AIReadiness.CONNECTED))
    }

    @Test
    fun reviewReasonLabelMapsEveryReason() {
        assertEquals("AI analysis was unavailable", reviewReasonLabel(ReviewReason.UNAVAILABLE))
        assertEquals("Missing details need confirmation", reviewReasonLabel(ReviewReason.INCOMPLETE))
        assertEquals("Conflicts with an existing schedule", reviewReasonLabel(ReviewReason.CONFLICT))
        assertEquals("AI couldn't finish analyzing", reviewReasonLabel(ReviewReason.ANALYSIS_FAILED))
        assertEquals("Needs your confirmation before saving", reviewReasonLabel(ReviewReason.NEEDS_CONFIRMATION))
    }

    @Test
    fun candidateSummaryFormatsKindTitleAndDates() {
        val withBoth = ExtractedItem(
            kind = ExtractedKind.TODO,
            title = "Lab 5 report",
            description = null,
            submissionFormat = null,
            submissionMethod = null,
            gradingCriteria = null,
            availableAt = KstMoment(LocalDate.of(2026, 12, 3), LocalTime.of(9, 0)),
            dueAt = KstMoment(LocalDate.of(2026, 12, 11), LocalTime.of(23, 59)),
            evidence = emptyList(),
        )
        assertEquals(
            "Due Dec 11 · 23:59 · Available Dec 3 · 09:00",
            formatCandidateDates(withBoth),
        )
        assertEquals(
            "To-do · Lab 5 report (Due Dec 11 · 23:59 · Available Dec 3 · 09:00)",
            formatCandidateSummary(withBoth),
        )

        val dateOnlyEvent = ExtractedItem(
            kind = ExtractedKind.EVENT,
            title = "Final exam",
            description = null,
            submissionFormat = null,
            submissionMethod = null,
            gradingCriteria = null,
            availableAt = null,
            dueAt = KstMoment(LocalDate.of(2026, 12, 18), null),
            evidence = emptyList(),
        )
        assertEquals("Event · Final exam (Due Dec 18)", formatCandidateSummary(dateOnlyEvent))

        val noDates = dateOnlyEvent.copy(title = null, dueAt = null)
        assertNull(formatCandidateDates(noDates))
        assertEquals("Event · Untitled", formatCandidateSummary(noDates))
    }

    @Test
    fun analysisErrorMessageMapsKnownCodesAndFallback() {
        assertEquals(
            "AI analysis isn't available in this mode.",
            analysisErrorMessage(ApiErrorCode.UNSUPPORTED),
        )
        assertEquals(
            analysisErrorMessage(ApiErrorCode.UNAUTHENTICATED),
            analysisErrorMessage(ApiErrorCode.AUTH_EXPIRED),
        )
        assertEquals(
            "Couldn't reach the AI server. Check your connection.",
            analysisErrorMessage(ApiErrorCode.NETWORK),
        )
        assertEquals(
            "AI analysis failed. Please try again.",
            analysisErrorMessage(ApiErrorCode.INTERNAL),
        )
        assertEquals(
            "AI analysis failed. Please try again.",
            analysisErrorMessage(null),
        )
    }

    @Test
    fun jobActiveAndBannerHelpersWork() {
        assertTrue(isAnalysisJobActive(JobStatus.QUEUED))
        assertTrue(isAnalysisJobActive(JobStatus.RUNNING))
        assertFalse(isAnalysisJobActive(JobStatus.SUCCEEDED))
        assertFalse(isAnalysisJobActive(JobStatus.FAILED))
        assertFalse(isAnalysisJobActive(null))

        assertEquals("1 AI result to review", aiReviewBannerText(1))
        assertEquals("3 AI results to review", aiReviewBannerText(3))
        assertEquals("Personal server", aiModeLabel(AIMode.PERSONAL_SERVER))
        assertEquals("Off", aiModeLabel(AIMode.DISABLED))
    }
}
