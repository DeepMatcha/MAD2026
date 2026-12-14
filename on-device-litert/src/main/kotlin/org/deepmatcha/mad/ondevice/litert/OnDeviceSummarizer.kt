package org.deepmatcha.mad.ondevice.litert

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.deepmatcha.mad.backend.ai.CitedSummary
import org.deepmatcha.mad.backend.ai.summaryText
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult

/** Summarizes the supplied material locally with the selected, verified Gemma model. */
class OnDeviceSummarizer(context: Context) {
    private val app = context.applicationContext

    suspend fun summarize(text: String): ApiResult<String> = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext ApiResult.Failure(ApiErrorCode.INVALID_ARGUMENT, false)
        val engine = selectedEngine()
            ?: return@withContext ApiResult.Failure(ApiErrorCode.NOT_FOUND, false, "on_device_model_file")
        engine.summarize(text)
    }
    suspend fun summarizeNotice(model: GemmaModel, source: String): ApiResult<String> =
        summarizeNoticeWithEvidence(model, source).summaryText()

    suspend fun summarizeNoticeWithEvidence(model: GemmaModel, source: String): ApiResult<CitedSummary> = withContext(Dispatchers.IO) {
        val file = GemmaModelStore.get(app).selectedFile(model)
            ?: return@withContext ApiResult.Failure(ApiErrorCode.NOT_FOUND, false, "on_device_model_file")
        LiteRtTextEngine(file.nameWithoutExtension, file, app.cacheDir).summarizeNotice(source)
    }

    suspend fun extractSchedules(title: String, sections: List<Pair<String, String>>): ApiResult<List<ScheduleEvidence>> =
        withContext(Dispatchers.IO) {
            if (sections.none { it.second.isNotBlank() }) {
                return@withContext ApiResult.Failure(ApiErrorCode.INVALID_ARGUMENT, false, "schedule_empty_document")
            }
            val engine = selectedEngine()
                ?: return@withContext ApiResult.Failure(ApiErrorCode.NOT_FOUND, false, "on_device_model_file")
            engine.extractSchedules(title, sections)
        }

    private fun selectedEngine() = GemmaModelStore.get(app).selectedFile()?.let { file ->
        LiteRtTextEngine(file.nameWithoutExtension, file, app.cacheDir)
    }
}

private const val SUMMARY_PASSAGE_BYTES = 1_500
private const val NOTICE_PASSAGE_BYTES = 1_360
private const val NOTICE_GAP = "\n[…]\n"

/** One inference should see both the subject at the beginning and logistics often placed at the end. */
internal fun noticePassage(text: String): String {
    if (text.length <= NOTICE_PASSAGE_BYTES && text.toByteArray(Charsets.UTF_8).size <= NOTICE_PASSAGE_BYTES) return text
    val remaining = NOTICE_PASSAGE_BYTES - NOTICE_GAP.toByteArray(Charsets.UTF_8).size
    val head = summaryPassages(text, remaining / 2).firstOrNull().orEmpty()
    val tail = summaryPassages(text.reversed(), remaining - remaining / 2).firstOrNull().orEmpty().reversed()
    return head + NOTICE_GAP + tail
}

// Keep each passage small enough for byte fallback tokenization to fit inside the 2048-token context, including the instructions
// and output allowance. Prefer a whitespace boundary, and never split a Unicode code point.
internal fun summaryPassages(text: String, maxBytes: Int = SUMMARY_PASSAGE_BYTES): Sequence<String> = sequence {
    require(maxBytes >= 4)
    var start = 0
    while (start < text.length) {
        var end = start
        var bytes = 0
        var lastBreak = start
        while (end < text.length) {
            val point = text.codePointAt(end)
            val width = when {
                point < 0x80 -> 1
                point < 0x800 -> 2
                point < 0x10000 -> 3
                else -> 4
            }
            if (bytes + width > maxBytes) break
            bytes += width
            end += Character.charCount(point)
            if (Character.isWhitespace(point)) lastBreak = end
        }
        if (end < text.length && lastBreak > start) end = lastBreak
        val passage = text.substring(start, end).trim()
        if (passage.isNotEmpty()) yield(passage)
        start = end
    }
}
