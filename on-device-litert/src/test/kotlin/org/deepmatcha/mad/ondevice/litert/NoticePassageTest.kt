package org.deepmatcha.mad.ondevice.litert

import org.junit.Assert.*
import org.junit.Test

class NoticePassageTest {
    @Test fun shortInputIsUnchanged() {
        val short = "동아리 작품 제출 공지\n\n12월 7일까지 올려 주세요."
        assertEquals(short, noticePassage(short))
    }

    @Test fun singlePassRetainsDeadlineAtEndOfLongKoreanNotice() {
        val start = "졸업 작품 제출 안내"
        val end = "마감은 12월 7일 오후 5시입니다."
        val summaryInput = noticePassage("$start\n" + "세부 요건 설명 🌱 ".repeat(200) + "\n$end")
        assertTrue(summaryInput.startsWith(start))
        assertTrue(summaryInput.endsWith(end))
        assertTrue(summaryInput.contains("[…]"))
        assertTrue(summaryInput.toByteArray(Charsets.UTF_8).size <= 1_500)
    }
}
