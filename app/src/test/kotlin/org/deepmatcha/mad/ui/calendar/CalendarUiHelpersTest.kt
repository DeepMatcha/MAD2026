package org.deepmatcha.mad.ui.calendar

import org.deepmatcha.mad.contract.CalendarItem
import org.deepmatcha.mad.contract.CalendarKind
import org.deepmatcha.mad.contract.KstMoment
import org.deepmatcha.mad.contract.Origin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class CalendarUiHelpersTest {

    @Test
    fun pendingFieldLabelMapsKnownAndUnknownFields() {
        assertEquals("Due date", pendingFieldLabel("dueAt"))
        assertEquals("Available from", pendingFieldLabel("availableAt"))
        assertEquals("Date", pendingFieldLabel("startAt"))
        assertEquals("customField", pendingFieldLabel("customField"))
    }

    @Test
    fun formatPendingDateValueHandlesDateOnlyDateTimeNullBlankAndInvalid() {
        assertEquals("Oct 28, 2026", formatPendingDateValue("2026-10-28"))
        assertEquals("Oct 28, 14:30", formatPendingDateValue("2026-10-28T14:30"))
        assertEquals("Oct 28, 09:05", formatPendingDateValue(" 2026-10-28T09:05:00 "))
        assertEquals("Not set", formatPendingDateValue(null))
        assertEquals("Not set", formatPendingDateValue(""))
        assertEquals("Not set", formatPendingDateValue("   "))
        assertEquals("TBD next week", formatPendingDateValue("TBD next week"))
    }

    @Test
    fun validateLocalEventInputRejectsBlankTitleAndInvalidTimeRange() {
        val start = LocalTime.of(14, 0)
        val end = LocalTime.of(15, 0)

        assertNotNull(validateLocalEventInput("", allDay = false, startTime = start, endTime = end))
        assertNotNull(validateLocalEventInput("   ", allDay = true, startTime = start, endTime = end))
        assertNotNull(validateLocalEventInput("Study", allDay = false, startTime = start, endTime = start))
        assertNotNull(validateLocalEventInput("Study", allDay = false, startTime = end, endTime = start))
        assertNull(validateLocalEventInput("Study", allDay = false, startTime = start, endTime = end))
        // All-day events ignore start/end times.
        assertNull(validateLocalEventInput("Trip", allDay = true, startTime = end, endTime = start))
    }

    @Test
    fun formatEventSubtitleIncludesTimeRangeWhenTimed() {
        val date = LocalDate.of(2026, 10, 28)
        val timed = CalendarItem(
            id = "ev-1",
            origin = Origin.USER,
            kind = CalendarKind.EVENT,
            title = "Study group",
            description = null,
            startAt = KstMoment(date, LocalTime.of(14, 0)),
            endAt = KstMoment(date, LocalTime.of(15, 0)),
            courseId = null,
            assignmentId = null,
            classMode = null,
            location = null,
            timetableEntryId = null,
            completed = false,
            hidden = false,
            source = null,
        )
        assertEquals("Personal · 14:00–15:00", formatEventSubtitle(timed))

        val startOnly = timed.copy(endAt = null)
        assertEquals("Personal · 14:00", formatEventSubtitle(startOnly))

        val allDay = timed.copy(startAt = KstMoment(date, null), endAt = null)
        assertEquals("Personal", formatEventSubtitle(allDay))

        val google = timed.copy(origin = Origin.GOOGLE)
        assertEquals("Google Calendar · 14:00–15:00", formatEventSubtitle(google))
    }
}
