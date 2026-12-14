package org.deepmatcha.mad

import android.content.Context
import org.deepmatcha.mad.backend.ai.CitedSummary
import org.deepmatcha.mad.backend.ai.PersonalAiSettings
import org.deepmatcha.mad.backend.ai.PersonalAiWorkspace
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.Resource
import org.deepmatcha.mad.ondevice.litert.GemmaModel
import org.deepmatcha.mad.ondevice.litert.GemmaModelStore
import org.deepmatcha.mad.ondevice.litert.OnDeviceSummarizer

internal class NoticeOneLineEngine(
    context: Context,
    private val provider: SummaryProvider?,
    private val server: PersonalAiSettings?,
) {
    private val model = if (provider == SummaryProvider.DEVICE) {
        GemmaModelStore.get(context).state.value.selected?.takeIf { it == GemmaModel.E4B }
    } else null
    private val workspace by lazy { PersonalAiWorkspace(context.applicationContext) }
    private val summarizer by lazy { OnDeviceSummarizer(context.applicationContext) }
    val profile = noticeEngineProfile(provider, server, model?.name)
    val readyProvider = when {
        server != null && provider == SummaryProvider.SERVER -> SummaryProvider.SERVER
        model != null -> SummaryProvider.DEVICE
        else -> null
    }

    suspend fun generate(resource: Resource, stillCurrent: () -> Boolean): NoticeSummaryLine? = noticeSummary(
        resource.title, resource.contentText.orEmpty(), provider,
        remote = server?.let { approved -> { text -> workspace.summarizeNoticeWithEvidence(approved, text, stillCurrent) } },
        local = model?.let { selected -> { text -> summarizer.summarizeNoticeWithEvidence(selected, text) } },
    )
}

internal fun noticeEngineProfile(provider: SummaryProvider?, server: PersonalAiSettings?, localModel: String?): String {
    val fields = when (provider) {
        SummaryProvider.SERVER -> listOf("server", server?.baseUrl, server?.modelId)
        SummaryProvider.DEVICE -> listOf("device", localModel)
        null -> listOf("off")
    }
    return fields.joinToString(prefix = "notice-one-line-v4:") { field -> if (field == null) "-" else "${field.length}:$field" }
}

private const val OMITTED_BODY = "\n[…]\n"

private fun noticeInput(heading: String, body: String): String {
    val prefix = if (heading.isEmpty()) "" else "$heading\n\n"
    val available = 8_000 - prefix.codePointCount(0, prefix.length)
    if (body.codePointCount(0, body.length) <= available) return prefix + body
    val remaining = available - OMITTED_BODY.length
    val head = body.offsetByCodePoints(0, remaining / 2)
    val tail = body.offsetByCodePoints(body.length, -(remaining - remaining / 2))
    return prefix + body.substring(0, head).trimEnd() + OMITTED_BODY + body.substring(tail).trimStart()
}

private val spacing = Regex("\\s+")
private val evidenceSpacing = Regex("""[\s\p{Z}]+""")
private val sentences = Regex("(?:(?<=[!?。！？])|(?<=[^0-9]\\.))\\s+|[\\r\\n]+")
private val prefix = Regex("^(?:(?:[-*•]|#{1,6})\\s+|(?:한\\s*줄\\s*)?요약\\s*[:：]\\s*)+")
private val greeting = Regex("^(?:안녕하세요|안녕하십니까|감사합니다|수고하세요)[.!?~\\s]*$")

internal suspend fun noticeSummary(
    title: String,
    body: String,
    provider: SummaryProvider?,
    remote: (suspend (String) -> ApiResult<CitedSummary>)? = null,
    local: (suspend (String) -> ApiResult<CitedSummary>)? = null,
): NoticeSummaryLine? {
    val source = body.trim()
    val heading = title.trim().limited(200)
    val generate = when (provider) {
        SummaryProvider.DEVICE -> local
        SummaryProvider.SERVER -> remote
        null -> null
    }
    val result = if (source.isNotEmpty()) generate?.invoke(noticeInput(heading, source)) else null
    if (result is ApiResult.Success) {
        val origin = if (provider == SummaryProvider.SERVER) NoticeSummaryOrigin.PERSONAL_SERVER else NoticeSummaryOrigin.ON_DEVICE
        // A generated sentence may contain abbreviations like "Dec. 15" and "p.m.".
        // Split only on line breaks here, so the date is never lost to sentence detection.
        val text = result.data.text.lineSequence().map { it.trim().replace(prefix, "").replace(spacing, " ") }
            .firstOrNull { it.isNotBlank() && !greeting.matches(it) }
        if (text != null) {
            return NoticeSummaryLine(text, origin, evidence = evidenceRange(body, result.data.quote))
        }
    }
    val excerpt = firstNoticeLine(source) ?: firstNoticeLine(heading) ?: return null
    val cacheable = result == null || result is ApiResult.Failure && result.code == ApiErrorCode.UNSUPPORTED
    return NoticeSummaryLine(excerpt, NoticeSummaryOrigin.EXCERPT, cacheable)
}

// SummaryFormat folds all whitespace when checking the quote. Map those offsets
// back to the displayed text without removing paragraph breaks from the dialog.
private fun evidenceRange(body: String, quote: String): IntRange? {
    if (quote.isBlank()) return null
    val exact = body.indexOf(quote)
    if (exact >= 0) return exact until exact + quote.length
    var start = evidenceSpacing.replace(body, " ").indexOf(quote)
    if (start < 0) return null
    var end = start + quote.length
    for (gap in evidenceSpacing.findAll(body)) {
        if (gap.range.first >= end) break
        val extra = gap.value.length - 1
        if (gap.range.first < start) start += extra
        end += extra
    }
    return start until end
}

private fun firstNoticeLine(text: String): String? {
    val lines = sentences.splitToSequence(text).map { line ->
        line.trim().replace(prefix, "").replace(spacing, " ").trim()
    }
    val first = lines.firstOrNull { it.isNotEmpty() && !greeting.matches(it) }
        ?: lines.firstOrNull { it.isNotEmpty() } ?: return null
    return first.limited(120, "…")
}

private fun String.limited(maxPoints: Int, suffix: String = ""): String {
    if (length <= maxPoints || codePointCount(0, length) <= maxPoints) return this
    return substring(0, offsetByCodePoints(0, maxPoints - suffix.length)).trimEnd() + suffix
}
