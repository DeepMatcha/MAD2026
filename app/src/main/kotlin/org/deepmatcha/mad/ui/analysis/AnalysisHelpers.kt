package org.deepmatcha.mad.ui.analysis

import org.deepmatcha.mad.contract.AIMode
import org.deepmatcha.mad.contract.AIReadiness
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ExtractedItem
import org.deepmatcha.mad.contract.ExtractedKind
import org.deepmatcha.mad.contract.JobStatus
import org.deepmatcha.mad.contract.KstMoment
import org.deepmatcha.mad.contract.ReviewReason
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val AnalysisKstZone: ZoneId = ZoneId.of("Asia/Seoul")

private val CandidateDateFormat: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)

private val CandidateTimeFormat: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

internal fun aiModeLabel(mode: AIMode): String = when (mode) {
    AIMode.ON_DEVICE -> "On-device"
    AIMode.PERSONAL_SERVER -> "Personal server"
    AIMode.CHATGPT_SUBSCRIPTION -> "ChatGPT subscription"
    AIMode.DISABLED -> "Off"
}

internal fun aiReadinessLabel(readiness: AIReadiness): String = when (readiness) {
    AIReadiness.DISABLED -> "Off"
    AIReadiness.UNAVAILABLE -> "Unavailable on this device"
    AIReadiness.NEEDS_SETUP -> "Needs setup"
    AIReadiness.CONFIGURED -> "Configured"
    AIReadiness.CONNECTED -> "Connected"
}

internal fun isAiReadyForAnalysis(readiness: AIReadiness): Boolean =
    readiness == AIReadiness.CONFIGURED || readiness == AIReadiness.CONNECTED

internal fun isAnalysisJobActive(status: JobStatus?): Boolean =
    status == JobStatus.QUEUED || status == JobStatus.RUNNING

internal fun reviewReasonLabel(reason: ReviewReason): String = when (reason) {
    ReviewReason.UNAVAILABLE -> "AI analysis was unavailable"
    ReviewReason.INCOMPLETE -> "Missing details need confirmation"
    ReviewReason.CONFLICT -> "Conflicts with an existing schedule"
    ReviewReason.ANALYSIS_FAILED -> "AI couldn't finish analyzing"
    ReviewReason.NEEDS_CONFIRMATION -> "Needs your confirmation before saving"
}

internal fun extractedKindLabel(kind: ExtractedKind): String = when (kind) {
    ExtractedKind.EVENT -> "Event"
    ExtractedKind.TODO -> "To-do"
}

internal fun formatExtractedMoment(moment: KstMoment?): String? {
    if (moment == null) return null
    val datePart = moment.date.format(CandidateDateFormat)
    val timePart = moment.time?.format(CandidateTimeFormat)
    return if (timePart != null) "$datePart · $timePart" else datePart
}

internal fun formatCandidateDates(item: ExtractedItem): String? {
    val due = formatExtractedMoment(item.dueAt)?.let { "Due $it" }
    val available = formatExtractedMoment(item.availableAt)?.let { "Available $it" }
    return listOfNotNull(due, available).takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

internal fun formatCandidateSummary(item: ExtractedItem): String {
    val kind = extractedKindLabel(item.kind)
    val title = item.title?.trim()?.takeIf { it.isNotEmpty() } ?: "Untitled"
    val dates = formatCandidateDates(item)
    return if (dates != null) "$kind · $title ($dates)" else "$kind · $title"
}

internal fun analysisErrorMessage(errorCode: ApiErrorCode?): String = when (errorCode) {
    ApiErrorCode.UNSUPPORTED -> "AI analysis isn't available in this mode."
    ApiErrorCode.UNAUTHENTICATED,
    ApiErrorCode.AUTH_EXPIRED,
    ApiErrorCode.FORBIDDEN -> "Check your API key or server credentials in Settings."
    ApiErrorCode.NETWORK -> "Couldn't reach the AI server. Check your connection."
    ApiErrorCode.SOURCE_UNAVAILABLE -> "The AI server is temporarily unavailable. Try again later."
    ApiErrorCode.RATE_LIMIT -> "Too many requests. Wait a moment and try again."
    ApiErrorCode.PARSE_FAILED -> "Couldn't read the AI response. Try again."
    ApiErrorCode.INVALID_ARGUMENT -> "Check your AI server URL and settings."
    ApiErrorCode.CANCELLED -> "Analysis was cancelled."
    else -> "AI analysis failed. Please try again."
}

internal fun aiReviewBannerText(count: Int): String =
    if (count == 1) "1 AI result to review" else "$count AI results to review"
