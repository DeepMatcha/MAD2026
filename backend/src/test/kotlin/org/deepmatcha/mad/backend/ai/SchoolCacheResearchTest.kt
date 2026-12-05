package org.deepmatcha.mad.backend.ai

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.LocalDate
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.deepmatcha.mad.contract.*
import org.deepmatcha.mad.demo.DemoMadDependencies
import org.junit.Assert.*
import org.junit.Test

class SchoolCacheResearchTest {
    private val config = PersonalServerConfig("https://model.example.test/v1", "fixture", "")
    private val source = SourceRef(Provider.SCHOOL, "synthetic-id", "https://example.test/private?key=local-only", null)

    @Test fun namedCourseOutsideFirstBatchSuppliesNoticeAndReadableCitation() = runBlocking {
        val target = course("Zeta Robotics")
        val otherCourses = (1..45).map { course("Course " + it) }
        val resources = listOf(
            Resource("notice", target.id, ResourceKind.NOTICE, "Workshop", "Meet at 10:00.", source, null),
            Resource("file", target.id, ResourceKind.FILE, "Handout", "Different file contents", source, null),
            Resource("other", "inactive-account", ResourceKind.NOTICE, "Unrelated", "Secret from other cache", source, null)
        )
        val repository = repository(otherCourses + target, resources = resources)
        val observations = mutableListOf<String>()
        val model = PersonalServerClient { _, _, request ->
            val messages = JsonParser.parseString(request).asJsonObject.getAsJsonArray("messages")
            observations += messages.last().asJsonObject["content"].asString
            when (observations.size) {
                1 -> toolCall()
                else -> answer("Meet at 10:00. /documents/1 https://hallucinated.example/reference")
            }
        }
        val result = (runSchoolResearch(model, config, "Zeta Robotics Workshop 공지", repository) as ApiResult.Success).data
        assertEquals(listOf("Zeta Robotics · 공지 · Workshop"), result.sources)
        assertTrue(result.answer.contains(result.sources.single()))
        assertFalse(result.answer.contains("https://"))
        assertFalse(result.answer.contains("/documents/"))
        assertTrue(observations.first().contains("Handout"))
        assertFalse(observations.first().contains("Meet at 10:00."))
        assertTrue(observations.last().contains("Meet at 10:00."))
        assertFalse(observations.joinToString().contains("local-only"))
        assertFalse(observations.joinToString().contains("Secret from other cache"))
        assertFalse(observations.joinToString().contains("Different file contents"))
    }

    @Test fun assignmentEvidenceIncludesDeadlineAndOmitsHiddenDuplicateAndForeignItems() = runBlocking {
        val course = course("Methods")
        val task = Assignment("work", course.id, "Paper", "Discuss an example.", null, "Canvas", null, null,
            KstMoment(LocalDate.of(2027, 1, 15), null), false, true, false, source)
        val duplicate = Resource(task.id, course.id, ResourceKind.ASSIGNMENT, "Duplicate", "Do not send", source, null)
        val repository = repository(listOf(course), listOf(task, task.copy(id = "hidden", title = "Hidden", hidden = true),
            task.copy(id = "foreign", courseId = "unknown", title = "Foreign")), listOf(duplicate))
        val sent = mutableListOf<String>()
        val model = PersonalServerClient { _, _, request ->
            sent += requireNotNull(request)
            if (sent.size == 1) toolCall() else answer("January 15")
        }
        val result = (runSchoolResearch(model, config, "Paper due date", repository) as ApiResult.Success).data
        assertEquals(listOf("Methods · 과제 · Paper"), result.sources)
        assertTrue(sent.last().contains("2027-01-15"))
        assertTrue(sent.last().contains("Canvas"))
        assertTrue(sent.last().contains("완료: 예"))
        for (unexpected in listOf("Duplicate", "Hidden", "Foreign", "local-only")) {
            assertFalse(sent.last().contains(unexpected))
        }
    }

    @Test fun noticeLeadsFromCrowdedIndexToOnlyItsAllowedCoursePdf() = runBlocking {
        val target = course("Design").copy(id = "local:target", source = source.copy(externalId = "410041"))
        val other = course("Other").copy(id = "local:other", source = source.copy(externalId = "420042"))
        val ref = SchoolDocumentRef("pdf:${target.id}:610061", target.id, "Handbook", ResourceKind.FILE)
        val notice = Resource("private-notice-id", target.id, ResourceKind.NOTICE, "Workshop", """
            준비 사항은 <a data-api-endpoint="/api/v1/courses/410041/files/610061?verifier=fixture-only">첨부 안내서</a> 참조.
            <a href="/courses/420042/files/620062">/courses/420042/files/620062</a>
        """.trimIndent(), source, null, attachments = listOf("630063", "640064", "650065", "660066").map {
            SchoolFileLink(it, "Unverified attachment name", "application/pdf")
        })
        val noise = (1..30).map { notice.copy(id = "r$it", title = "Other notice $it", contentText = "Other text", attachments = null) }
        val catalog = listOf(ref,
            ref.copy(id = "pdf:${target.id}:620062", title = "File linked via foreign course"),
            ref.copy(id = "pdf:${other.id}:630063", title = "Wrong prefix"),
            ref.copy(id = "pdf:${target.id}:640064", courseId = other.id, title = "Wrong owner"),
            ref.copy(id = "pdf:${target.id}:650065", kind = ResourceKind.NOTICE, title = "Not a PDF"),
            ref.copy(id = "pdf:${target.id}:670067", title = "Not linked"))
        val listed = mutableListOf<String>()
        val read = mutableListOf<String>()
        val repository = repository(listOf(target, other), resources = noise + notice, list = {
            listed += it
            ApiResult.Success(catalog)
        }, read = {
            read += it
            ApiResult.Success((1..6).map { DocumentSection(it, "Cover material. ".repeat(65)) } + listOf(
                DocumentSection(7, "기한: 4월 19일. 조건: 2인 팀.\nhttps://example.test/private?key=local-only"),
                DocumentSection(8, "서명한 동의서도 첨부. /courses/410041/files/610061 " + "Appendix. ".repeat(80))))
        })
        val requests = mutableListOf<String>()
        val model = PersonalServerClient { _, _, request ->
            requests += requireNotNull(request)
            val page = observation(request)
            when (requests.size) {
                1 -> {
                    assertTrue(listed.isEmpty())
                    assertEquals(24, page.getAsJsonArray("links").size())
                    assertFalse(request.contains("Handbook"))
                    open(page, "Design · 공지 · Workshop")
                }
                2 -> {
                    assertEquals(listOf(target.id), listed)
                    assertTrue(read.isEmpty())
                    assertEquals(1, page.getAsJsonArray("links").size())
                    assertFalse(request.contains("4월 19일"))
                    toolCall(page.getAsJsonArray("links").single().asJsonObject["linkId"].asString)
                }
                3 -> {
                    assertEquals(listOf(ref.id), read)
                    val text = page["text"].asString
                    assertTrue(text.contains("Handbook"))
                    assertTrue(text.contains("PDF 7쪽\n기한: 4월 19일. 조건: 2인 팀."))
                    assertFalse(request.contains("서명한 동의서"))
                    val range = page.getAsJsonArray("links").single { it.asJsonObject["label"].asString.contains("8쪽") }
                    toolCall(range.asJsonObject["linkId"].asString)
                }
                4 -> {
                    assertEquals(listOf(ref.id), read)
                    assertTrue(page.getAsJsonArray("links").isEmpty)
                    assertTrue(page["text"].asString.contains("PDF 8쪽\n서명한 동의서도 첨부."))
                    answer("PDF 8쪽 · 서명한 동의서도 첨부. " + page["path"].asString)
                }
                else -> error("Unexpected extra model call")
            }
        }
        val result = (runSchoolResearch(model, config, "Design Workshop 기한 조건", repository) as ApiResult.Success).data
        val pdfLabel = "Design · 첨부 PDF · Handbook"
        assertEquals(listOf("Design · 공지 · Workshop", pdfLabel), result.sources)
        assertEquals("PDF 8쪽 · 서명한 동의서도 첨부. $pdfLabel", result.answer.lineSequence().first())
        for (privateValue in listOf("private-notice-id", target.id, other.id, "410041", "420042", "610061", "620062",
            "example.test/private", "local-only", "fixture-only", "Unverified attachment name")) {
            assertFalse(privateValue, requests.any { it.contains(privateValue) })
        }
    }

    @Test fun distinctPdfsWithTheSameTitleBothSupplyEvidence() = runBlocking {
        val course = course("Design").copy(source = source.copy(externalId = "41"))
        val fileIds = listOf("810081", "820082")
        val refs = fileIds.map { SchoolDocumentRef("pdf:${course.id}:$it", course.id, "Handbook", ResourceKind.FILE) }
        val notice = Resource("notice", course.id, ResourceKind.NOTICE, "Workshop", "Read both handbooks.", source, null,
            attachments = fileIds.map { SchoolFileLink(it, "Handbook", "application/pdf") })
        val evidence = listOf("Bring a sketch.", "Bring a ruler.")
        val repository = repository(listOf(course), resources = listOf(notice), list = { ApiResult.Success(refs) },
            read = { id -> ApiResult.Success(listOf(DocumentSection(1, evidence[refs.indexOfFirst { it.id == id }]))) })
        val pdfLabel = "Design · 첨부 PDF · Handbook"
        lateinit var secondLink: String
        lateinit var firstPath: String
        var step = 0
        val model = PersonalServerClient { _, _, request ->
            val page = observation(requireNotNull(request))
            assertTrue(fileIds.none { request.contains(it) })
            when (++step) {
                1 -> open(page, "Design · 공지 · Workshop")
                2 -> {
                    val links = page.getAsJsonArray("links").map { it.asJsonObject }
                    assertEquals(listOf(pdfLabel, pdfLabel), links.map { it["label"].asString })
                    secondLink = links[1]["linkId"].asString
                    toolCall(links[0]["linkId"].asString)
                }
                3 -> {
                    assertTrue(page["text"].asString.contains(evidence[0]))
                    firstPath = page["path"].asString
                    toolCall(secondLink)
                }
                4 -> {
                    assertTrue(page["text"].asString.contains(evidence[1]))
                    answer("${evidence[0]} $firstPath ${evidence[1]} ${page["path"].asString}")
                }
                else -> error("Unexpected extra model call")
            }
        }
        val result = (runSchoolResearch(model, config, "Design Workshop", repository) as ApiResult.Success).data
        assertEquals(listOf("Design · 공지 · Workshop", pdfLabel, pdfLabel), result.sources)
        assertEquals("${evidence[0]} $pdfLabel ${evidence[1]} $pdfLabel", result.answer)
    }

    @Test fun assignmentAttachmentFailuresAreReportedWithoutCitingUnreadPdfOrSendingDiagnostics() = runBlocking {
        val course = course("Methods")
        val task = Assignment("work", course.id, "Paper", "See attachment.", null, null, null, null, null, false, false, false, source)
        val duplicate = Resource(task.id, course.id, ResourceKind.ASSIGNMENT, "Duplicate", "Do not send", source, null,
            listOf(SchoolFileLink("710071", null, null)))
        val ref = SchoolDocumentRef("pdf:${course.id}:710071", course.id, "Rubric", ResourceKind.FILE)
        val denied = ApiResult.Failure(ApiErrorCode.FORBIDDEN, false, "private-transport-diagnostic")
        val invalid = ApiResult.Failure(ApiErrorCode.PARSE_FAILED, false, "private-extractor-diagnostic")
        for (readResult in listOf(denied, invalid, ApiResult.Success(listOf(DocumentSection(3, "   "))))) {
            val repository = repository(listOf(course), listOf(task), listOf(duplicate), list = { ApiResult.Success(listOf(ref)) },
                read = { assertEquals(ref.id, it); readResult })
            var calls = 0
            val model = PersonalServerClient { _, _, request ->
                val page = observation(requireNotNull(request))
                for (privateValue in listOf("Duplicate", "Do not send", "710071", "diagnostic"))
                    assertFalse(request.contains(privateValue))
                when (++calls) {
                    1 -> {
                        assertEquals(1, page.getAsJsonArray("links").size())
                        open(page, "Methods · 과제 · Paper")
                    }
                    2 -> {
                        assertTrue(page["text"].asString.contains("See attachment."))
                        open(page, "Methods · 첨부 PDF · Rubric")
                    }
                    3 -> {
                        assertTrue(page["error"].asString.contains("미확인"))
                        answer("확인된 기한 없음")
                    }
                    else -> error("Unexpected extra model call")
                }
            }
            val result = (runSchoolResearch(model, config, "Paper 기한", repository) as ApiResult.Success).data
            assertEquals(listOf("Methods · 과제 · Paper"), result.sources)
            assertTrue(result.answer.contains("Rubric"))
            assertTrue(result.answer.contains("미확인"))
            assertFalse(result.answer.contains("diagnostic"))
        }
    }

    @Test fun missingCatalogEntriesWarnOnlyForConfirmedPdfsAndKeepAllowedLinks() = runBlocking {
        val course = course("Methods")
        val files = listOf(SchoolFileLink("71", "Guide", "application/pdf"), SchoolFileLink("72", "Rules.PDF", null),
            SchoolFileLink("73", "Supplement", null))
        val notice = Resource("notice", course.id, ResourceKind.NOTICE, "Workshop", "Bring notes.", source, null, files)
        for (allowedCount in 0..2) {
            val catalog = files.take(allowedCount).map {
                SchoolDocumentRef("pdf:${course.id}:${it.id}", course.id, it.name!!, ResourceKind.FILE)
            }
            val repository = repository(listOf(course), resources = listOf(notice), list = { ApiResult.Success(catalog) })
            var calls = 0
            val model = PersonalServerClient { _, _, request ->
                val page = observation(requireNotNull(request))
                if (++calls == 1) open(page, "Methods · 공지 · Workshop") else {
                    assertEquals(catalog.map { "Methods · 첨부 PDF · ${it.title}" },
                        page.getAsJsonArray("links").map { it.asJsonObject["label"].asString })
                    assertEquals(allowedCount < 2, page["text"].asString.contains("미확인"))
                    answer("Bring notes.")
                }
            }
            val result = (runSchoolResearch(model, config, "Workshop", repository) as ApiResult.Success).data
            assertEquals(allowedCount < 2, result.answer.contains("Methods · 공지 · Workshop: 첨부 자료 미확인"))
        }
    }

    @Test fun catalogFailureKeepsNoticeReadableWithoutOfferingAttachment() = runBlocking {
        val course = course("Methods")
        val notice = Resource("notice", course.id, ResourceKind.NOTICE, "Workshop", "Bring a notebook.", source, null,
            listOf(SchoolFileLink("720072", "Guide.pdf", "application/pdf")))
        val repository = repository(listOf(course), resources = listOf(notice), list = {
            ApiResult.Failure(ApiErrorCode.FORBIDDEN, false, "private-list-diagnostic")
        })
        var calls = 0
        val model = PersonalServerClient { _, _, request ->
            val page = observation(requireNotNull(request))
            if (++calls == 1) open(page, "Methods · 공지 · Workshop") else {
                assertTrue(page.getAsJsonArray("links").isEmpty)
                assertTrue(page["text"].asString.contains("Bring a notebook."))
                assertTrue(page["text"].asString.contains("미확인"))
                assertFalse(request.contains("private-list-diagnostic"))
                answer("Bring a notebook.")
            }
        }
        val result = (runSchoolResearch(model, config, "Workshop", repository) as ApiResult.Success).data
        assertEquals(listOf("Methods · 공지 · Workshop"), result.sources)
        assertTrue(result.answer.contains("미확인"))
        assertFalse(result.answer.contains("private-list-diagnostic"))
    }

    @Test fun emptyCacheDoesNotContactModelAndUnopenedSourcesCannotSupportAnAnswer() = runBlocking {
        val course = course("Methods")
        val model = PersonalServerClient { _, _, _ -> error("empty cache contacted model") }
        val empty = runSchoolResearch(model, config, "Any test?", repository(listOf(course)))
        assertEquals("school_cache_empty", (empty as ApiResult.Failure).detail)

        val notice = Resource("notice", course.id, ResourceKind.NOTICE, "Notice", "Text.", source, null)
        val answerOnly = PersonalServerClient { _, _, _ -> answer("Ungrounded answer") }
        val noEvidence = runSchoolResearch(answerOnly, config, "Any test?", repository(listOf(course), resources = listOf(notice)))
        assertEquals("school_research_no_evidence", (noEvidence as ApiResult.Failure).detail)
    }

    private fun course(name: String) = Course(name, name, source, true, SyncStatus(SyncState.IDLE, null, null, null))

    private fun repository(courses: List<Course>, assignments: List<Assignment> = emptyList(), resources: List<Resource> = emptyList(),
        list: (String) -> ApiResult<List<SchoolDocumentRef>> = { error("Unexpected document listing") },
        read: (String) -> ApiResult<List<DocumentSection>> = { error("Unexpected document read") }) =
        object : SchoolRepository by DemoMadDependencies.create().school {
            override fun observeCourses() = flowOf(courses)
            override fun observeAssignments(courseId: String?, includeCompleted: Boolean, includeHidden: Boolean) =
                flowOf(assignments)
            override fun observeResources(courseId: String, kinds: Set<ResourceKind>?) =
                flowOf(resources.filter { it.courseId == courseId })
            override suspend fun listDocuments(courseId: String) = list(courseId)
            override suspend fun readDocument(id: String) = read(id)
        }

    private fun observation(request: String): JsonObject {
        val content = JsonParser.parseString(request).asJsonObject.getAsJsonArray("messages").last().asJsonObject["content"].asString
        return JsonParser.parseString(content.substringAfter("Starting page observation:\n")).asJsonObject
    }

    private fun open(page: JsonObject, label: String) = toolCall(page.getAsJsonArray("links")
        .single { it.asJsonObject["label"].asString == label }.asJsonObject["linkId"].asString)

    private fun toolCall(linkId: String = "L1") = response("""{"finish_reason":"tool_calls","message":{"content":null,"tool_calls":[
        {"id":"1","type":"function","function":{"name":"open_link","arguments":"{\"linkId\":\"$linkId\"}"}}]}}""")
    private fun answer(text: String) = response("""{"finish_reason":"stop","message":{"content":"$text"}}""")
    private fun response(choice: String) = ApiResult.Success(PersonalServerResponse(200, """{"choices":[$choice]}"""))
}
