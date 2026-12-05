package org.deepmatcha.mad

import android.content.Context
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
    server: PersonalAiSettings? = null,
    private val aiEnabled: Boolean = true,
) {
    private val server = if (aiEnabled) server else null
    private val model = if (aiEnabled) {
        GemmaModelStore.get(context).state.value.selected?.takeIf { it == GemmaModel.E4B }
    } else null
    private val workspace by lazy { PersonalAiWorkspace(context.applicationContext) }
    private val summarizer by lazy { OnDeviceSummarizer(context.applicationContext) }
    val profile = noticeEngineProfile(this.server, model?.name, aiEnabled)

    suspend fun generate(resource: Resource): NoticeSummaryLine? {
        val remote: (suspend (String) -> ApiResult<String>)? =
            if (server == null) null else { text -> workspace.summarizeNotice(server, text) }
        val local: (suspend (String) -> ApiResult<String>)? =
            if (model == null) null else { text -> summarizer.summarizeNotice(model, text) }
        return noticeSummary(resource.title, resource.contentText.orEmpty(), remote, local, aiEnabled)
    }
}

internal fun noticeEngineProfile(
    server: PersonalAiSettings?,
    localModel: String?,
    aiEnabled: Boolean = true,
): String {
    if (!aiEnabled) return "notice-one-line-v2:off"
    val fields = if (server != null) listOf("remote", server.baseUrl, server.modelId) else listOf("local", localModel)
    return fields.joinToString(prefix = "notice-one-line-v2:") { field -> if (field == null) "-" else "${field.length}:$field" }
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
private val sentences = Regex("(?:(?<=[!?。！？])|(?<=[^0-9]\\.))\\s+|[\\r\\n]+")
private val prefix = Regex("^(?:(?:[-*•]|#{1,6})\\s+|(?:한\\s*줄\\s*)?요약\\s*[:：]\\s*)+")
private val greeting = Regex("^(?:안녕하세요|안녕하십니까|감사합니다|수고하세요)[.!?~\\s]*$")

internal suspend fun noticeSummary(
    title: String,
    body: String,
    remote: (suspend (String) -> ApiResult<String>)?,
    local: (suspend (String) -> ApiResult<String>)?,
    aiEnabled: Boolean = true,
): NoticeSummaryLine? {
    val source = body.trim()
    val heading = title.trim().limited(200)
    if (source.isEmpty()) {
        return firstNoticeLine(heading)?.let { NoticeSummaryLine(it, NoticeSummaryOrigin.EXCERPT) }
    }
    if (!aiEnabled) {
        val excerpt = firstNoticeLine(source) ?: firstNoticeLine(heading) ?: return null
        return NoticeSummaryLine(excerpt, NoticeSummaryOrigin.EXCERPT)
    }
    val input = noticeInput(heading, source)
    if (remote != null) {
        val result = remote(input)
        if (result is ApiResult.Success) {
            firstNoticeLine(result.data)?.let { return NoticeSummaryLine(it, NoticeSummaryOrigin.PERSONAL_SERVER) }
        }
    }
    var cacheable = remote == null
    if (local != null) {
        when (val result = local(input)) {
            is ApiResult.Success -> {
                firstNoticeLine(result.data)?.let { return NoticeSummaryLine(it, NoticeSummaryOrigin.ON_DEVICE, cacheable) }
                cacheable = false
            }
            is ApiResult.Failure -> cacheable = cacheable && result.code == ApiErrorCode.UNSUPPORTED
        }
    }
    val excerpt = firstNoticeLine(source) ?: firstNoticeLine(heading) ?: return null
    return NoticeSummaryLine(excerpt, NoticeSummaryOrigin.EXCERPT, cacheable)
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
