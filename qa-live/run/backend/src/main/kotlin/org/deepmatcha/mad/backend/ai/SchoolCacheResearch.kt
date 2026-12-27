package org.deepmatcha.mad.backend.ai

import java.net.URI
import java.time.LocalDate
import java.time.ZoneId
import java.util.PriorityQueue
import kotlinx.coroutines.flow.first
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.Assignment
import org.deepmatcha.mad.contract.Course
import org.deepmatcha.mad.contract.KstMoment
import org.deepmatcha.mad.contract.ResourceKind
import org.deepmatcha.mad.contract.SchoolRepository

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
        "읽은 자료만 근거로 과목명과 자료 제목을 인용하고, 없는 정보는 알 수 없다고 답하세요. " +
        "웹 주소 대신 자료 이름을 사용하세요.\n질문: "
    if (question.isEmpty() || instruction.length + question.length > 2_000) {
        return ApiResult.Failure(ApiErrorCode.INVALID_ARGUMENT, false, "school_research_question")
    }
    val pages = SchoolCachePages.load(school, question, today)
        ?: return ApiResult.Failure(ApiErrorCode.NOT_FOUND, false, "school_cache_empty")
    return when (val result = DynamicCrawlAgent(client, pages).run(config, INDEX_URL, instruction + question)) {
        is ApiResult.Failure -> result
        is ApiResult.Success -> pages.answer(result.data)
    }
}

/** One request, one authenticated repository snapshot. Its URIs are opaque in-memory lookup keys. */
private class SchoolCachePages(entries: List<SchoolDocument>) : DynamicPageReader {
    private val documents = entries.mapIndexed { index, document ->
        URI(INDEX_URL).resolve("/documents/" + (index + 1)) to document
    }.toMap()
    private val index = RenderedPage("학교에 로그인해 이 기기에 동기화한 자료 목록", documents.map { (uri, document) ->
        RenderedLink(uri.path, document.label)
    })

    override suspend fun read(url: URI): ApiResult<RenderedPage> {
        if (url.toString() == INDEX_URL) return ApiResult.Success(index)
        val doc = documents[url] ?: return ApiResult.Failure(ApiErrorCode.NOT_FOUND, false, "school_document_unknown")
        return ApiResult.Success(RenderedPage(doc.label + "\n" + doc.text, emptyList()))
    }

    fun answer(result: CrawlResult): ApiResult<SchoolResearchResult> {
        val visited = result.visitedUrls.mapNotNull { url ->
            val uri = URI(url)
            documents[uri]?.let { uri to it.label }
        }.toMap()
        if (visited.isEmpty()) return ApiResult.Failure(ApiErrorCode.SOURCE_UNAVAILABLE, false, "school_research_no_evidence")
        val labels = visited.flatMap { (uri, label) -> listOf(uri.toString() to label, uri.path to label) }.toMap()
        // School answers cite local titles. Model-generated URLs have no verified relationship to a cache entry.
        val answer = reference.replace(result.answer) { match -> labels[match.value] ?: "링크 생략" }
        return ApiResult.Success(SchoolResearchResult(answer, visited.values.toList()))
    }

    companion object {
        private val reference = Regex("""https?://[^\s<>)\]]+|/documents/\d+\b""", RegexOption.IGNORE_CASE)
        private val words = Regex("""[\p{L}\p{N}]+""")

        suspend fun load(school: SchoolRepository, query: String, today: LocalDate): SchoolCachePages? {
            val courses = school.observeCourses().first().associateBy { it.id }
            if (courses.isEmpty()) return null
            val terms = words.findAll(query.lowercase()).map { it.value }.distinct().take(32).toList()
            fun matches(text: String) = terms.count { text.contains(it, ignoreCase = true) }
            fun courseRank(name: String) = matches(name) + if (name.isNotBlank() && query.contains(name, true)) 4 else 0

            val deadlineQuery = listOf("마감", "기한", "제출", "deadline", "due").any { query.contains(it, true) }
            val order = compareByDescending<SchoolDocument> { it.score }.thenBy { it.upcoming }.thenByDescending { it.updated }
                .thenBy { it.label }.thenBy { it.id }
            val top = PriorityQueue<SchoolDocument>(MAX_DOCUMENTS, order.reversed())
            fun add(id: String, course: String, kind: String, title: String, body: String, updated: Long, due: LocalDate? = null) {
                val label = course.take(64) + " · " + kind + " · " + title.take(80)
                val score = 4 * courseRank(course) + 4 * matches(title) + 2 * matches(kind) + matches(body)
                val upcoming = if (deadlineQuery && due != null && due >= today) due.toEpochDay() else Long.MAX_VALUE
                top.add(SchoolDocument(id, label, body, score, upcoming, updated))
                if (top.size > MAX_DOCUMENTS) top.remove()
            }
            val assignments = school.observeAssignments(includeHidden = false).first()
            val assignmentIds = assignments.mapTo(hashSetOf()) { it.id }
            for (item in assignments) {
                val course = courses[item.courseId] ?: continue
                if (!item.hidden) add(item.id, course.name, "과제", item.title, item.researchText(),
                    item.source?.remoteUpdatedAt?.epochSecond ?: 0, item.dueAt?.date?.takeUnless { item.completed })
            }
            val courseOrder = courses.values.sortedWith(compareByDescending<Course> {
                courseRank(it.name)
            }.thenByDescending { it.syncEnabled }.thenBy { it.name }.thenBy { it.id })
            for (course in courseOrder.take(MAX_COURSE_READS)) {
                for (item in school.observeResources(course.id).first()) {
                    if (item.courseId != course.id || (item.kind == ResourceKind.ASSIGNMENT && item.id in assignmentIds)) continue
                    add(item.id, course.name, item.kind.label(), item.title, visibleSchoolText(item.contentText.orEmpty()).take(6_000),
                        item.source.remoteUpdatedAt?.epochSecond ?: 0)
                }
            }
            return if (top.isEmpty()) null else SchoolCachePages(top.sortedWith(order))
        }
    }
}

private data class SchoolDocument(val id: String, val label: String, val text: String, val score: Int, val upcoming: Long, val updated: Long)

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
    submissionFormat?.let { appendLine("제출 형식: " + it.take(300)) }
    submissionMethod?.let { appendLine("제출 방법: " + it.take(500)) }
    gradingCriteria?.let { appendLine("평가 기준: " + it.take(1_200)) }
    description?.let { append(visibleSchoolText(it).take(4_000)) }
}
