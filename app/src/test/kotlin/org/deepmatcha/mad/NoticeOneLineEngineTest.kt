package org.deepmatcha.mad

import kotlinx.coroutines.runBlocking
import org.deepmatcha.mad.backend.ai.CitedSummary
import org.deepmatcha.mad.backend.ai.PersonalAiSettings
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.junit.Assert.*
import org.junit.Test

class NoticeOneLineEngineTest {
    @Test fun offlineExcerptPreservesDatesAndSkipsGreeting() = runBlocking {
        val line = noticeSummary("과제", "안녕하세요.\n12. 3. 오후 5시까지 제출하세요.\n감사합니다.", null)
        assertEquals(NoticeSummaryLine("12. 3. 오후 5시까지 제출하세요.", NoticeSummaryOrigin.EXCERPT), line)
        assertNull(noticeSummary("", "", null))
        val titleOnly = noticeSummary("수업 변경", " ", SummaryProvider.SERVER, { error("Empty notice sent") })
        assertEquals("수업 변경", titleOnly?.text)
    }

    @Test fun serverNormalizesToOneLineAndSkipsLocalModel() = runBlocking {
        val line = noticeSummary("공지", "본문", SummaryProvider.SERVER, { input ->
            assertTrue(input.contains("본문"))
            ApiResult.Success(CitedSummary("- 요약: 5시에 모이세요.\n추가 설명입니다.", "본문"))
        }, { error("Local model invoked") })
        assertEquals(NoticeSummaryLine("5시에 모이세요.", NoticeSummaryOrigin.PERSONAL_SERVER, evidence = 0..1), line)
    }

    @Test fun highlightedRangeRefersToTheVisibleBodyWithoutSplittingEnglishDates() = runBlocking {
        val quote = "Moved from Dec. 15 to Dec. 16 at 18:00."
        val body = "📅 Updated\n\n$quote\nSame format."
        val line = requireNotNull(noticeSummary("Update", body, SummaryProvider.SERVER, {
            ApiResult.Success(CitedSummary("Due Dec. 16 at 18:00.", quote))
        }))
        assertEquals("Due Dec. 16 at 18:00.", line.text)
        assertEquals(quote, body.substring(checkNotNull(line.evidence)))
        val titleOnly = noticeSummary("Updated assignment", "Read the handout.", SummaryProvider.DEVICE, local = {
            ApiResult.Success(CitedSummary("Updated.", "Updated assignment"))
        })
        assertNull(titleOnly?.evidence)
    }

    @Test fun originalHighlightKeepsLineBreaksAndNonBreakingSpaces() = runBlocking {
        val original = "The\u00a0deadline moved\n   to Dec 16."
        val body = "Course  update\n\n$original\n\nRead the instructions."
        val line = requireNotNull(noticeSummary("Update", body, SummaryProvider.SERVER, {
            ApiResult.Success(CitedSummary("Due on Dec 16.", "The deadline moved to Dec 16."))
        }))
        assertEquals(original, body.substring(checkNotNull(line.evidence)))
    }

    @Test fun serverKeepsTitleAndDeadlineWithinWholePromptSourceBudget() = runBlocking {
        val deadline = "12월 6일 오후 2시까지 제출하세요."
        val body = "시작 안내\n" + "🌿한글".repeat(3_000) + "\n$deadline"
        noticeSummary("기말 과제", body, SummaryProvider.SERVER, { input ->
            assertTrue(input.startsWith("기말 과제\n\n시작 안내"))
            assertTrue(input.endsWith(deadline))
            assertTrue(input.contains("[…]"))
            assertTrue(input.codePointCount(0, input.length) <= 8_000)
            ApiResult.Success(CitedSummary("확인", deadline))
        }, null)
        Unit
    }

    @Test fun cacheProfilesKeepOffServerAndDeviceSeparate() {
        val server = PersonalAiSettings("https://example.test/v1", "test-model", false)
        val remote = noticeEngineProfile(SummaryProvider.SERVER, server, null)
        assertEquals(remote, noticeEngineProfile(SummaryProvider.SERVER, server, "E4B"))
        assertNotEquals(remote, noticeEngineProfile(SummaryProvider.SERVER, server.copy(modelId = "updated"), null))
        val serverWithoutConsent = noticeEngineProfile(SummaryProvider.SERVER, null, "E4B")
        val device = noticeEngineProfile(SummaryProvider.DEVICE, null, "E4B")
        val off = noticeEngineProfile(null, server, "E4B")
        assertEquals(off, noticeEngineProfile(null, null, null))
        assertEquals(4, setOf(remote, serverWithoutConsent, device, off).size)
    }

    @Test fun serverWithoutConsentOrWithFailureNeverInvokesLocalModel() = runBlocking {
        val local: suspend (String) -> ApiResult<CitedSummary> = { error("E4B invoked for personal server selection") }
        val unapproved = noticeSummary("공지", "본문", SummaryProvider.SERVER, null, local)
        assertEquals(NoticeSummaryLine("본문", NoticeSummaryOrigin.EXCERPT), unapproved)
        val failed = noticeSummary("공지", "본문", SummaryProvider.SERVER, { ApiResult.Failure(ApiErrorCode.NETWORK, true) }, local)
        assertEquals(NoticeSummaryLine("본문", NoticeSummaryOrigin.EXCERPT, false), failed)
    }

    @Test fun deviceUsesOnlyLocalSelectionAndDoesNotCacheTransientFailure() = runBlocking {
        val remote: suspend (String) -> ApiResult<CitedSummary> = { error("Server invoked for local selection") }
        val actual = noticeSummary("공지", "본문", SummaryProvider.DEVICE, remote, { ApiResult.Success(CitedSummary("기기 결과", "본문")) })
        assertEquals(NoticeSummaryLine("기기 결과", NoticeSummaryOrigin.ON_DEVICE, evidence = 0..1), actual)
        val fallback = noticeSummary("공지", "본문", SummaryProvider.DEVICE, remote, { ApiResult.Failure(ApiErrorCode.SOURCE_UNAVAILABLE, true) })
        assertEquals(NoticeSummaryLine("본문", NoticeSummaryOrigin.EXCERPT, false), fallback)
        val unavailable = noticeSummary("공지", "본문", SummaryProvider.DEVICE, remote, { ApiResult.Failure(ApiErrorCode.UNSUPPORTED, false) })
        assertEquals(NoticeSummaryLine("본문", NoticeSummaryOrigin.EXCERPT), unavailable)
    }

    @Test fun longExcerptPreservesUnicodeBoundaries() = runBlocking {
        val text = "🌱".repeat(150)
        val line = requireNotNull(noticeSummary("", text, null)).text
        assertEquals("🌱".repeat(119) + "…", line)
    }

    @Test fun disabledAiSkipsRemoteAndLocalAndReturnsExcerpt() = runBlocking {
        val line = noticeSummary(
            title = "과제 안내",
            body = "안녕하세요.\n금요일 오후 6시까지 제출하세요.",
            remote = { error("Remote server should not be called when AI is off") },
            local = { error("Local model should not be called when AI is off") },
            provider = null,
        )
        assertEquals(NoticeSummaryLine("금요일 오후 6시까지 제출하세요.", NoticeSummaryOrigin.EXCERPT), line)
    }

}
