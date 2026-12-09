package org.deepmatcha.mad.backend.school

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.DateRange
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CauTimetableTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun termUsesKoreanDateAndIgnoresSemesterBreaks() = runBlocking {
        val transport = Fixture()
        val before = CauTimetable(clock("2026-08-31T14:59:00Z"), transport)
        assertEquals("cau_term_inactive", (before.search("예시", CauCampus.SEOUL) as ApiResult.Failure).detail)
        assertTrue(transport.searches.isEmpty())

        val start = CauTimetable(clock("2026-08-31T15:00:00Z"), transport)
        assertEquals(term, (start.search("예시", CauCampus.SEOUL) as ApiResult.Success).data.term)
        assertEquals(listOf(term), transport.searches)
        assertEquals(term, currentCauTerm(transport.calendar(2026), term.end))
        assertNull(currentCauTerm(transport.calendar(2026), term.end.plusDays(1)))
    }

    @Test fun currentCampusSectionsUseCampusPeriodsAndKeepDifferentDepartments() {
        val transport = Fixture()
        val sections = cauLectures(transport.lectures(term, CauCampus.DAVINCI, "예시"), term, CauCampus.DAVINCI)
        assertEquals(listOf("예시 1학과", "예시 2학과"), sections.map(CauLecture::department))
        assertEquals(listOf(
            CauMeeting(DayOfWeek.MONDAY, LocalTime.of(9, 30), LocalTime.of(11, 20), "A관 101호"),
            CauMeeting(DayOfWeek.WEDNESDAY, LocalTime.of(12, 30), LocalTime.of(13, 45), "A관 102호"),
        ), sections.first().meetings)
        assertEquals(LocalTime.of(12, 0), sections.last().meetings.single().start)
        assertTrue(cauMeetings("월1 / 목4 / 금3 / A관 / B관", CauCampus.SEOUL).isEmpty())
        assertTrue(cauMeetings("월13 / A관", CauCampus.SEOUL).isEmpty())
        assertTrue(cauMeetings("월1 / 수2 / 목I / 공학관 101호", CauCampus.SEOUL).isEmpty())
        assertTrue(cauMeetings("월1 / 화미정", CauCampus.SEOUL).isEmpty())
        assertEquals(2, cauMeetings("수1,3 / A관", CauCampus.SEOUL).size)
        assertEquals(listOf("310관 316호", "310관 727호"), cauMeetings(
            "화5,6 / 목5 / 310관 316호 &#60;강의실&#62; / 727호 &#60;강의실&#62;", CauCampus.SEOUL,
        ).map(CauMeeting::room))
    }

    @Test fun selectedSectionIsSavedOnceAndNeverRepeatsBeyondItsTerm() = runBlocking {
        val file = temp.root.resolve("school.json")
        val store = SchoolStore(file)
        val timetable = LocalTimetable(store)
        val instant = clock("2026-12-07T00:00:00Z")
        val client = CauTimetable(instant, Fixture())
        val section = ((client.search("예시", CauCampus.DAVINCI) as ApiResult.Success).data
            .lectures.first())
        assertEquals(ApiResult.Success(2), client.addToTimetable(timetable, section, null))
        assertEquals(ApiResult.Success(0), client.addToTimetable(timetable, section, null))
        val reopened = SchoolStore(file)
        assertEquals(2, LocalTimetable(reopened).observeTimetableEntries().first().size)
        val calendar = SchoolAssignmentCalendar(reopened, instant)
        assertTrue(calendar.observeCalendar(DateRange(term.start, term.end)).first().isNotEmpty())
        assertTrue(calendar.observeCalendar(DateRange(term.end.plusDays(1), term.end.plusWeeks(1))).first().isEmpty())
        val expired = CauTimetable(clock("2026-12-21T15:00:00Z"), Fixture())
        assertEquals("cau_term_inactive", (expired.addToTimetable(timetable, section, null) as ApiResult.Failure).detail)
    }

    private class Fixture : CauTimetableTransport {
        val searches = mutableListOf<CauTerm>()

        override fun calendar(year: Int) = json("""{"data":[
          {"SUBJECT":"2026년 2학기 개시일 / 2026년 2학기 개강일","START_Y":"2026","START_M":"09","START_D":"01"},
          {"SUBJECT":"2026년 2학기 기말시험(16주차)","END_Y":"2026","END_M":"12","END_D":"21"},
          {"SUBJECT":"2026년 겨울방학","START_Y":"2026","START_M":"12","START_D":"22"}
        ]}""")

        override fun lectures(term: CauTerm, campus: CauCampus, name: String): JsonObject {
            searches += term
            return json("""{"msgCode":"success","selectSust":[
              {"clssnm":"예시","sbjtno":"001","clssno":"01","sustnm":"예시 1학과","campcd":"2","shtm":"2","ltbdrm":"월1,2 / 수C / A관 101호 &#60;실습실&#62; / A관 102호"},
              {"clssnm":"예시","sbjtno":"001","clssno":"01","sustnm":"예시 2학과","campcd":"2","shtm":"2","ltbdrm":"금(12:00~13:15) / B관"},
              {"clssnm":"폐강","sbjtno":"002","clssno":"01","campcd":"2","shtm":"2","clsefg":"폐강","ltbdrm":"월1"},
              {"clssnm":"동계","sbjtno":"002","clssno":"01","campcd":"2","shtm":"W","ltbdrm":"월1"},
              {"clssnm":"다른 해","sbjtno":"002","clssno":"01","campcd":"2","shtm":"2","year":"2025","ltbdrm":"월1"},
              {"clssnm":"다른 캠퍼스","sbjtno":"002","clssno":"01","campcd":"1","shtm":"2","ltbdrm":"월1"}
            ]}""")
        }
    }

    private companion object {
        val term = CauTerm(2026, 2, LocalDate.of(2026, 9, 1), LocalDate.of(2026, 12, 21))
        fun clock(text: String): Clock = Clock.fixed(Instant.parse(text), ZoneOffset.UTC)
        fun json(text: String) = JsonParser.parseString(text).asJsonObject
    }
}
