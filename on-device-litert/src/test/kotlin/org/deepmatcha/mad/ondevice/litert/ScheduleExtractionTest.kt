package org.deepmatcha.mad.ondevice.litert

import kotlinx.coroutines.runBlocking
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.junit.Assert.*
import org.junit.Test

class ScheduleExtractionTest {
    private fun rows(prompt: String) = prompt.lineSequence().drop(1).filter { '|' in it }
        .map { it.substringAfter("| ") }.toList()

    @Test fun selectsMultipleVerbatimItemsAndIncludesTheOldAndNewDate() = runBlocking {
        val change = "발표 일정 변경\r\n  6월 10일 10:00 → 6월 12일 14:30 (실험실)."
        val second = "보고서 제출은 다음 주 금요일까지입니다."
        val sections = listOf("본문" to "$change\n$second", "첨부 2쪽" to "이론 소개. 1980년 사례.")
        val actual = selectScheduleEvidence("학사 안내", sections) { prompt ->
            if ("발표 일정" in prompt) "[[1,2],[3,3]]" else "[]"
        }
        assertEquals(ApiResult.Success(listOf(
            ScheduleEvidence("본문", change), ScheduleEvidence("본문", second),
        )), actual)
    }

    @Test fun scansEndOfLongTextAndDeduplicatesWindowOverlap() = runBlocking {
        val padding = "배경 설명 😀 ".repeat(8)
        val lines = (0 until 75).map { "$padding $it" }.toMutableList()
        val repeated = "과제 제출은 12월 2일까지입니다."
        val final = "야외 수업은 기상 사유로 취소되었습니다."
        lines[21] = repeated
        lines[73] = final
        var calls = 0
        val seen = mutableSetOf<String>()
        val result = selectScheduleEvidence("자료", listOf("PDF 4쪽" to lines.joinToString("\n"))) { prompt ->
            calls++
            val input = rows(prompt)
            seen += input
            input.mapIndexedNotNull { index, text ->
                if (text == repeated || text == final) "[${index + 1},${index + 1}]" else null
            }.joinToString(",", "[", "]")
        }
        assertTrue(calls > 2)
        assertTrue(seen.containsAll(lines))
        assertEquals(ApiResult.Success(listOf(
            ScheduleEvidence("PDF 4쪽", repeated), ScheduleEvidence("PDF 4쪽", final),
        )), result)
    }

    @Test fun emptyDocumentAndBadOrTruncatedLaterAnswerNeverMeanNoSchedule() = runBlocking {
        val empty = selectScheduleEvidence("읽기 실패", listOf("본문" to " \n ")) { error("unexpected inference") }
        assertEquals(ApiErrorCode.INVALID_ARGUMENT, (empty as ApiResult.Failure).code)
        for (invalid in listOf("", "[[1,1]", "[[0,1]]", "[[2,2]]", "[[2,1]]", "제출은 5월 9일", "[[1,1]] 더 있음")) {
            var calls = 0
            val result = selectScheduleEvidence("과제", listOf("1쪽" to "과제 안내", "2쪽" to "제출 미정")) {
                if (++calls == 1) "[[1,1]]" else invalid
            }
            assertEquals(ApiErrorCode.PARSE_FAILED, (result as ApiResult.Failure).code)
            assertEquals(2, calls)
        }
    }

    @Test fun successfulEmptyIsExplicitAndPageLabelsArePreserved() = runBlocking {
        val pages = listOf("1쪽" to "아침 수업", "2쪽" to "이론 탐구")
        assertEquals(ApiResult.Success(emptyList<ScheduleEvidence>()), selectScheduleEvidence("과목", pages) { "[]" })
        val sameText = pages.map { it.first to "실험 취소" }
        val result = selectScheduleEvidence("학과 안내", sameText) { "```json\n[[1,1],[1,1]]\n```" }
        assertEquals(ApiResult.Success(sameText.map { ScheduleEvidence(it.first, it.second) }), result)
    }

    @Test fun unbrokenUnicodeIsScannedExactlyIncludingLastCharacters() = runBlocking {
        val input = "안전😀".repeat(600) + "마지막"
        val result = selectScheduleEvidence("제목", listOf("1쪽" to input)) { prompt ->
            val numbered = rows(prompt)
            assertFalse(numbered.any { '\uFFFD' in it })
            "[[1,${numbered.size}]]"
        }
        assertEquals(ApiResult.Success(listOf(ScheduleEvidence("1쪽", input))), result)
    }

    @Test fun replaysTabletSelectionAndRecoversIndependentDeadlineFromSamePdfPage() = runBlocking {
        // The tablet selected the presentation change in rows 3–4 and omitted row 2.
        val deadline = "보고서 제출 마감은 12 월 8 일 오후 5 시입니다."
        val change = "발표 일정이 변경되었습니다.\n기존 12 월 10 일 오전 10 시에서 12 월 12 일 오후 2 시로 변경합니다."
        val text = "합성 실험 안내\n$deadline\n$change"
        val result = selectScheduleEvidence("실험 안내", listOf("2쪽" to text)) { "[[3,4]]" }
        assertEquals(ApiResult.Success(listOf(ScheduleEvidence("2쪽", deadline), ScheduleEvidence("2쪽", change))), result)
    }

    @Test fun explicitRowsNeedACommitmentAndRejectExamplesAndHistoricalDates() = runBlocking {
        val cases = listOf(
            "기말 시험 | 12월 18일 14:00" to true,
            "• 프로젝트 제출 마감\n12월 15일 오후 5시" to true,
            "Registration deadline: December 12" to true,
            "2026년 12월 2일에 표 양식을 작성했습니다." to false,
            "예시: 보고서 마감은 12월 8일입니다." to false,
            "표 작성 예시:\n보고서 마감: 12월 8일" to false,
            "가정: 보고서 제출 마감은 12월 8일입니다." to false,
            "예제: 보고서 제출 마감은 12월 8일입니다." to false,
            "On December 12 the sensor was removed due to a defect." to false,
            "Assume the registration deadline is December 12." to false,
            "지난 학기 중간고사는 12월 8일 실시했습니다." to false,
            "12월 8일은 제출 마감이 아닙니다." to false,
            "시험: 3/4 정답률을 비교합니다." to false,
        )
        for ((text, expected) in cases) {
            val result = selectScheduleEvidence("공지", listOf("본문" to text)) { "[]" }
            val items = (result as ApiResult.Success).data
            assertEquals(text, expected, items.isNotEmpty())
            if (expected) assertEquals(text, items.single().quote)
        }
    }
}
