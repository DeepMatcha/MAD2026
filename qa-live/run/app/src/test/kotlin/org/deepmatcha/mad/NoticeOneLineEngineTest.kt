package org.deepmatcha.mad

import kotlinx.coroutines.runBlocking
import org.deepmatcha.mad.backend.ai.PersonalAiSettings
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.junit.Assert.*
import org.junit.Test

class NoticeOneLineEngineTest {
    @Test fun offlineExcerptPreservesDatesAndSkipsGreeting() = runBlocking {
        val line = noticeSummary("과제", "안녕하세요.\n12. 3. 오후 5시까지 제출하세요.\n감사합니다.", null, null)
        assertEquals(NoticeSummaryLine("12. 3. 오후 5시까지 제출하세요.", NoticeSummaryOrigin.EXCERPT), line)
        assertNull(noticeSummary("", "", null, null))
        val titleOnly = noticeSummary("수업 변경", " ", { error("Empty notice sent") }, null)
        assertEquals("수업 변경", titleOnly?.text)
    }

    @Test fun serverNormalizesToOneLineAndSkipsLocalModel() = runBlocking {
        val line = noticeSummary("공지", "본문", { input ->
            assertTrue(input.contains("본문"))
            ApiResult.Success("- 요약: 5시에 모이세요.\n추가 설명입니다.")
        }, { error("Local model invoked") })
        assertEquals(NoticeSummaryLine("5시에 모이세요.", NoticeSummaryOrigin.PERSONAL_SERVER), line)
    }

    @Test fun serverKeepsTitleAndDeadlineWithinWholePromptSourceBudget() = runBlocking {
        val deadline = "12월 6일 오후 2시까지 제출하세요."
        val body = "시작 안내\n" + "🌿한글".repeat(3_000) + "\n$deadline"
        noticeSummary("기말 과제", body, { input ->
            assertTrue(input.startsWith("기말 과제\n\n시작 안내"))
            assertTrue(input.endsWith(deadline))
            assertTrue(input.contains("[…]"))
            assertTrue(input.codePointCount(0, input.length) <= 8_000)
            ApiResult.Success("확인")
        }, null)
        Unit
    }

    @Test fun remoteCacheDoesNotDependOnInstalledLocalModel() {
        val server = PersonalAiSettings("https://example.edu/v1", "test-model", false)
        assertEquals(noticeEngineProfile(server, null), noticeEngineProfile(server, "E4B"))
        assertNotEquals(noticeEngineProfile(null, null), noticeEngineProfile(null, "E4B"))
        assertNotEquals(noticeEngineProfile(server, null), noticeEngineProfile(server.copy(modelId = "updated"), null))
    }

    @Test fun transientFailureDoesNotPoisonCache() = runBlocking {
        val failure = ApiResult.Failure(ApiErrorCode.NETWORK, true)
        val local = noticeSummary("공지", "본문", { failure }, { ApiResult.Success("로컬 결과") })
        assertEquals(NoticeSummaryLine("로컬 결과", NoticeSummaryOrigin.ON_DEVICE, false), local)
        val fallback = noticeSummary("공지", "본문", null, { ApiResult.Failure(ApiErrorCode.SOURCE_UNAVAILABLE, true) })
        assertEquals(NoticeSummaryLine("본문", NoticeSummaryOrigin.EXCERPT, false), fallback)
        val unavailable = noticeSummary("공지", "본문", null, { ApiResult.Failure(ApiErrorCode.UNSUPPORTED, false) })
        assertEquals(NoticeSummaryLine("본문", NoticeSummaryOrigin.EXCERPT), unavailable)
    }

    @Test fun longExcerptPreservesUnicodeBoundaries() = runBlocking {
        val text = "🌱".repeat(150)
        val line = requireNotNull(noticeSummary("", text, null, null)).text
        assertEquals("🌱".repeat(119) + "…", line)
    }

    @Test fun disabledAiSkipsRemoteAndLocalAndReturnsExcerpt() = runBlocking {
        val line = noticeSummary(
            title = "과제 안내",
            body = "안녕하세요.\n금요일 오후 6시까지 제출하세요.",
            remote = { error("Remote server should not be called when AI is off") },
            local = { error("Local model should not be called when AI is off") },
            aiEnabled = false,
        )
        assertEquals(NoticeSummaryLine("금요일 오후 6시까지 제출하세요.", NoticeSummaryOrigin.EXCERPT), line)
    }

    @Test fun disabledAiUsesDistinctProfileAndPreservesEnabledProfileOnReenable() {
        val server = PersonalAiSettings("https://example.edu/v1", "test-model", false)
        val off = noticeEngineProfile(server, "E4B", aiEnabled = false)
        assertEquals(off, noticeEngineProfile(null, null, aiEnabled = false))
        assertNotEquals(off, noticeEngineProfile(server, "E4B", aiEnabled = true))
        assertNotEquals(off, noticeEngineProfile(null, "E4B", aiEnabled = true))
        assertNotEquals(off, noticeEngineProfile(null, null, aiEnabled = true))
    }
}
