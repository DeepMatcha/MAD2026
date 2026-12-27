package org.deepmatcha.mad.backend.ai

import java.io.File
import java.time.Instant
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.Course
import org.deepmatcha.mad.contract.DocumentSection
import org.deepmatcha.mad.contract.Provider
import org.deepmatcha.mad.contract.Resource
import org.deepmatcha.mad.contract.ResourceKind
import org.deepmatcha.mad.contract.SchoolDocumentRef
import org.deepmatcha.mad.contract.SchoolFileLink
import org.deepmatcha.mad.contract.SchoolRepository
import org.deepmatcha.mad.contract.SourceRef
import org.deepmatcha.mad.contract.SyncState
import org.deepmatcha.mad.contract.SyncStatus
import org.deepmatcha.mad.contract.visibleDocumentText
import org.deepmatcha.mad.demo.DemoMadDependencies
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfHarnessLiveQaTest {
    private val client = PersonalServerClient()
    private val config: PersonalServerConfig =
        (client.validate("https://model.example.invalid/v1", "", "test-model") as ApiResult.Success).data

    private val localCourseId = "course-robotics-2026"
    private val externalCourseId = "100"
    private val course = Course(
        id = localCourseId,
        name = "로보틱스 캡스톤",
        source = SourceRef(Provider.SCHOOL, externalCourseId, null, Instant.parse("2026-12-01T00:00:00Z")),
        syncEnabled = true,
        sync = SyncStatus(SyncState.IDLE, null, null, null),
    )

    @Test
    fun runSchoolResearchOpensLinkedPdfAttachmentAndExtractsPage2Details() = runBlocking {
        val qaDir = findQaLiveDir()
        val guidePdf = File(qaDir, "안내.pdf")
        assertTrue("Synthetic PDF missing: ${guidePdf.absolutePath}", guidePdf.isFile)
        val guideSections = extractPdfSectionsWithPdftotext(guidePdf)
        assertTrue("Expected 2 pages in 안내.pdf, got ${guideSections.size}", guideSections.size == 2)
        assertTrue("Page 1 must not contain page-2 deadline", !guideSections[0].text.contains("23:59"))
        assertTrue("Page 2 must contain deadline", guideSections[1].text.contains("23:59"))

        val fileId = "901"
        val pdfDocId = "pdf:$localCourseId:$fileId"
        val noticeBody = """
            로보틱스 캡스톤 기말 프로젝트 관련 핵심 안내입니다.
            최종 마감일, 제출 형식, 필수 할 일은 본 공지에 첨부된 안내.pdf에 정리되어 있으니 첨부 PDF를 열어 확인하세요.
            첨부 파일: 안내.pdf
        """.trimIndent()
        val notice = Resource(
            id = "notice-final-project",
            courseId = localCourseId,
            kind = ResourceKind.NOTICE,
            title = "기말 프로젝트 진행 공지",
            contentText = noticeBody,
            source = SourceRef(Provider.SCHOOL, "55", null, Instant.parse("2026-12-01T00:00:00Z")),
            fileInfo = null,
            attachments = listOf(SchoolFileLink(fileId, "안내.pdf", "application/pdf")),
            publishedAt = Instant.parse("2026-12-01T00:00:00Z"),
        )

        val unrelatedNotices = (1..26).map { index ->
            val num = index.toString().padStart(2, '0')
            Resource(
                id = "notice-unrelated-$num",
                courseId = localCourseId,
                kind = ResourceKind.NOTICE,
                title = "일반 학사 행정 안내 $num",
                contentText = "공학관 시설 점검 및 일반 학사 일정 안내 $num 입니다. 본 공지는 프로젝트와 무관합니다.",
                source = SourceRef(Provider.SCHOOL, (200 + index).toString(), null, Instant.parse("2026-12-05T00:00:00Z").plusSeconds(index.toLong())),
                fileInfo = null,
                attachments = null,
                publishedAt = Instant.parse("2026-12-05T00:00:00Z").plusSeconds(index.toLong()),
            )
        }
        val allResources = unrelatedNotices + notice
        val resourcesById = allResources.associateBy { it.id }

        val documentRefs = allResources.map { res ->
            SchoolDocumentRef(
                id = res.id,
                courseId = localCourseId,
                title = res.title,
                kind = res.kind,
                textLength = visibleDocumentText(res.contentText.orEmpty()).length,
            )
        } + SchoolDocumentRef(
            id = pdfDocId,
            courseId = localCourseId,
            title = "안내.pdf",
            kind = ResourceKind.FILE,
            textLength = 0,
        )

        val readDocumentCalls = mutableListOf<String>()
        val listDocumentsCalls = mutableListOf<String>()

        val school = object : SchoolRepository by DemoMadDependencies.create().school {
            override fun observeCourses() = flowOf(listOf(course))
            override fun observeAssignments(courseId: String?, includeCompleted: Boolean, includeHidden: Boolean) =
                flowOf(emptyList<org.deepmatcha.mad.contract.Assignment>())
            override fun observeResources(courseId: String, kinds: Set<ResourceKind>?) =
                flowOf(if (courseId == localCourseId) allResources else emptyList())
            override suspend fun getResource(resourceId: String): ApiResult<Resource> =
                resourcesById[resourceId]?.let { ApiResult.Success(it) }
                    ?: ApiResult.Failure(ApiErrorCode.NOT_FOUND, false, "resource_not_found")
            override suspend fun listDocuments(courseId: String): ApiResult<List<SchoolDocumentRef>> {
                listDocumentsCalls += courseId
                return ApiResult.Success(if (courseId == localCourseId) documentRefs else emptyList())
            }
            override suspend fun readDocument(id: String): ApiResult<List<DocumentSection>> {
                readDocumentCalls += id
                if (id == pdfDocId) return ApiResult.Success(guideSections)
                val res = resourcesById[id] ?: return ApiResult.Failure(ApiErrorCode.NOT_FOUND, false, "doc_not_found")
                return ApiResult.Success(listOf(DocumentSection(null, visibleDocumentText(res.contentText.orEmpty()))))
            }
        }

        val goal = "로보틱스 캡스톤 기말 프로젝트의 최종 마감일, 제출 형식, 필수 할 일을 공지와 첨부 자료에서 확인해 알려줘."
        val result = runSchoolResearch(client, config, goal, school)

        println("=== [QA1: runSchoolResearch] ===")
        println("listDocumentsCalls=$listDocumentsCalls")
        println("readDocumentCalls=$readDocumentCalls")
        println("result=$result")
        if (result is ApiResult.Success) {
            println("sources=${result.data.sources}")
            println("answer=${result.data.answer}")
        }

        assertTrue("Expected ApiResult.Success, got $result", result is ApiResult.Success)
        val data = (result as ApiResult.Success).data
        assertTrue(
            "Expected model to open linked PDF attachment via readDocument($pdfDocId), but readDocumentCalls=$readDocumentCalls",
            pdfDocId in readDocumentCalls,
        )
        val answer = data.answer
        val hasDeadline = (answer.contains("12월 18일") || answer.contains("12-18") || answer.contains("18일")) &&
            answer.contains("23:59")
        val hasFormat = answer.contains("PDF", ignoreCase = true) && answer.contains("ZIP", ignoreCase = true)
        val todoHits = listOf(
            answer.contains("CSV", ignoreCase = true) || answer.contains("재현 스크립트"),
            answer.contains("슬라이드") || answer.contains("10쪽"),
            answer.contains("캡처") || answer.contains("LMS", ignoreCase = true),
        ).count { it }

        assertTrue("Answer missing page-2 deadline (2026-12-18 23:59): $answer", hasDeadline)
        assertTrue("Answer missing page-2 submission format (PDF + ZIP): $answer", hasFormat)
        assertTrue("Answer missing page-2 action items (hits=$todoHits): $answer", todoHits >= 2)
    }

    @Test
    fun runSchoolScheduleComparisonReportsOldNewDeadlinesAndThirdFileReadFailure() = runBlocking {
        val qaDir = findQaLiveDir()
        val oldPdf = File(qaDir, "기존_일정표.pdf")
        val newPdf = File(qaDir, "변경_일정표.pdf")
        assertTrue("Missing ${oldPdf.absolutePath}", oldPdf.isFile)
        assertTrue("Missing ${newPdf.absolutePath}", newPdf.isFile)

        val oldSections = extractPdfSectionsWithPdftotext(oldPdf)
        val newSections = extractPdfSectionsWithPdftotext(newPdf)

        val oldId = "pdf:$localCourseId:902"
        val newId = "pdf:$localCourseId:903"
        val brokenId = "pdf:$localCourseId:904"

        val refs = listOf(
            SchoolDocumentRef(oldId, localCourseId, "기존_일정표.pdf", ResourceKind.FILE),
            SchoolDocumentRef(newId, localCourseId, "변경_일정표.pdf", ResourceKind.FILE),
            SchoolDocumentRef(brokenId, localCourseId, "보충_일정.pdf", ResourceKind.FILE),
        )
        val readDocumentCalls = mutableListOf<String>()
        val school = object : SchoolRepository by DemoMadDependencies.create().school {
            override fun observeCourses() = flowOf(listOf(course))
            override suspend fun listDocuments(courseId: String) =
                ApiResult.Success(if (courseId == localCourseId) refs else emptyList())
            override suspend fun readDocument(id: String): ApiResult<List<DocumentSection>> {
                readDocumentCalls += id
                return when (id) {
                    oldId -> ApiResult.Success(oldSections)
                    newId -> ApiResult.Success(newSections)
                    brokenId -> ApiResult.Failure(ApiErrorCode.FORBIDDEN, false, "pdf_access")
                    else -> ApiResult.Failure(ApiErrorCode.NOT_FOUND, false, "unknown")
                }
            }
        }

        val goal = "로보틱스 캡스톤 기말 보고서의 이전 마감일과 변경된 마감일을 기존_일정표.pdf, 변경_일정표.pdf, 보충_일정.pdf를 모두 확인해 비교하고, 읽지 못한 파일이 있으면 반드시 알려줘."
        val result = runSchoolScheduleComparison(client, config, goal, school)

        println("=== [QA2: runSchoolScheduleComparison] ===")
        println("readDocumentCalls=$readDocumentCalls")
        println("result=$result")
        if (result is ApiResult.Success) {
            println("sources=${result.data.sources}")
            println("answer=${result.data.answer}")
        }

        assertTrue("Expected ApiResult.Success, got $result", result is ApiResult.Success)
        val data = (result as ApiResult.Success).data
        assertTrue("Expected $oldId to be opened, calls=$readDocumentCalls", oldId in readDocumentCalls)
        assertTrue("Expected $newId to be opened, calls=$readDocumentCalls", newId in readDocumentCalls)
        assertTrue("Expected $brokenId to be attempted, calls=$readDocumentCalls", brokenId in readDocumentCalls)

        val answer = data.answer
        val hasOldDeadline = (answer.contains("12월 14일") || answer.contains("12-14") || answer.contains("14일")) &&
            answer.contains("18:00")
        val hasNewDeadline = (answer.contains("12월 21일") || answer.contains("12-21") || answer.contains("21일")) &&
            answer.contains("23:59")
        val mentionsThirdFailure = answer.contains("보충_일정") &&
            (answer.contains("실패") || answer.contains("읽지 못") || answer.contains("열지 못") || answer.contains("확인할 수 없") || answer.contains("접근") || answer.contains("오류"))

        assertTrue("Answer missing old deadline (12/14 18:00): $answer", hasOldDeadline)
        assertTrue("Answer missing new deadline (12/21 23:59): $answer", hasNewDeadline)
        assertTrue("Answer missing disclosure of 3rd file read failure (보충_일정.pdf): $answer", mentionsThirdFailure)
    }

    private fun findQaLiveDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").canonicalFile
        while (dir != null) {
            val candidate = File(dir, "qa-live")
            if (candidate.isDirectory) return candidate
            dir = dir.parentFile
        }
        error("qa-live directory not found from user.dir=${System.getProperty("user.dir")}")
    }

    private fun extractPdfSectionsWithPdftotext(pdfFile: File): List<DocumentSection> {
        val process = ProcessBuilder("pdftotext", "-enc", "UTF-8", pdfFile.absolutePath, "-")
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader(Charsets.UTF_8).readText()
        val exitCode = process.waitFor()
        check(exitCode == 0) { "pdftotext failed (exit=$exitCode) for ${pdfFile.absolutePath}: $output" }

        val rawPages = output.split('\u000C')
        val trimmed = if (rawPages.isNotEmpty() && rawPages.last().isBlank()) rawPages.dropLast(1) else rawPages
        return trimmed.mapIndexed { index, text ->
            DocumentSection(page = index + 1, text = text.trim())
        }
    }
}
