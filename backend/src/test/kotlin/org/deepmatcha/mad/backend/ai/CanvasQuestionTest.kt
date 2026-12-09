package org.deepmatcha.mad.backend.ai

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.deepmatcha.mad.contract.*
import org.junit.Assert.*
import org.junit.Test

class CanvasQuestionTest {
    private val sourceRef = SourceRef(Provider.SCHOOL, "100", null, null)
    private val alpha = Course("a", "합성과목", sourceRef, true, SyncStatus(SyncState.IDLE, null, null, null))
    private val beta = alpha.copy(id = "b", name = "두번째과목")
    private val config = PersonalServerConfig("https://model.example.test/v1", "synthetic", "")
    private val now = Instant.parse("2026-12-01T01:00:00Z")
    private val sheet = SchoolFileLink("11", "Calendar.pdf", "application/pdf")
    private val requests = mutableListOf<JsonObject>()
    private val opened = mutableListOf<String>()
    private val calls = mutableListOf<String>()

    private fun pdf(file: SchoolFileLink) = CanvasQuestionPdf(file.id, file.name.orEmpty()) {
        opened += file.id
        ApiResult.Success(listOf(DocumentSection(3, "Synthetic text for ${file.name}: 12월 8일")))
    }

    private open inner class Fixture : CanvasQuestionSource {
        override suspend fun courses(since: Instant) = ApiResult.Success(listOf(alpha, beta))
        override suspend fun assignments(course: Course, since: Instant): ApiResult<List<CanvasAssignmentFact>> {
            calls += "tasks:${course.id}"
            assertEquals(now, since)
            return ApiResult.Success(listOf(
                CanvasAssignmentFact("과제 A", null, "미제출", "평가 기준은 정확성", emptyList()),
                CanvasAssignmentFact("과제 B", null, null, "평가 기준은 첨부를 참조", listOf(sheet))))
        }
        override suspend fun notices(course: Course, since: Instant): ApiResult<List<Resource>> {
            calls += "notices:${course.id}"
            return ApiResult.Success(listOf(Resource("n", course.id, ResourceKind.NOTICE, "기말 공지",
                "변경된 일정은 첨부를 참조하세요.", sourceRef, null, attachments = listOf(sheet))))
        }
        override suspend fun lectures(course: Course): ApiResult<List<String>> {
            calls += "videos:${course.id}"
            return ApiResult.Success(listOf("Week 1 · Video file"))
        }
        override suspend fun files(course: Course): ApiResult<List<CanvasQuestionPdf>> {
            calls += "files:${course.id}"
            return ApiResult.Success(listOf(pdf(sheet), pdf(sheet.copy(id = "22", name = "Other.pdf"))))
        }
        override fun attachment(course: Course, file: SchoolFileLink) = pdf(file)
    }

    private fun model(reply: (Int) -> String = { """{"finish_reason":"stop","message":{"content":"근거를 확인했습니다."}}""" }) =
        PersonalServerClient { _, _, request ->
            requests += JsonParser.parseString(requireNotNull(request)).asJsonObject
            ApiResult.Success(PersonalServerResponse(200, """{"choices":[${reply(requests.size)}]}"""))
        }

    @Test fun structuredSubmissionAndVideoQuestionNeverReadsPdfsOrInvokesTools() = runBlocking {
        val response = answerCanvasQuestion(model(), config, "합성과목 과제 제출 상태와 동영상 목록", Fixture(), { true }, now)
        val answer = (response as ApiResult.Success).data
        assertEquals(listOf("tasks:a", "videos:a"), calls)
        val request = requests.single()
        assertFalse(request.has("tools"))
        assertTrue(request.toString().contains("과제 A · 마감 표시 없음 · Canvas 제출 상태 미제출"))
        assertTrue(request.toString().contains("과제 B · 마감 표시 없음 · Canvas 제출 상태 미확인"))
        assertTrue(answer.answer.contains("watch progress"))
        assertTrue(opened.isEmpty())
    }

    @Test fun selectedTaskWithInlineEvidenceSkipsAnUnrelatedAttachment() = runBlocking {
        answerCanvasQuestion(model(), config, "합성과목 과제 A 평가 기준", Fixture(), { true }, now)
        val payload = requests.single().toString()
        assertTrue(payload.contains("정확성"))
        assertFalse(payload.contains("과제 B"))
        assertTrue(opened.isEmpty())
    }

    @Test fun referencedNoticeScheduleAndExplicitlyNamedFileAreReadDirectly() = runBlocking {
        val first = answerCanvasQuestion(model(), config, "합성과목 기말 공지의 변경된 일정", Fixture(), { true }, now)
        assertTrue((first as ApiResult.Success).data.sources.any { "Calendar.pdf" in it })
        assertTrue(requests.single().toString().contains("PDF 3쪽"))
        assertFalse(requests.single().has("tools"))
        val second = answerCanvasQuestion(model(), config, "합성과목 Other.pdf 내용", Fixture(), { true }, now)
        assertTrue((second as ApiResult.Success).data.sources.any { "Other.pdf" in it })
        assertFalse(requests.last().has("tools"))
        assertEquals(listOf("11", "22"), opened)
    }

    @Test fun confirmedAttachmentIsReadWhenCourseFilesListingIsRestricted() = runBlocking {
        val restricted = object : Fixture() {
            override suspend fun files(course: Course) = ApiResult.Failure(ApiErrorCode.FORBIDDEN, false)
        }
        val result = answerCanvasQuestion(model(), config, "합성과목 Calendar.pdf 내용", restricted, { true }, now)
        val answer = (result as ApiResult.Success).data
        assertEquals(listOf("11"), opened)
        assertTrue(answer.sources.any { "Calendar.pdf" in it })
        val payload = requests.single().toString()
        assertTrue(payload.contains("PDF 3쪽"))
        assertTrue(payload.contains("FORBIDDEN"))
    }

    private fun unreadable(file: SchoolFileLink) = CanvasQuestionPdf(file.id, file.name.orEmpty()) {
        opened += file.id
        ApiResult.Failure(ApiErrorCode.FORBIDDEN, false)
    }

    @Test fun unreadableDirectAttachmentReturnsLocalAnswerBeforeModelDiscovery() = runBlocking {
        val source = object : Fixture() {
            override suspend fun files(course: Course) = ApiResult.Failure(ApiErrorCode.FORBIDDEN, false)
            override fun attachment(course: Course, file: SchoolFileLink) = unreadable(file)
        }
        val noModel = PersonalServerClient { _, _, _ -> error("Unexpected model discovery or chat") }
        val discover = PersonalServerConfig(config.baseUrl, null, "")
        for (question in listOf(
            "합성과목 Calendar.pdf 본문 요약",
            "합성과목 공지에 첨부된 Calendar.pdf 본문 요약",
            "Read the PDF attached to the announcement in 합성과목.",
        )) {
            opened.clear()
            val result = answerCanvasQuestion(noModel, discover, question, source, { true }, now)
            val answer = (result as ApiResult.Success).data
            assertEquals(listOf(sheet.id), opened)
            assertTrue(answer.answer.contains("Could not verify the requested PDF text"))
            assertFalse(Regex("""\d+\s*쪽""").containsMatchIn(answer.answer))
            assertFalse(answer.sources.any { it.contains("Calendar.pdf") })
        }
    }

    @Test fun missingPdfCandidatesReturnLocalAnswerBeforeModelDiscovery() = runBlocking {
        val source = object : Fixture() {
            override suspend fun assignments(course: Course, since: Instant) = ApiResult.Success(emptyList<CanvasAssignmentFact>())
            override suspend fun notices(course: Course, since: Instant) = ApiResult.Success(emptyList<Resource>())
            override suspend fun files(course: Course) = ApiResult.Success(emptyList<CanvasQuestionPdf>())
        }
        val noModel = PersonalServerClient { _, _, _ -> error("Unexpected model discovery or chat") }
        val result = answerCanvasQuestion(noModel, PersonalServerConfig(config.baseUrl, null, ""),
            "합성과목 PDF 본문 요약", source, { true }, now)
        val answer = (result as ApiResult.Success).data
        assertTrue(answer.answer.contains("Could not verify the requested PDF text"))
        assertTrue(opened.isEmpty())
    }

    @Test fun unreadablePdfStillAllowsAnswerFromIndependentlyRequestedAssignmentFacts() = runBlocking {
        val source = object : Fixture() {
            override suspend fun files(course: Course) = ApiResult.Failure(ApiErrorCode.FORBIDDEN, false)
            override fun attachment(course: Course, file: SchoolFileLink) = unreadable(file)
        }
        val result = answerCanvasQuestion(model(), config, "합성과목 과제 제출 상태와 Calendar.pdf 본문 요약",
            source, { true }, now)
        val answer = (result as ApiResult.Success).data
        assertEquals(listOf(sheet.id), opened)
        val payload = requests.single().toString()
        assertTrue(payload.contains("과제 A · 마감 표시 없음 · Canvas 제출 상태 미제출"))
        assertTrue(payload.contains("PDF text unverified."))
        assertFalse(answer.sources.any { it.contains("Calendar.pdf") })
    }

    @Test fun unreadableComparisonFilesCannotProduceModelInventedPageCitation() = runBlocking {
        val other = sheet.copy(id = "22", name = "Other.pdf")
        val source = object : Fixture() {
            override suspend fun files(course: Course) = ApiResult.Success(listOf(unreadable(sheet), unreadable(other)))
            override fun attachment(course: Course, file: SchoolFileLink) = unreadable(file)
        }
        val client = model { turn ->
            if (turn == 1) """{"finish_reason":"tool_calls","message":{"tool_calls":[
                {"id":"a","type":"function","function":{"name":"open_link","arguments":"{\"linkId\":\"L1\"}"}},
                {"id":"b","type":"function","function":{"name":"open_link","arguments":"{\"linkId\":\"L2\"}"}}]}}"""
            else """{"finish_reason":"stop","message":{"content":"Calendar.pdf 99쪽에 가상 평가일이 명시되어 있습니다."}}"""
        }
        val result = answerCanvasQuestion(client, config, "합성과목 모든 PDF 본문 비교", source, { true }, now)
        val answer = (result as ApiResult.Success).data
        assertEquals(setOf(sheet.id, other.id), opened.toSet())
        assertTrue(answer.answer.contains("Could not verify the requested PDF text"))
        assertFalse(answer.answer.contains("99쪽"))
        assertFalse(answer.answer.contains("가상 평가일"))
        assertFalse(answer.sources.any { it.contains("Calendar.pdf") || it.contains("Other.pdf") })
    }

    @Test fun lateProfileFailureDuringDirectOrToolPdfReadStopsFurtherModelRequests() = runBlocking {
        for (compare in listOf(false, true)) {
            requests.clear()
            var denied = false
            val source = object : Fixture() {
                override suspend fun confirmAccess(): ApiResult<Unit> =
                    if (denied) ApiResult.Failure(ApiErrorCode.NETWORK, true) else ApiResult.Success(Unit)
                override fun attachment(course: Course, file: SchoolFileLink) = CanvasQuestionPdf(file.id, file.name.orEmpty()) {
                    denied = true
                    ApiResult.Failure(ApiErrorCode.FORBIDDEN, false)
                }
            }
            val model = model { """{"finish_reason":"tool_calls","message":{"tool_calls":[
                {"id":"c","type":"function","function":{"name":"open_link","arguments":"{\"linkId\":\"L1\"}"}}]}}""" }
            val question = if (compare) "합성과목 Calendar.pdf와 나머지 PDF 비교" else "합성과목 Calendar.pdf 내용"
            val result = answerCanvasQuestion(model, config, question, source, { true }, now)
            assertEquals(ApiErrorCode.NETWORK, (result as ApiResult.Failure).code)
            assertEquals(if (compare) 1 else 0, requests.size)
        }
    }

    @Test fun comparisonOfNamedPdfWithOtherFilesOffersOnlyListedPdfTools() = runBlocking {
        val client = model { turn -> if (turn == 1) """{"finish_reason":"tool_calls","message":{"tool_calls":[
            {"id":"c","type":"function","function":{"name":"open_link","arguments":"{\"linkId\":\"L1\"}"}}]}}"""
            else """{"finish_reason":"stop","message":{"content":"한 파일 확인"}}""" }
        val result = answerCanvasQuestion(client, config, "합성과목 Calendar.pdf와 나머지 PDF 비교", Fixture(), { true }, now)
        assertTrue(requests.first().has("tools"))
        assertEquals(1, opened.size)
        assertEquals(3, requests.size)
        assertTrue(requests.last().toString().contains("다른 PDF를 열어"))
        assertTrue((result as ApiResult.Success).data.answer.contains("The full comparison is unverified"))
    }

    @Test fun comparisonWithOneAvailablePdfShowsCoverageWithoutToolUse() = runBlocking {
        val source = object : Fixture() {
            override suspend fun files(course: Course) = ApiResult.Success(listOf(pdf(sheet)))
        }
        val result = answerCanvasQuestion(model(), config, "합성과목 모든 PDF 비교", source, { true }, now)
        assertFalse(requests.single().has("tools"))
        assertTrue((result as ApiResult.Success).data.answer.contains("The full comparison is unverified"))
    }

    @Test fun partialFailureReportsUnknownAndLossOfApprovalAfterPartialRefreshSendsNothing() = runBlocking {
        val source = object : Fixture() {
            override suspend fun assignments(course: Course, since: Instant): ApiResult<List<CanvasAssignmentFact>> =
                if (course == beta) ApiResult.Failure(ApiErrorCode.NETWORK, true) else super.assignments(course, since)
        }
        val partial = answerCanvasQuestion(model(), config, "과제 제출 여부", source, { true }, now)
        val answer = (partial as ApiResult.Success).data.answer
        assertTrue(answer.contains("두번째과목 · Assignments · Could not verify current data"))
        assertFalse(requests.single().toString().contains("두번째과목 · Assignments (0개)"))
        requests.clear()
        var approved = true
        val revoked = object : Fixture() {
            override suspend fun assignments(course: Course, since: Instant): ApiResult<List<CanvasAssignmentFact>> {
                if (course == beta) approved = false
                return super.assignments(course, since)
            }
        }
        assertEquals(ApiErrorCode.CANCELLED, (answerCanvasQuestion(model(), config, "과제 제출", revoked, { approved }, now) as ApiResult.Failure).code)
        assertTrue(requests.isEmpty())
    }

    @Test fun authorizationFailureAfterOneCourseAbortsAllTransfers() = runBlocking {
        val expired = object : Fixture() {
            override suspend fun assignments(course: Course, since: Instant): ApiResult<List<CanvasAssignmentFact>> =
                if (course == beta) ApiResult.Failure(ApiErrorCode.UNAUTHENTICATED, false) else super.assignments(course, since)
        }
        assertEquals(ApiErrorCode.UNAUTHENTICATED, (answerCanvasQuestion(model(), config, "과제 제출", expired, { true }, now) as ApiResult.Failure).code)
        assertTrue(requests.isEmpty())
    }

    @Test fun namedDisabledCourseDoesNotFallThroughToOtherEnabledCourses() = runBlocking {
        val source = object : Fixture() {
            override suspend fun courses(since: Instant) = ApiResult.Success(listOf(alpha.copy(syncEnabled = false), beta))
        }
        val result = answerCanvasQuestion(model(), config, "합성과목의 과제 제출", source, { true }, now)
        assertTrue((result as ApiResult.Success).data.answer.contains("Courses with sync turned off"))
        assertTrue(calls.isEmpty())
        assertTrue(requests.isEmpty())
    }

    @Test fun inventoryQuestionsSendNamesWithoutDownloadingOrOfferingTools() = runBlocking {
        for (question in listOf("합성과목 PDF가 있나요?", "합성과목 PDF 몇 개야?", "합성과목에 어떤 파일이 있니?")) {
            answerCanvasQuestion(model(), config, question, Fixture(), { true }, now)
            assertFalse(requests.last().has("tools"))
            assertTrue(requests.last().toString().contains("Calendar.pdf"))
        }
        assertTrue(opened.isEmpty())
    }

    @Test fun materialListAndVideoDeadlineAvoidUnrelatedFacets() {
        assertFalse(CanvasQuestionPlan.from("강의 자료 PDF 목록").videos)
        assertFalse(CanvasQuestionPlan.from("강의 자료 PDF 목록").readPdfs)
        assertFalse(CanvasQuestionPlan.from("영상 마감").tasks)
    }
}
