package org.deepmatcha.mad.backend.ai

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.text.Normalizer
import kotlinx.coroutines.runBlocking
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.junit.Assert.*
import org.junit.Test

class SummaryFormatTest {
    private val source = "제출일은 12월 5일입니다.\n보고서에 표를 넣으세요."
    private val row = """{"text":"12월 5일까지 제출하세요.","quote":"제출일은 12월 5일"}"""
    private val secondRow = """{"text":"보고서에 표를 넣으세요.","quote":"보고서에 표를"}"""

    @Test fun homeUsesTheFirstSupportedQuoteAndDoesNotAcceptAnInventedSource() {
        val fake = """{"text":"마감 변경","quote":"다음 달 연장"}"""
        assertEquals(ApiResult.Failure(ApiErrorCode.PARSE_FAILED, false, "summary_no_evidence"),
            SummaryFormat.readNotice(source, """{"items":[$fake]}"""))
        assertEquals(ApiResult.Success(CitedSummary("12월 5일까지 제출하세요.", "제출일은 12월 5일")),
            SummaryFormat.readNotice(source, """{"items":[$fake,$row,$secondRow]}"""))
    }

    @Test fun fastModeOnlyAppliesToQwenNoticesAndFallsBackOnInvalidOptions() = runBlocking {
        val options = mutableListOf<Boolean>()
        val client = PersonalServerClient { _, _, body ->
            val request = JsonParser.parseString(body).asJsonObject
            val template = request.getAsJsonObject("chat_template_kwargs")
            options += template != null
            if (template != null) {
                assertFalse(template.get("enable_thinking").asBoolean)
                ApiResult.Success(PersonalServerResponse(422, ""))
            } else {
                val msg = JsonObject().apply { addProperty("content", """{"items":[$row]}""") }
                val choices = JsonArray().apply { add(JsonObject().apply { add("message", msg) }) }
                ApiResult.Success(PersonalServerResponse(200, JsonObject().apply { add("choices", choices) }.toString()))
            }
        }
        val qwen = (client.validate("https://example.test", "", "Qwen4-demo") as ApiResult.Success).data
        val other = (client.validate("https://example.test", "", "other") as ApiResult.Success).data
        assertTrue(client.summarizeNotice(qwen, source) { true } is ApiResult.Success)
        assertTrue(client.summarize(qwen, source, SummaryFormat.MATERIAL) is ApiResult.Success)
        assertTrue(client.summarizeNotice(other, source) { true } is ApiResult.Success)
        assertEquals(listOf(true, false, false, false), options)
    }

    @Test fun noRetryAfterConsentRevocationOrNetworkFailure() = runBlocking {
        for (status in listOf(400, 401, 429, 503)) {
            var approved = true
            var requests = 0
            val client = PersonalServerClient { _, _, _ ->
                requests++
                if (status == 400) approved = false
                ApiResult.Success(PersonalServerResponse(status, ""))
            }
            val qwen = (client.validate("https://example.test", "", "qwen-demo") as ApiResult.Success).data
            val error = client.summarizeNotice(qwen, source) { approved } as ApiResult.Failure
            assertEquals(1, requests)
            if (status == 400) assertEquals(ApiErrorCode.CANCELLED, error.code)
        }
    }

    @Test fun onlyDistinctSourceSupportedSentencesReachTheUi() {
        val reply = "앞말 {placeholder}\n```json\n" + """{"items":[
            {"text":"안녕하세요!","quote":"보고서에"},
            {"text":"무료 입장입니다.","quote":"다른 자료의 문장"},
            {"text":"[링크](https://example.test)","quote":"보고서에 표를"},
            {"text":"확인했습니다.","quote":"표"},
            $row,$row,$secondRow]}
        """.trimIndent() + "\n```\n맺음말"
        val format = SummaryFormat.MATERIAL
        val sentences = format.supportedSentences(source, reply)
        assertEquals(listOf("12월 5일까지 제출하세요.", "보고서에 표를 넣으세요."), sentences)
        assertEquals(ApiResult.Success("- 12월 5일까지 제출하세요.\n- 보고서에 표를 넣으세요."), format.render(listOf(sentences)))
        val notice = SummaryFormat.NOTICE
        assertEquals(ApiResult.Success("12월 5일까지 제출하세요."), notice.render(listOf(notice.supportedSentences(source, reply))))
    }

    @Test fun normalizedKoreanAndNonbreakingSpacesKeepGenuineEvidenceAndThreeItemLimit() {
        val titles = listOf("설계 일정", "발표 장소", "보고서 제출", "추가 사항")
        val source = Normalizer.normalize(titles.joinToString("\n").replace(' ', '\u00a0'), Normalizer.Form.NFD)
        val items = JsonArray().apply {
            titles.forEach { title -> add(JsonObject().apply { addProperty("text", title); addProperty("quote", title) }) }
        }
        val answer = JsonObject().apply { add("items", items) }.toString()
        assertEquals(titles.take(3), SummaryFormat.MATERIAL.supportedSentences(source, answer))
    }

    @Test fun unsupportedAndMalformedRepliesDoNotBecomeSummaries() {
        val format = SummaryFormat.MATERIAL
        for (reply in listOf("Here is a summary.", "{broken}", """{"items":[{"text":"요약","quote":1}]}""")) {
            assertTrue(format.render(listOf(format.supportedSentences(source, reply))) is ApiResult.Failure)
        }
        val date = format.supportedSentences(source, """{"items":[{"text":"제출일은 5일입니다.","quote":"5일"}]}""")
        assertEquals(listOf("제출일은 5일입니다."), date)
    }

    @Test fun longDeviceMaterialIncludesLaterPassagesAndStaysWithinThreeItems() {
        val sections = listOf(listOf("시작", "추가"), listOf("중간"), listOf("기타"), listOf("마감"))
        assertEquals(ApiResult.Success("- 시작\n- 중간\n- 마감"), SummaryFormat.MATERIAL.render(sections))
    }

    @Test fun revokingConsentDuringModelDiscoveryPreventsSendingAnySource() = runBlocking {
        var approved = true
        val client = PersonalServerClient { uri, _, body ->
            assertTrue(uri.path.endsWith("/models"))
            assertNull(body)
            approved = false
            ApiResult.Success(PersonalServerResponse(200, """{"data":[{"id":"fixture"}]}"""))
        }
        val config = (client.validate("https://example.test", "", null) as ApiResult.Success).data
        assertEquals(ApiResult.Failure(ApiErrorCode.CANCELLED, false),
            client.summarize(config, source, SummaryFormat.NOTICE) { approved })
    }

    @Test fun lateServerResponseIsDiscardedWhenItsProviderOrConsentChanges() = runBlocking {
        var approved = true
        val client = PersonalServerClient { _, _, body ->
            assertNotNull(body)
            approved = false
            val message = JsonObject().apply { addProperty("content", """{"items":[$row]}""") }
            val choices = JsonArray().apply { add(JsonObject().apply { add("message", message) }) }
            ApiResult.Success(PersonalServerResponse(200, JsonObject().apply { add("choices", choices) }.toString()))
        }
        val config = (client.validate("https://example.test", "", "fixture") as ApiResult.Success).data
        assertEquals(ApiResult.Failure(ApiErrorCode.CANCELLED, false),
            client.summarize(config, source, SummaryFormat.NOTICE) { approved })
    }

    @Test fun serverUsesSharedSystemInstructionsAndSeparateUntrustedSource() = runBlocking {
        for (format in SummaryFormat.entries) {
            val client = PersonalServerClient { _, _, body ->
                val request = JsonParser.parseString(body).asJsonObject
                val messages = request.getAsJsonArray("messages")
                assertEquals(listOf("system", "user"), messages.map { it.asJsonObject.get("role").asString })
                assertEquals(format.instruction, messages[0].asJsonObject.get("content").asString)
                assertEquals(source, messages[1].asJsonObject.get("content").asString)
                assertFalse(request.has("tools"))
                val message = JsonObject().apply { addProperty("content", """{"items":[$row]}""") }
                val choices = JsonArray().apply { add(JsonObject().apply { add("message", message) }) }
                ApiResult.Success(PersonalServerResponse(200, JsonObject().apply { add("choices", choices) }.toString()))
            }
            val config = (client.validate("https://example.test", "", "model") as ApiResult.Success).data
            val expected = if (format == SummaryFormat.NOTICE) "12월 5일까지 제출하세요." else "- 12월 5일까지 제출하세요."
            assertEquals(ApiResult.Success(expected), client.summarize(config, source, format))
        }
    }
}
