package org.deepmatcha.mad.backend.ai

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.deepmatcha.mad.contract.*
import org.deepmatcha.mad.demo.DemoMadDependencies
import org.junit.Assert.*
import org.junit.Test

class SchoolScheduleComparisonTest {
    private val config = PersonalServerConfig("https://example.test/v1", "model", "")
    private val course = Course("course-key", "Robotics", SourceRef(Provider.SCHOOL, "record", null, null),
        true, SyncStatus(SyncState.IDLE, null, null, null))
    private val change = SchoolDocumentRef("notice-private-id", course.id, "Exam change", ResourceKind.NOTICE)
    private val original = "Final exam: December 8 at 09:00."
    private val revised = "Exam moved to December 9 at 11:00."

    @Test fun agentChoosesLinkedAndLocalDocumentsAndReturnsVerifiedQuotesWithPageNumbers() = runBlocking {
        val opened = mutableListOf<String>()
        val catalog = object : SchoolRepository by DemoMadDependencies.create().school {
            override fun observeCourses() = flowOf(listOf(course))
            override suspend fun listDocuments(courseId: String) = ApiResult.Success(listOf(change,
                SchoolDocumentRef("unrelated", course.id, "Unrelated", ResourceKind.NOTICE),
                SchoolDocumentRef("foreign", "another-account", "Other student", ResourceKind.FILE)))
            override suspend fun readDocument(id: String): ApiResult<List<DocumentSection>> {
                opened += id
                assertEquals(change.id, id)
                return ApiResult.Success(listOf(DocumentSection(null, "$revised https://example.test/file?secret=never-forward")))
            }
        }
        val pdf = ComparisonPdf("Syllabus") {
            opened += "pdf"
            ApiResult.Success((1..12).map { page ->
                DocumentSection(page, if (page == 12) original else "Background material ".repeat(40))
            })
        }
        val sent = mutableListOf<String>()
        val model = PersonalServerClient { _, _, body ->
            sent += requireNotNull(body)
            val messages = JsonParser.parseString(body).asJsonObject.getAsJsonArray("messages")
            if (sent.size == 1) {
                assertTrue(opened.isEmpty())
                assertTrue(body.contains("Exam change"))
                assertTrue(body.contains("Syllabus"))
                assertFalse(body.contains(original))
                assertFalse(body.contains("Other student"))
                calls("L1", "L2")
            } else {
                val excerpts = messages.filter { it.asJsonObject["role"].asString == "tool" }
                    .map { JsonParser.parseString(it.asJsonObject["content"].asString).asJsonObject["text"].asString }
                val id = Regex("""\[(D1-\d+)] PDF 12쪽""").find(excerpts.first())!!.groupValues[1]
                assertTrue(excerpts.first().contains(original))
                answer("공지 기준 시험은 12월 9일 11시입니다.", id to original, "D2-1" to revised.replaceFirstChar { it.lowercase() })
            }
        }
        val result = runSchoolScheduleComparison(model, config, "Exam change 비교", catalog, listOf(pdf)) as ApiResult.Success
        assertEquals(listOf("pdf", change.id), opened)
        assertEquals("공지 기준 시험은 12월 9일 11시입니다.", result.data.answer)
        assertEquals(2, result.data.sources.size)
        assertTrue(result.data.sources.first().contains("12쪽"))
        assertTrue(result.data.sources.last().contains(revised))
        assertFalse(sent.joinToString().contains("never-forward"))
        assertFalse(sent.joinToString().contains(change.id))
    }

    @Test fun invitingACorrectionCanRecoverWhenTheModelInitiallySkipsReading() = runBlocking {
        var attempts = 0
        val docs = listOf(pdf("Original", original), pdf("Update", revised))
        val model = PersonalServerClient { _, _, _ -> when (++attempts) {
            1 -> answer("Unverified")
            2 -> calls("L1", "L2")
            else -> answer("변경되었습니다.", "[D1-1]" to original, "D2-1" to revised)
        } }
        val result = runSchoolScheduleComparison(model, config, "일정 비교", null, docs) as ApiResult.Success
        assertEquals(2, result.data.sources.size)
        assertEquals(3, attempts)
    }

    @Test fun twoCitationsFromOneDocumentOrAFabricatedQuoteDoNotCount() = runBlocking {
        val docs = listOf(pdf("A", original), pdf("B", revised))
        for (incorrect in listOf("D1-1" to original, "D2-1" to "Exam moved to January 1.")) {
            var attempts = 0
            val model = PersonalServerClient { _, _, _ ->
                if (++attempts == 1) calls("L1", "L2")
                else answer("Conflicting evidence", "D1-1" to original, incorrect)
            }

            val result = runSchoolScheduleComparison(model, config, "Check", null, docs) as ApiResult.Failure
            assertEquals("school_compare_no_evidence", result.detail)
            assertEquals(3, attempts)
        }
    }

    @Test fun trailingNoteOutsideJsonFenceDoesNotDiscardVerifiedComparison() = runBlocking {
        val docs = listOf(pdf("Original", original), pdf("Update", revised), ComparisonPdf("Locked") {
            ApiResult.Failure(ApiErrorCode.FORBIDDEN, false)
        })
        val citations = listOf(cite("D1-1", original, "previous"), cite("D2-1", revised, "new"))
        var attempts = 0
        val model = PersonalServerClient { _, _, _ ->
            when (++attempts) {
                1 -> calls("L1", "L2", "L3")
                else -> reply("stop", JsonObject().apply {
                    addProperty("content", "```json\n" +
                        """{"answer":"변경되었습니다.","deadline_status":"changed","evidence":$citations}""" +
                        "\n```\n모델의 추가 설명")
                })
            }
        }
        val result = runSchoolScheduleComparison(model, config, "일정 비교", null, docs) as ApiResult.Success
        assertEquals(2, attempts)
        assertEquals(2, result.data.sources.size)
        assertTrue(result.data.answer.contains("읽지 못한 자료: 선택한 PDF · Locked"))
        assertFalse(result.data.answer.contains("모델의 추가 설명"))
    }

    @Test fun trailingNoteCannotRepairAFabricatedQuoteInsideTheFence() = runBlocking {
        val docs = listOf(pdf("Original", original), pdf("Update", revised))
        val citations = listOf(cite("D1-1", original), cite("D2-1", "Exam moved to January 1."))
        var attempts = 0
        val model = PersonalServerClient { _, _, _ ->
            if (++attempts == 1) calls("L1", "L2") else reply("stop", JsonObject().apply {
                addProperty("content", "```\n" +
                    """{"answer":"변경되었습니다.","deadline_status":"other","evidence":$citations}""" +
                    "\n```\n[D2-1] $revised")
            })
        }
        val result = runSchoolScheduleComparison(model, config, "일정 비교", null, docs)
        assertEquals("school_compare_no_evidence", (result as? ApiResult.Failure)?.detail)
    }

    @Test fun duplicateOrMissingDocumentsNeverTriggerInferenceAndFailedReadsCannotSupplyEvidence() = runBlocking {
        val first = pdf("A", original)
        val noCall = PersonalServerClient { _, _, _ -> error("single document contacted model") }
        assertEquals("school_compare_sources",
            (runSchoolScheduleComparison(noCall, config, "Check", null, listOf(first, first)) as ApiResult.Failure).detail)
        val denied = ApiResult.Failure(ApiErrorCode.FORBIDDEN, false, "transport-only-diagnostic")
        var attempts = 0
        val model = PersonalServerClient { _, _, body ->
            assertFalse(requireNotNull(body).contains("transport-only-diagnostic"))
            if (++attempts == 1) calls("L1", "L2") else answer("Only the first document opened", "D1-1" to original)
        }
        val result = runSchoolScheduleComparison(model, config, "Check", null, listOf(first, ComparisonPdf("Locked") { denied }))
        assertEquals(denied, result)
    }

    @Test fun aFailedReadIsDisclosedWithItsCleanLabelWhenTwoOtherDocumentsSupportTheAnswer() = runBlocking {
        val denied = ApiResult.Failure(ApiErrorCode.FORBIDDEN, false, "transport-only-diagnostic")
        val docs = listOf(pdf("Original", original), pdf("Update", revised),
            ComparisonPdf("Locked https://example.test/file?secret=never-shown") { denied },
            ComparisonPdf("Blank") { ApiResult.Success(listOf(DocumentSection(1, "  "))) },
            pdf("Unopened", "Not selected"))
        var attempts = 0
        val model = PersonalServerClient { _, _, body ->
            assertFalse(requireNotNull(body).contains("transport-only-diagnostic"))
            when (++attempts) {
                1 -> {
                    assertTrue(userMessages(body).first().contains("fails to open"))
                    calls("L1", "L2", "L3")
                }
                2 -> calls("L4")
                else -> answer("시험은 12월 9일로 보입니다.", "D1-1" to original, "D2-1" to revised)
            }
        }
        val result = runSchoolScheduleComparison(model, config, "일정 비교", null, docs) as ApiResult.Success
        val (answer, notice) = result.data.answer.split("\n\n", limit = 2)
        assertEquals("시험은 12월 9일로 보입니다.", answer)
        assertTrue(notice.contains("읽지 못한 자료: 선택한 PDF · Locked 링크 생략; 선택한 PDF · Blank\n"))
        assertTrue(notice.contains("유보"))
        assertFalse(notice.contains("Unopened"))
        for (hidden in listOf("http", "never-shown", "transport-only-diagnostic", "school_document", "FORBIDDEN")) {
            assertFalse(result.data.answer.contains(hidden))
        }
        assertEquals(2, result.data.sources.size)
    }

    @Test fun aRequiredDeadlineStatusTiesChangesAndConflictsToDistinctPreviousAndNewQuotes() = runBlocking {
        val docs = listOf(pdf("Original", original), pdf("Update", revised))
        val plain = listOf(cite("D1-1", original), cite("D2-1", revised))
        val pair = listOf(cite("D1-1", "December 8 at 09:00", "previous"), cite("D2-1", "December 9 at 11:00", "new"))
        val rejected = listOf(
            null to plain,
            null to pair,
            "moved" to pair,
            "changed" to plain,
            "changed" to listOf(cite("D1-1", original), cite("D2-1", revised, "new")),
            "conflict" to listOf(cite("D1-1", original, "previous"), cite("D2-1", revised)),
            "changed" to listOf(cite("D1-1", original, "previous"), cite("D2-1", revised), cite("D1-1", original, "new")),
            "changed" to listOf(cite("D1-1", original, "previous"), cite("D2-1", revised, "latest")),
            "other" to pair,
        )
        for ((status, evidence) in rejected) {
            var attempts = 0
            val model = PersonalServerClient { _, _, body ->
                when (++attempts) {
                    1 -> calls("L1", "L2")
                    2 -> answer("시험이 12월 9일로 변경되었습니다.", evidence, status)
                    else -> {
                        // The initial prompt and the correction name the same fields and values the verifier accepts.
                        val prompts = userMessages(requireNotNull(body))
                        assertEquals(2, prompts.size)
                        for (prompt in prompts) {
                            for (field in listOf("\"deadline_status\"", "\"changed\"", "\"conflict\"", "\"other\"",
                                "\"deadline\":\"previous\"", "\"deadline\":\"new\"")) {
                                assertTrue(field, prompt.contains(field))
                            }
                        }
                        answer("시험이 12월 9일로 변경되었습니다.", evidence, status)
                    }
                }
            }
            val result = runSchoolScheduleComparison(model, config, "Check", null, docs)
            assertEquals("$status $evidence", "school_compare_no_evidence", (result as? ApiResult.Failure)?.detail)
            assertEquals(3, attempts)
        }

        for ((status, evidence) in listOf("changed" to pair, "conflict" to pair, "other" to plain)) {
            var attempts = 0
            val model = PersonalServerClient { _, _, _ ->
                if (++attempts == 1) calls("L1", "L2") else answer("시험 일정 비교입니다.", evidence, status)
            }
            val result = runSchoolScheduleComparison(model, config, "Check", null, docs) as ApiResult.Success
            assertEquals(2, attempts)
            assertEquals("시험 일정 비교입니다.", result.data.answer)
            assertEquals(if (status == "other") listOf(
                "선택한 PDF · Original · 1쪽 — “$original”",
                "선택한 PDF · Update · 1쪽 — “$revised”",
            ) else listOf(
                "선택한 PDF · Original · 1쪽 · 기존 기한 — “December 8 at 09:00”",
                "선택한 PDF · Update · 1쪽 · 변경·상충 기한 — “December 9 at 11:00”",
            ), result.data.sources)
        }
    }

    private fun userMessages(body: String) = JsonParser.parseString(body).asJsonObject.getAsJsonArray("messages")
        .map { it.asJsonObject }.filter { it["role"].asString == "user" }.map { it["content"].asString }

    private fun cite(id: String, quote: String, deadline: String? = null) = JsonObject().apply {
        addProperty("excerpt", id)
        addProperty("quote", quote)
        deadline?.let { addProperty("deadline", it) }
    }

    private fun pdf(name: String, text: String) = ComparisonPdf(name) { ApiResult.Success(listOf(DocumentSection(1, text))) }

    private fun calls(vararg ids: String) = reply("tool_calls", JsonObject().apply {
        add("tool_calls", JsonArray().also { calls ->
            for (id in ids) calls.add(JsonObject().apply {
                addProperty("id", "call-$id")
                addProperty("type", "function")
                add("function", JsonObject().apply {
                    addProperty("name", "open_link")
                    addProperty("arguments", """{"linkId":"$id"}""")
                })
            })
        })
    })

    private fun answer(text: String, vararg refs: Pair<String, String>) = answer(text, refs.map { (id, quote) -> cite(id, quote) })

    private fun answer(text: String, evidence: List<JsonObject>, status: String? = "other") = reply("stop", JsonObject().apply {
        addProperty("content", JsonObject().apply {
            addProperty("answer", text)
            status?.let { addProperty("deadline_status", it) }
            add("evidence", JsonArray().also { arr -> evidence.forEach(arr::add) })
        }.toString())
    })

    private fun reply(reason: String, message: JsonObject) = ApiResult.Success(PersonalServerResponse(200, JsonObject().apply {
        add("choices", JsonArray().apply {
            add(JsonObject().apply { addProperty("finish_reason", reason); add("message", message) })
        })
    }.toString()))
}
