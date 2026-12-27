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
        val rows = scheduleRows(input).map(input::substring).toList()
        assertTrue(rows.size > 1)
        assertFalse(rows.any { '\uFFFD' in it })
        assertEquals(input, rows.joinToString(""))
    }

    @Test fun replaysTabletSelectionAndRecoversIndependentDeadlineFromSamePdfPage() = runBlocking {
        // The tablet selected the presentation change in rows 3–4 and omitted row 2.
        val deadline = "보고서 제출 마감은 12 월 8 일 오후 5 시입니다."
        val change = "발표 일정이 변경되었습니다.\n기존 12 월 10 일 오전 10 시에서 12 월 12 일 오후 2 시로 변경합니다."
        val text = "합성 실험 안내\n$deadline\n$change"
        val result = selectScheduleEvidence("실험 안내", listOf("2쪽" to text)) { "[[3,4]]" }
        assertEquals(ApiResult.Success(listOf(ScheduleEvidence("2쪽", deadline), ScheduleEvidence("2쪽", change))), result)
    }

    @Test fun adjacentDateFirstSelectionsKeepTheirOwnEventLabels() = runBlocking {
        val text = "12월 1일\n휴강\n12월 8일\n기말 발표"
        val result = selectScheduleEvidence("공지", listOf("본문" to text)) { "[[1,2],[3,4]]" }
        assertEquals(ApiResult.Success(listOf(
            ScheduleEvidence("본문", "12월 1일\n휴강"),
            ScheduleEvidence("본문", "12월 8일\n기말 발표"),
        )), result)
    }

    @Test fun widerOverlappingWindowCannotMergeTwoExplicitlySeparateEvents() = runBlocking {
        val events = listOf("12월 1일", "휴강", "12월 8일", "기말 발표")
        val lines = List(20) { "설명" } + events + "끝"
        var selectedPairs = false
        var selectedWiderSpan = false
        val result = selectScheduleEvidence("공지", listOf("본문" to lines.joinToString("\n"))) { prompt ->
            val input = rows(prompt)
            val (firstDate, cancellation, secondDate, presentation) = events.map { input.indexOf(it) + 1 }
            when {
                minOf(cancellation, secondDate, presentation) == 0 -> "[]"
                firstDate > 0 -> {
                    selectedPairs = true
                    "[[$firstDate,$cancellation],[$secondDate,$presentation]]"
                }
                else -> {
                    selectedWiderSpan = true
                    "[[$cancellation,$presentation]]"
                }
            }
        }
        assertTrue("Expected both split and overlapping selections", selectedPairs && selectedWiderSpan)
        assertEquals(ApiResult.Success(listOf(
            ScheduleEvidence("본문", "12월 1일\n휴강"),
            ScheduleEvidence("본문", "12월 8일\n기말 발표"),
        )), result)
    }

    @Test fun explicitFallbackCannotBridgeTwoSelectedDateFirstEvents() = runBlocking {
        val first = "12월 1일\n휴강 일정:"
        val second = "12월 8일\n기말 발표"
        val result = selectScheduleEvidence("공지", listOf("본문" to "$first\n$second")) { "[[1,2],[3,4]]" }
        assertEquals(ApiResult.Success(listOf(ScheduleEvidence("본문", first), ScheduleEvidence("본문", second))), result)
    }

    @Test fun singletonHeadingRecoversUnclaimedDateBeforeNextSelectedEvent() = runBlocking {
        val meeting = "교수 면담\n12월 1일"
        val presentation = "기말 발표\n12월 8일"
        val result = selectScheduleEvidence("공지", listOf("본문" to "$meeting\n$presentation")) { "[[1,1],[3,4]]" }
        assertEquals(ApiResult.Success(listOf(
            ScheduleEvidence("본문", meeting), ScheduleEvidence("본문", presentation),
        )), result)
    }

    @Test fun selectedAssignmentWithUntilTimeIsAVerbatimDeadline() = runBlocking {
        val line = "과제 2는 12월 8일 23:59까지입니다."
        val result = selectScheduleEvidence("공지", listOf("본문" to line)) { "[[1,1]]" }
        assertEquals(ApiResult.Success(listOf(ScheduleEvidence("본문", line))), result)
    }

    @Test fun selectedAssignmentExamplesAndReferenceDatesAreNotDeadlines() = runBlocking {
        for (line in listOf("예시: 과제 2는 12월 8일 23:59까지입니다.", "과제 2의 참고 자료는 12월 8일에 작성되었습니다.")) {
            val result = selectScheduleEvidence("공지", listOf("본문" to line)) { "[[1,1]]" }
            assertEquals(line, ApiResult.Success(emptyList<ScheduleEvidence>()), result)
        }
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

    @Test fun mixedGradingDetailDoesNotDiscardTheVerbatimDeadline() = runBlocking {
        val line = "보고서 제출 마감은 12월 8일이며 배점은 20점입니다."
        val result = selectScheduleEvidence("과제 안내", listOf("본문" to line)) { "[[1,1]]" }
        assertEquals(ApiResult.Success(listOf(ScheduleEvidence("본문", line))), result)
    }

    @Test fun slashDatesAreDeadlinesButSubmissionCountsAreNotDates() = runBlocking {
        val positive = listOf("보고서 제출 마감: 3/4", "과제 제출 마감은 12/8까지입니다.")
        val negative = listOf("과제 제출 마감 현황: 제출 인원 3/4명 (전체 4명)", "시험 배점: 3/4점")
        for (selection in listOf("[]", "[[1,1]]")) {
            for (line in positive + negative) {
                val result = selectScheduleEvidence("과제 안내", listOf("본문" to line)) { selection }
                val expected = if (line in positive) listOf(ScheduleEvidence("본문", line)) else emptyList()
                assertEquals("$selection: $line", ApiResult.Success(expected), result)
            }
        }
    }

    @Test fun replaysTabletOverselectionOfHistoryAndOrdinaryInstructions() = runBlocking {
        val lines = listOf("측정 노트 읽는 법", "센서는 빛의 세기를 측정한다.", "그래프에는 단위를 적는다.",
            "도표의 범례는 두 선의 차이를 설명한다.", "연구사 예시에 등장하는 1980 년은 관측 기법이 소개된 역사적 연도다.")
        for (raw in listOf("[[1,1],[2,2],[3,3],[4,4],[5,5]]", "[[1,5]]")) {
            assertEquals(ApiResult.Success(emptyList<ScheduleEvidence>()),
                selectScheduleEvidence("측정 자료", listOf("1쪽" to lines.joinToString("\n"))) { raw })
        }
    }

    @Test fun keepsRelativeRecurringAndChangedEventsButTrimsUnrelatedModelRows() = runBlocking {
        val facts = listOf("예제 파일 제출은 다음 수업 시작 전까지입니다.", "3주차 실습", "매주 수요일",
            "세미나는 취소되었습니다.", "발표 일시는 미정입니다.")
        for (line in facts) {
            val result = selectScheduleEvidence("안내", listOf("본문" to "그래프 설명.\n$line\n센서는 빛을 측정한다.")) { "[[1,3]]" }
            assertEquals(ApiResult.Success(listOf(ScheduleEvidence("본문", line))), result)
        }
        val table = "교수 면담\n12월 8일 오후 1시"
        assertEquals(ApiResult.Success(listOf(ScheduleEvidence("2쪽", table))),
            selectScheduleEvidence("자료", listOf("2쪽" to table)) { "[[2,2]]" })
    }
}
