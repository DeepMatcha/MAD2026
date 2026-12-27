package org.deepmatcha.mad.ui.calendar

import org.deepmatcha.mad.contract.CalendarItem
import org.deepmatcha.mad.contract.CalendarKind
import org.deepmatcha.mad.contract.KstMoment
import org.deepmatcha.mad.contract.Origin
import org.deepmatcha.mad.contract.PendingChange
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
        assertEquals("Oct 28, 2026 14:30", formatPendingDateValue("2026-10-28T14:30"))
        assertEquals("Oct 28, 2027 14:30", formatPendingDateValue("2027-10-28T14:30"))
        assertEquals("Oct 28, 2026 09:05", formatPendingDateValue(" 2026-10-28T09:05:00 "))
        assertEquals("Not set", formatPendingDateValue(null))
        assertEquals("Not set", formatPendingDateValue(""))
        assertEquals("Not set", formatPendingDateValue("   "))
        assertEquals("TBD next week", formatPendingDateValue("TBD next week"))
    }

    @Test
    fun pendingChangesAreNotReportedAsCaughtUpBeforeTheFirstSnapshot() {
        val change = PendingChange("chg-1", "asg-1", "dueAt", "2026-10-28", "2026-10-30", null)

        assertEquals(PendingChangesContent.LOADING, pendingChangesContent(null))
        assertEquals(PendingChangesContent.EMPTY, pendingChangesContent(emptyList()))
        assertEquals(PendingChangesContent.LIST, pendingChangesContent(listOf(change)))
    }

    @Test
    fun onlyThePressedPendingActionShowsSaving() {
        assertEquals("Keep current", pendingActionLabel("chg-1", approve = false, inFlight = null))
        assertEquals("Apply new date", pendingActionLabel("chg-1", approve = true, inFlight = null))

        val rejecting = PendingResolution("chg-1", approve = false)
        assertEquals("Saving…", pendingActionLabel("chg-1", approve = false, inFlight = rejecting))
        assertEquals("Apply new date", pendingActionLabel("chg-1", approve = true, inFlight = rejecting))

        val approving = PendingResolution("chg-1", approve = true)
        assertEquals("Keep current", pendingActionLabel("chg-1", approve = false, inFlight = approving))
        assertEquals("Saving…", pendingActionLabel("chg-1", approve = true, inFlight = approving))

        assertEquals("Keep current", pendingActionLabel("chg-2", approve = false, inFlight = rejecting))
        assertEquals("Apply new date", pendingActionLabel("chg-2", approve = true, inFlight = approving))
    }

    @Test
    fun validateLocalEventInputRejectsBlankTitleAndInvalidTimeRange() {
        val start = KstMoment(date, LocalTime.of(14, 0))
        val end = KstMoment(date, LocalTime.of(15, 0))

        assertNotNull(validateLocalEventInput("", start, end))
        assertNotNull(validateLocalEventInput("   ", KstMoment(date, null), null))
        assertNotNull(validateLocalEventInput("Study", start, start))
        assertNotNull(validateLocalEventInput("Study", end, start))
        assertNull(validateLocalEventInput("Study", start, end))
        assertNull(validateLocalEventInput("Study", start, null))
        assertNull(validateLocalEventInput("Trip", end, KstMoment(date.plusDays(1), LocalTime.MIDNIGHT)))
    }

    @Test
    fun editingKeepsAnUnspecifiedEndAndTheLengthOfMultiDayEvents() {
        val startOnly = timed.copy(endAt = null)
        assertNull(localEventEnd(startOnly.startAt, null, startOnly))

        val allDay = timed.copy(startAt = KstMoment(date, null), endAt = KstMoment(date.plusDays(2), null))
        assertEquals(allDay.endAt, localEventEnd(allDay.startAt, null, allDay))

        val overnight = timed.copy(endAt = KstMoment(date.plusDays(1), LocalTime.MIDNIGHT))
        val movedStart = overnight.startAt.copy(date = date.plusDays(2))
        assertEquals(
            KstMoment(date.plusDays(3), LocalTime.MIDNIGHT),
            localEventEnd(movedStart, LocalTime.MIDNIGHT, overnight)
        )
    }

    private val date = LocalDate.of(2026, 10, 28)
    private val timed = CalendarItem(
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

    @Test
    fun formatEventSubtitleIncludesTimeRangeWhenTimed() {
        assertEquals("Personal · 14:00–15:00", formatEventSubtitle(timed))

        val startOnly = timed.copy(endAt = null)
        assertEquals("Personal · 14:00", formatEventSubtitle(startOnly))

        val allDay = timed.copy(startAt = KstMoment(date, null), endAt = null)
        assertEquals("Personal", formatEventSubtitle(allDay))

        val google = timed.copy(origin = Origin.GOOGLE)
        assertEquals("Google Calendar · 14:00–15:00", formatEventSubtitle(google))
    }
}
