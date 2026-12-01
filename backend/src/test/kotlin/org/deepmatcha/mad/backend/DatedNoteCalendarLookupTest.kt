package org.deepmatcha.mad.backend

import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.deepmatcha.mad.contract.*
import org.deepmatcha.mad.demo.DemoMadDependencies
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DatedNoteCalendarLookupTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun demoCalendarLooksUpDatedNotes() = runBlocking {
        verifyNoteLookup(DemoMadDependencies.create())
    }

    @Test fun backendCalendarLooksUpDatedNotes() = runBlocking {
        verifyNoteLookup(CanvasSchoolBackend.open(temp.root.resolve("school.json"), this) { null })
    }

    private suspend fun verifyNoteLookup(app: MadDependencies) {
        val date = LocalDate.of(2026, 12, 1)
        val range = DateRange(date, date)
        val allDay = LocalNoteInput("First memo", null, null, dateAt = KstMoment(date, null))
        val timed = allDay.copy(title = "Second memo", body = "Example", dateAt = KstMoment(date, LocalTime.NOON))
        val first = (app.notes.createLocalNote(allDay) as ApiResult.Success).data
        val second = (app.notes.createLocalNote(timed) as ApiResult.Success).data
        val items = app.calendar.observeCalendar(range).first()
        for (note in listOf(first, second)) {
            val item = items.single { it.id == note.id }
            assertEquals(note.title, item.title)
            assertEquals(note.body, item.description)
            assertEquals(note.dateAt, item.startAt)
            assertEquals(ApiResult.Success(item), app.calendar.getCalendarItem(note.id))
        }

        val readOnly = ApiResult.Failure(ApiErrorCode.UNSUPPORTED, retryable = false)
        assertEquals(readOnly, app.calendar.updateCalendarItem(second.id, CalendarItemPatch()))
        assertEquals(readOnly, app.calendar.deleteLocalEvent(second.id))
        val updated = app.notes.updateLocalNote(second.id, LocalNotePatch(dateAt = PatchField.Set(null)))
        assertEquals(ApiResult.Success(second.copy(dateAt = null)), updated)
        assertFalse(app.calendar.observeCalendar(range).first().any { it.id == second.id })
        assertEquals(ApiResult.Failure(ApiErrorCode.NOT_FOUND, retryable = false), app.calendar.getCalendarItem(second.id))
        assertEquals(ApiResult.Success(second.copy(dateAt = null)), app.notes.getNote(second.id))
    }
}
