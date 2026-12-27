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

    private fun answer(text: String, vararg refs: Pair<String, String>) = reply("stop", JsonObject().apply {
        addProperty("content", JsonObject().apply {
            addProperty("answer", text)
            add("evidence", JsonArray().also { arr -> refs.forEach { (id, quote) ->
                arr.add(JsonObject().apply { addProperty("excerpt", id); addProperty("quote", quote) })
            } })
        }.toString())
    })

    private fun reply(reason: String, message: JsonObject) = ApiResult.Success(PersonalServerResponse(200, JsonObject().apply {
        add("choices", JsonArray().apply {
            add(JsonObject().apply { addProperty("finish_reason", reason); add("message", message) })
        })
    }.toString()))
}
