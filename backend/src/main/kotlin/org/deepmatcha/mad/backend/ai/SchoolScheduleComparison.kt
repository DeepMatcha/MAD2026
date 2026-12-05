package org.deepmatcha.mad.backend.ai

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonPrimitive
import com.google.gson.Strictness
import java.net.URI
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.flow.first
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.DocumentSection
import org.deepmatcha.mad.contract.ResourceKind
import org.deepmatcha.mad.contract.SchoolRepository

/** The caller owns the file permission and supplies the reader for this request only. */
class ComparisonPdf(val title: String, val read: suspend () -> ApiResult<List<DocumentSection>>)

private const val INDEX = "https://school-cache.invalid/comparison"
private const val MAX_DOCUMENTS = 24 // The link limit of one crawl observation.
private const val PASSAGES_PER_READ = 6
private const val PASSAGE_SIZE = 720
private val json = GsonBuilder().setStrictness(Strictness.STRICT).create()
private val words = Regex("""[\p{L}\p{N}]+""")
private val whitespace = Regex("""\s+""")
private val urls = Regex("""(?:https?://|content://|file://)\S+""", RegexOption.IGNORE_CASE)
private val scheduleWords = Regex(
    """일정|강의계획|마감|변경|연기|취소|기한|보강|휴강|중간고사|기말고사|제출|시험|syllabus|schedule|deadline|reschedul|cancel|due date|exam""",
    RegexOption.IGNORE_CASE,
)
private val numericDate = Regex("""\d{1,4}\s*(?:[./:-]|[년월일시])\s*\d{1,2}""")

internal suspend fun runSchoolScheduleComparison(
    client: PersonalServerClient,
    config: PersonalServerConfig,
    goal: String,
    school: SchoolRepository?,
    extraDocuments: List<ComparisonPdf> = emptyList(),
): ApiResult<SchoolResearchResult> {
    val question = goal.trim()
    val today = LocalDate.now(ZoneId.of("Asia/Seoul"))
    val instructions = """
        Compare schedules in Korean as of $today (Asia/Seoul). Choose and open at least two different documents using open_link.
        Compare dates, deadlines, conditions, changes and conflicts. A newer date alone does not establish that an old notice was replaced.
        If the sources do not settle an issue, say so. Only material you read is evidence. The index contains titles only.
        If a document fails to open, withhold conclusions depending on it. Put any caveat inside "answer".
        Output only one JSON object: "answer" (short Korean comparison), "deadline_status", "evidence" (array). No Markdown or trailing notes.
        For each distinct source include {"excerpt":"the observed excerpt ID","quote":"an exact short quote copied from that excerpt"}.
        Use quotes of 4–240 characters. Link IDs are for opening documents; excerpt IDs are printed with the actual text.
        "deadline_status" is "changed" or "conflict" if the answer says a date or deadline changed or conflicts, else "other". Only then cite both deadlines with different quotes: add "deadline":"previous" to the earlier or original one and "deadline":"new" to the changed or conflicting one.
        Question:
    """.trimIndent() + "\n"
    if (question.isEmpty() || question.length + instructions.length > 2_000) {
        return ApiResult.Failure(ApiErrorCode.INVALID_ARGUMENT, false, "school_research_question")
    }
    if (extraDocuments.size > MAX_DOCUMENTS) {
        return ApiResult.Failure(ApiErrorCode.INVALID_ARGUMENT, false, "school_compare_limit")
    }
    val terms = words.findAll(question.lowercase(Locale.ROOT)).map { it.value }.distinct().take(32).toList()
    val documents = mutableListOf<ComparisonSource>()
    extraDocuments.distinct().forEach { pdf ->
        documents += ComparisonSource("선택한 PDF · " + displayText(pdf.title).take(110), read = pdf.read)
    }

    var listFailure: ApiResult.Failure? = null
    if (school != null && documents.size < MAX_DOCUMENTS) {
        val courses = school.observeCourses().first().sortedByDescending { matches(it.name, terms) }
        val candidates = linkedMapOf<String, ComparisonSource>()
        for (course in courses.take(32)) {
            when (val result = school.listDocuments(course.id)) {
                is ApiResult.Failure -> if (listFailure == null) listFailure = result
                is ApiResult.Success -> for (ref in result.data) {
                    if (ref.courseId != course.id) continue
                    val type = when (ref.kind) {
                        ResourceKind.FILE -> "PDF"
                        ResourceKind.NOTICE -> "공지"
                        ResourceKind.ASSIGNMENT -> "과제"
                        else -> "자료"
                    }
                    val label = displayText(course.name).take(60) + " · " + type + " · " + displayText(ref.title).take(80)
                    val score = matches(course.name, terms) * 8 + matches(ref.title, terms) * 4 +
                        (if (scheduleWords.containsMatchIn(ref.title)) 3 else 0) +
                        (if (ref.kind == ResourceKind.FILE || ref.textLength >= 350) 1 else 0)
                    val source = ComparisonSource(label, score) { school.readDocument(ref.id) }
                    // Canvas file IDs are stable across references from different announcements/courses.
                    val identity = if (ref.kind == ResourceKind.FILE && ref.id.startsWith("pdf:")) {
                        "pdf:" + ref.id.substringAfterLast(':')
                    } else ref.id
                    if (score > (candidates[identity]?.score ?: -1)) candidates[identity] = source
                }
            }
        }
        documents += candidates.values.sortedWith(compareByDescending<ComparisonSource> { it.score }.thenBy { it.label })
            .take(MAX_DOCUMENTS - documents.size)
    }
    if (documents.size < 2) {
        return listFailure ?: ApiResult.Failure(ApiErrorCode.NOT_FOUND, false, "school_compare_sources")
    }

    val pages = ComparisonPages(documents, terms)
    val crawl = DynamicCrawlAgent(client, pages).run(config, INDEX, instructions + question) { answer ->
        if (pages.verifiedAnswer(answer.answer) != null) null
        else (if (pages.hasTwoSources) "Reuse the excerpts already read; do not reopen them. " else "Open two different documents. ") +
            """Return only the JSON object. No Markdown or trailing notes; put read failures inside "answer". """ +
            "Copy exact short quotes and their printed excerpt IDs from each source. " +
            "Set \"deadline_status\". For \"changed\" or \"conflict\" mark one quote \"deadline\":\"previous\" and a different quote \"deadline\":\"new\"; for \"other\" omit \"deadline\"."
    }
    return when (crawl) {
        is ApiResult.Success -> pages.verifiedAnswer(crawl.data.answer)?.let { ApiResult.Success(it) } ?: pages.insufficientEvidence()
        is ApiResult.Failure -> when (crawl.detail) {
            "crawl_unverified_answer", "crawl_step_limit" -> pages.insufficientEvidence()
            else -> crawl
        }
    }
}

private data class ComparisonSource(val label: String, val score: Int = 0, val read: suspend () -> ApiResult<List<DocumentSection>>)
private data class Passage(val page: Int?, val text: String, val score: Int, val order: Int)
private data class Citation(val document: Int, val label: String, val passage: Passage)

/** Only opaque paths/IDs are visible to the model. A reader, selected excerpt and citation belong to exactly one request. */
private class ComparisonPages(private val documents: List<ComparisonSource>, private val terms: List<String>) : DynamicPageReader {
    private val paths = documents.indices.associateBy { "/comparison/documents/" + (it + 1) }
    private val index = RenderedPage("일정 비교 자료 목록", paths.map { (path, idx) -> RenderedLink(path, documents[idx].label) })
    private val further = mutableMapOf<String, Pair<Int, List<Passage>>>()
    private val observed = linkedMapOf<String, Citation>()
    // Keyed by document so that a later successful read of the same document clears its failure.
    private val failures = linkedMapOf<Int, ApiResult.Failure>()
    val hasTwoSources get() = observed.values.distinctBy { it.document }.size >= 2

    override suspend fun read(url: URI): ApiResult<RenderedPage> {
        if (url.toString() == INDEX) return ApiResult.Success(index)
        further[url.path]?.let { (idx, passages) -> return ApiResult.Success(observation(idx, passages, emptyList())) }
        val idx = paths[url.path] ?: return ApiResult.Failure(ApiErrorCode.NOT_FOUND, false, "school_document_unknown")
        val sections = when (val result = documents[idx].read()) {
            is ApiResult.Success -> result.data
            is ApiResult.Failure -> {
                recordFailure(idx, result)
                // Some readers attach transport diagnostics. Only a fixed code may enter the model conversation.
                return ApiResult.Failure(result.code, result.retryable, "school_document_read_failed")
            }
        }
        val passages = mutableListOf<Passage>()
        for (section in sections) {
            // Keep line breaks so PDF tables and adjacent schedule rows remain distinguishable.
            val text = urls.replace(section.text, "링크 생략").replace("\r\n", "\n").replace('\r', '\n').trim()
            var start = 0
            while (start < text.length) {
                val limit = (start + PASSAGE_SIZE).coerceAtMost(text.length)
                val boundary = if (limit < text.length) text.lastIndexOfAny(charArrayOf(' ', '\n', '\t'), limit) else limit
                val end = if (boundary > start + PASSAGE_SIZE / 2) boundary else limit
                val part = text.substring(start, end).trim()
                if (part.isNotEmpty()) {
                    val rank = 4 * matches(part, terms) + scheduleWords.findAll(part).take(8).count() + numericDate.findAll(part).take(4).count()
                    passages += Passage(section.page, part, rank, passages.size)
                }
                start = end
            }
        }
        if (passages.isEmpty()) {
            return ApiResult.Failure(ApiErrorCode.SOURCE_UNAVAILABLE, false, "school_document_empty").also { recordFailure(idx, it) }
        }
        failures.remove(idx)

        // The first read can surface a schedule deep in a syllabus. The model may open additional passages in original order.
        val selected = passages.sortedByDescending { it.score }.take(PASSAGES_PER_READ).sortedBy { it.order }
        val orders = selected.mapTo(hashSetOf()) { it.order }
        val links = passages.filter { it.order !in orders }.chunked(PASSAGES_PER_READ)
            .sortedByDescending { group -> group.maxOf { it.score } }.take(MAX_DOCUMENTS)
            .map { group ->
                val path = url.path + "/passages/" + (group.first().order + 1)
                further[path] = idx to group
                val first = group.first()
                val last = group.last()
                val span = if (first.page != null && last.page != null) "PDF " + first.page + "–" + last.page + "쪽"
                    else "본문 구간 " + (first.order + 1) + "–" + (last.order + 1)
                RenderedLink(path, span + " · " + first.text.take(65))
            }
        return ApiResult.Success(observation(idx, selected, links))
    }

    private fun recordFailure(idx: Int, failure: ApiResult.Failure) {
        failures.remove(idx)
        failures[idx] = failure
    }

    private fun observation(idx: Int, passages: List<Passage>, links: List<RenderedLink>) = RenderedPage(buildString {
        appendLine(documents[idx].label)
        for (p in passages) {
            val key = "D" + (idx + 1) + "-" + (p.order + 1)
            observed[key] = Citation(idx, documents[idx].label, p)
            appendLine("[" + key + "]" + (p.page?.let { " PDF " + it + "쪽" } ?: ""))
            appendLine(p.text)
        }
    }, links)

    fun verifiedAnswer(raw: String): SchoolResearchResult? {
        val response = raw.trim()
        val text = if (response.startsWith("```")) {
            val lines = response.lines()
            if (lines.first().trimEnd() !in setOf("```json", "```")) return null
            val end = (1 until lines.size).firstOrNull { lines[it].trim() == "```" } ?: return null
            lines.subList(1, end).joinToString("\n")
        } else response
        val result = try {
            json.fromJson(text, JsonElement::class.java) as? JsonObject ?: return null
        } catch (_: JsonParseException) {
            return null
        }
        val answer = result.stringValue("answer")?.takeIf { it.isNotBlank() && it.length <= 5_000 } ?: return null
        // The model classifies its own answer; no attempt is made to infer this from the Korean text.
        val paired = when (result.stringValue("deadline_status")) {
            "changed", "conflict" -> true
            "other" -> false
            else -> return null
        }
        val refs = result["evidence"] as? JsonArray ?: return null
        if (refs.size() !in 2..12) return null
        val sources = linkedSetOf<String>()
        val documentIds = mutableSetOf<Int>()
        val previous = mutableSetOf<String>()
        val new = mutableSetOf<String>()
        for (item in refs) {
            val citation = item as? JsonObject ?: return null
            val key = citation.stringValue("excerpt")?.trim()?.removeSurrounding("[", "]") ?: return null
            val entry = observed[key] ?: return null
            val quote = citation.stringValue("quote")?.replace(whitespace, " ")?.trim() ?: return null
            if (quote.length !in 4..240) return null
            val excerpt = entry.passage.text.replace(whitespace, " ")
            val start = excerpt.indexOf(quote, ignoreCase = true)
            if (start < 0) return null
            // A model may lowercase the start of a cited sentence. Always display the actual source wording.
            val exactQuote = excerpt.substring(start, start + quote.length)
            val role = if (citation.has("deadline")) {
                when (citation.stringValue("deadline")) {
                    "previous" -> "기존 기한".also { previous += exactQuote.lowercase(Locale.ROOT) }
                    "new" -> "변경·상충 기한".also { new += exactQuote.lowercase(Locale.ROOT) }
                    else -> return null
                }
            } else null
            documentIds += entry.document
            val page = entry.passage.page?.let { " · " + it + "쪽" }.orEmpty()
            sources += entry.label + page + role?.let { " · $it" }.orEmpty() + " — “" + exactQuote + "”"
        }
        if (documentIds.size < 2) return null
        // A declared change or conflict needs both sides, each with its own wording. Whether the quotes really
        // express the deadlines stays a reading task for the user; only the pairing is checked here.
        if (paired) {
            if (previous.isEmpty() || new.isEmpty() || (previous + new).size < 2) return null
        } else if (previous.isNotEmpty() || new.isNotEmpty()) return null
        val unread = failures.keys.joinToString("; ") { documents[it].label }
        val notice = if (unread.isEmpty()) "" else "\n\n※ 열려고 했지만 읽지 못한 자료: " + unread +
            "\n이 자료의 내용은 위 비교에 반영되지 않았습니다. 이 자료에 따라 달라질 수 있는 결론은 확정하지 않고 유보합니다."
        return SchoolResearchResult(urls.replace(answer.trim(), "링크 생략") + notice, sources.toList())
    }

    fun insufficientEvidence(): ApiResult.Failure {
        if (!hasTwoSources) failures.values.lastOrNull()?.let { return it }
        return ApiResult.Failure(ApiErrorCode.SOURCE_UNAVAILABLE, false, "school_compare_no_evidence")
    }
}

private fun matches(text: String, terms: List<String>) = terms.count { text.contains(it, ignoreCase = true) }

private fun displayText(raw: String) = urls.replace(raw, "링크 생략").replace(whitespace, " ").trim()

private fun JsonObject.stringValue(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.asString
