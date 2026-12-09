package org.deepmatcha.mad.backend.ai

import java.net.URI
import java.time.LocalDate
import java.time.ZoneId
import java.util.PriorityQueue
import kotlinx.coroutines.flow.first
import org.deepmatcha.mad.backend.school.canvas.canvasFileLinks
import org.deepmatcha.mad.backend.school.canvas.isPdf
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.Assignment
import org.deepmatcha.mad.contract.Course
import org.deepmatcha.mad.contract.KstMoment
import org.deepmatcha.mad.contract.Resource
import org.deepmatcha.mad.contract.ResourceKind
import org.deepmatcha.mad.contract.SchoolRepository
import org.deepmatcha.mad.contract.visibleDocumentText

data class SchoolResearchResult(val answer: String, val sources: List<String>)

private const val INDEX_URL = "https://school-cache.invalid/index"
private const val MAX_COURSE_READS = 32
private const val MAX_DOCUMENTS = 24

internal suspend fun runSchoolResearch(
    client: PersonalServerClient,
    config: PersonalServerConfig,
    goal: String,
    school: SchoolRepository,
): ApiResult<SchoolResearchResult> {
    val question = goal.trim()
    val today = LocalDate.now(ZoneId.of("Asia/Seoul"))
    val instruction = "한국 시간 오늘은 $today 입니다. 한국어로 답하세요. 학교 캐시 목록에서 open_link로 관련 자료를 직접 읽으세요. " +
        "공지·과제가 PDF를 참조하거나 본문만으로 답이 부족하면 상세에 표시된 관련 첨부 PDF를 open_link로 여세요. " +
        "읽은 자료만 근거로 과목명과 자료 제목(PDF는 쪽수도)을 인용하고, 확인하지 못한 정보는 추측하지 마세요. " +
        "웹 주소 대신 자료 이름을 사용하세요.\n질문: "
    if (question.isEmpty() || instruction.length + question.length > 2_000) {
        return ApiResult.Failure(ApiErrorCode.INVALID_ARGUMENT, false, "school_research_question")
    }
    val pages = SchoolCachePages.load(school, question, today)
        ?: return ApiResult.Failure(ApiErrorCode.NOT_FOUND, false, "school_cache_empty")
    return when (val result = DynamicCrawlAgent(client, pages).run(config, INDEX_URL, instruction + redactLinks(question))) {
        is ApiResult.Failure -> result
        is ApiResult.Success -> pages.answer(result.data)
    }
}

/** Opaque in-memory lookup keys are scoped to one request and its authenticated repository. */
private class SchoolCachePages(
    private val school: SchoolRepository,
    private val terms: List<String>,
    entries: List<SchoolDocument>,
) : DynamicPageReader {
    private class Page(val label: String, val sourceKey: URI, val read: suspend () -> ApiResult<RenderedPage>)

    private val documents = mutableMapOf<URI, Page>()
    private val pdfLinks = mutableMapOf<String, RenderedLink>()
    private val unverified = linkedSetOf<String>()
    private val index = RenderedPage("학교에 로그인해 이 기기에 동기화한 자료 목록", entries.map { doc ->
        link(doc.label) { ApiResult.Success(detail(doc)) }
    })

    private fun link(
        label: String, sourceLabel: String = label, sourceKey: URI? = null,
        read: suspend (URI) -> ApiResult<RenderedPage>,
    ): RenderedLink {
        val uri = URI(INDEX_URL).resolve("/documents/" + (documents.size + 1))
        val key = sourceKey ?: uri
        documents[uri] = Page(sourceLabel, key) { read(key) }
        return RenderedLink(uri.path, label)
    }

    override suspend fun read(url: URI): ApiResult<RenderedPage> {
        if (url.toString() == INDEX_URL) return ApiResult.Success(index)
        val doc = documents[url] ?: return ApiResult.Failure(ApiErrorCode.NOT_FOUND, false, "school_document_unknown")
        return doc.read()
    }

    private suspend fun detail(doc: SchoolDocument): RenderedPage {
        val body = RenderedPage(doc.label + "\n" + doc.text, emptyList())
        if (doc.kind != ResourceKind.NOTICE && doc.kind != ResourceKind.ASSIGNMENT) return body
        val externalCourse = doc.course.source.externalId ?: return body
        // A ranked Assignment has the detailed fields, but its paired Resource owns the file links.
        val resource = doc.resource ?: school.observeResources(doc.course.id, setOf(doc.kind)).first()
            .firstOrNull { it.courseId == doc.course.id && it.kind == doc.kind && it.id == doc.id } ?: return body
        val attached = resource.canvasFileLinks(externalCourse).associateBy { "pdf:${doc.course.id}:${it.id}" }
        if (attached.isEmpty()) return body
        val catalog = when (val result = school.listDocuments(doc.course.id)) {
            is ApiResult.Success -> result.data
            is ApiResult.Failure -> return if (attached.values.any { it.isPdf() })
                body.copy(text = unavailable(doc.label) + "\n" + body.text) else body
        }
        val allowed = catalog.filter {
            it.courseId == doc.course.id && it.kind == ResourceKind.FILE && it.id in attached
        }.associateBy { it.id }
        val missingPdf = attached.any { (id, file) -> id !in allowed && file.isPdf() }
        val text = if (missingPdf) unavailable(doc.label, "과목 자료 목록에 없는 첨부 PDF는 열 수 없음") + "\n" + body.text else body.text
        return body.copy(text = text, links = allowed.values.map { ref ->
            pdfLinks.getOrPut(ref.id) {
                val label = documentLabel(doc.course, "첨부 PDF", ref.title)
                link(label) { readPdf(ref.id, label, it) }
            }
        })
    }

    private fun unavailable(label: String, reason: String = "권한 또는 본문 텍스트를 확인할 수 없음"): String =
        "$label: 첨부 자료 미확인 ($reason)".also { unverified += it }

    private suspend fun readPdf(id: String, label: String, sourceKey: URI): ApiResult<RenderedPage> {
        val sections = when (val result = school.readDocument(id)) {
            is ApiResult.Success -> result.data
            is ApiResult.Failure -> return result.copy(detail = unavailable(label))
        }
        data class Passage(val page: Int, val text: String)
        val passages = sections.flatMap { section ->
            val page = section.page
            if (page == null || page < 1 || section.text.isBlank()) emptyList()
            else redactLinks(section.text).trim().chunked(1_000).map { Passage(page, "PDF ${page}쪽\n$it") }
        }
        if (passages.isEmpty()) return ApiResult.Failure(ApiErrorCode.SOURCE_UNAVAILABLE, false, unavailable(label))
        // A crawl observation is limited to 7,000 characters. Prefer relevant text even on later pages.
        fun render(group: List<Passage>, links: List<RenderedLink> = emptyList(), prefix: String = "") =
            ApiResult.Success(RenderedPage("$label\n$prefix" + group.joinToString("\n") { it.text }, links))
        if (passages.sumOf { it.text.length + 1 } <= 6_700) return render(passages)

        val selected = passages.indices.sortedByDescending { matches(passages[it].text, terms) }.take(6).sorted()
        val links = passages.asSequence().filterIndexed { index, _ -> index !in selected }.chunked(6).take(MAX_DOCUMENTS)
            .mapIndexed { index, group ->
                val span = "PDF ${group.first().page}–${group.last().page}쪽 · 구간 ${index + 1}"
                link(span, sourceLabel = label, sourceKey = sourceKey) { render(group) }
            }.toList()
        return render(selected.map { passages[it] }, links, "관련 본문 발췌 (부족하면 쪽 구간을 여세요):\n")
    }

    fun answer(result: CrawlResult): ApiResult<SchoolResearchResult> {
        val visited = result.visitedUrls.mapNotNull { url ->
            val uri = URI(url)
            documents[uri]?.let { uri to it }
        }.toMap()
        if (visited.isEmpty()) return ApiResult.Failure(ApiErrorCode.SOURCE_UNAVAILABLE, false, "school_research_no_evidence")
        val labels = visited.flatMap { (uri, page) -> listOf(uri.toString() to page.label, uri.path to page.label) }.toMap()
        // School answers cite local titles. Model-generated URLs have no verified relationship to a cache entry.
        val answer = reference.replace(result.answer) { match -> labels[match.value] ?: "링크 생략" }
        val sources = visited.values.distinctBy { it.sourceKey }.map { it.label }
        return ApiResult.Success(SchoolResearchResult((listOf(answer) + unverified).joinToString("\n"), sources))
    }

    companion object {
        private val reference = Regex("""https?://[^\s<>)\]]+|/documents/\d+\b""", RegexOption.IGNORE_CASE)
        private val words = Regex("""[\p{L}\p{N}]+""")

        suspend fun load(school: SchoolRepository, query: String, today: LocalDate): SchoolCachePages? {
            val courses = school.observeCourses().first().associateBy { it.id }
            if (courses.isEmpty()) return null
            val terms = words.findAll(query.lowercase()).map { it.value }.distinct().take(32).toList()
            fun courseRank(name: String) = matches(name, terms) + if (name.isNotBlank() && query.contains(name, true)) 4 else 0

            val deadlineQuery = listOf("마감", "기한", "제출", "deadline", "due").any { query.contains(it, true) }
            val order = compareByDescending<SchoolDocument> { it.score }.thenBy { it.upcoming }.thenByDescending { it.updated }
                .thenBy { it.label }.thenBy { it.id }
            val top = PriorityQueue<SchoolDocument>(MAX_DOCUMENTS, order.reversed())
            fun add(id: String, course: Course, kind: ResourceKind, title: String, body: String, updated: Long,
                    due: LocalDate? = null, resource: Resource? = null) {
                val label = documentLabel(course, kind.label(), title)
                val score = 4 * courseRank(course.name) + 4 * matches(title, terms) + 2 * matches(kind.label(), terms) + matches(body, terms)
                val upcoming = if (deadlineQuery && due != null && due >= today) due.toEpochDay() else Long.MAX_VALUE
                top.add(SchoolDocument(id, label, body, score, upcoming, updated, course, kind, resource))
                if (top.size > MAX_DOCUMENTS) top.remove()
            }
            val assignments = school.observeAssignments(includeHidden = false).first()
            val assignmentIds = assignments.mapTo(hashSetOf()) { it.courseId to it.id }
            for (item in assignments) {
                val course = courses[item.courseId] ?: continue
                if (!item.hidden) add(item.id, course, ResourceKind.ASSIGNMENT, item.title, item.researchText(),
                    item.source?.remoteUpdatedAt?.epochSecond ?: 0, item.dueAt?.date?.takeUnless { item.completed })
            }
            val courseOrder = courses.values.sortedWith(compareByDescending<Course> {
                courseRank(it.name)
            }.thenByDescending { it.syncEnabled }.thenBy { it.name }.thenBy { it.id })
            for (course in courseOrder.take(MAX_COURSE_READS)) {
                for (item in school.observeResources(course.id).first()) {
                    if (item.courseId != course.id || (item.kind == ResourceKind.ASSIGNMENT && (course.id to item.id) in assignmentIds)) continue
                    add(item.id, course, item.kind, item.title, redactLinks(visibleDocumentText(item.contentText.orEmpty())).take(6_000),
                        item.source.remoteUpdatedAt?.epochSecond ?: 0, resource = item)
                }
            }
            return if (top.isEmpty()) null else SchoolCachePages(school, terms, top.sortedWith(order))
        }
    }
}

private data class SchoolDocument(
    val id: String, val label: String, val text: String, val score: Int, val upcoming: Long, val updated: Long,
    val course: Course, val kind: ResourceKind, val resource: Resource?,
)

private fun matches(text: String, terms: List<String>) = terms.count { text.contains(it, ignoreCase = true) }

private val materialLink = Regex("""(?:https?://|//[\w.-]+\.[\w-]+|/(?:api/v1/|courses/\d+|files/\d+))[^\s<>]*""", RegexOption.IGNORE_CASE)
internal fun redactLinks(text: String) = materialLink.replace(text, "링크 생략")
private fun documentLabel(course: Course, kind: String, title: String) =
    redactLinks(course.name).take(64) + " · " + kind + " · " + redactLinks(title).take(80)

private fun ResourceKind.label() = when (this) {
    ResourceKind.ASSIGNMENT -> "과제"
    ResourceKind.NOTICE -> "공지"
    ResourceKind.FILE -> "파일"
    ResourceKind.LECTURE -> "강의"
    ResourceKind.OTHER -> "자료"
}

private fun KstMoment.display() = if (time == null) date.toString() else "$date $time KST"

private fun Assignment.researchText() = buildString {
    dueAt?.let { appendLine("마감: " + it.display()) }
    availableAt?.let { appendLine("시작: " + it.display()) }
    appendLine("완료: " + if (completed) "예" else "아니요")
    submissionFormat?.let { appendLine("제출 형식: " + redactLinks(it).take(300)) }
    submissionMethod?.let { appendLine("제출 방법: " + redactLinks(it).take(500)) }
    gradingCriteria?.let { appendLine("평가 기준: " + redactLinks(it).take(1_200)) }
    description?.let { append(redactLinks(visibleDocumentText(it)).take(4_000)) }
}
