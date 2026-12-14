package org.deepmatcha.mad.demo

import org.deepmatcha.mad.contract.CalendarKind
import org.deepmatcha.mad.contract.PatchField
import org.deepmatcha.mad.contract.LocalNotePatch
import org.deepmatcha.mad.contract.LocalNoteInput
import org.deepmatcha.mad.contract.KstMoment
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.DateRange
import org.deepmatcha.mad.contract.NoteKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoMadDependenciesTest {
    @Test
    fun sampleNoticeAndPendingDeadlineStayAlignedAcrossTheYearBoundary() = runBlocking {
        val fixtures = DemoFixtures(LocalDate.of(2026, 12, 30))
        val notice = fixtures.resources.maxBy { requireNotNull(it.publishedAt) }
        val change = fixtures.pending
        val task = fixtures.assignments.single { it.id == change.itemId }
        assertEquals("dueAt", change.field)
        assertEquals(task.courseId, notice.courseId)
        val body = requireNotNull(notice.contentText)
        assertTrue(body.contains(task.title))
        for (raw in listOf(change.oldValue, change.newValue)) {
            val moment = LocalDateTime.parse(raw)
            assertTrue(body.contains(moment.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH))))
            assertTrue(body.contains(moment.toLocalTime().toString()))
        }
    }

    @Test
    fun reviewingTheSampleDeadlineUpdatesTheSameAssignmentAcrossNotesAndCalendarOnlyOnApproval() = runBlocking {
        for (approve in listOf(false, true)) {
            val demo = DemoMadDependencies.create()
            val change = demo.calendar.observePendingChanges().first().single()
            val id = change.itemId
            suspend fun due() = demo.school.observeAssignments().first().single { it.id == id }.dueAt
            fun moment(raw: String?) = LocalDateTime.parse(raw).let { KstMoment(it.toLocalDate(), it.toLocalTime()) }
            val old = moment(change.oldValue)
            val new = moment(change.newValue)
            assertEquals(old, due())
            assertEquals(ApiResult.Success(Unit), demo.calendar.resolvePendingChange(change.id, approve))
            val expected = if (approve) new else old
            assertEquals(expected, due())
            val items = demo.calendar.observeCalendar(DateRange(old.date, new.date)).first()
            assertEquals(expected, items.single { it.assignmentId == id }.startAt)
            assertEquals(expected, demo.notes.observeNotes().first().single { it.link?.entityId == id }.dateAt)
            assertTrue(demo.calendar.observePendingChanges().first().isEmpty())
            assertTrue(demo.calendar.resolvePendingChange(change.id, !approve) is ApiResult.Failure)
            assertEquals(expected, due())
        }
    }

    @Test
    fun assignmentCompletionAndVisibilityAreSharedWithNotes() = runBlocking {
        val demo = DemoMadDependencies.create()
        val note = demo.notes.observeNotes().first().first {
            it.kind == NoteKind.SCHOOL_ASSIGNMENT && !it.completed
        }
        val assignmentId = checkNotNull(note.link).entityId
        val changed = demo.notes.setNoteCompleted(note.id, true)

        assertTrue(changed is ApiResult.Success && changed.data.completed)
        assertTrue(demo.school.observeAssignments().first().single { it.id == assignmentId }.completed)

        assertEquals(ApiResult.Success(Unit), demo.school.setSchoolItemHidden(note.id, true))
        assertFalse(demo.notes.observeNotes().first().any { it.id == note.id })
        assertTrue(demo.notes.observeNotes(includeHidden = true).first().single { it.id == note.id }.hidden)
    }

    @Test
    fun userNoteCalendarProjectionSupportsLookupAndUpdates() = runBlocking {
        val demo = DemoMadDependencies.create()
        val today = LocalDate.now(ZoneId.of("Asia/Seoul"))
        val range = DateRange(today, today)
        val note = (demo.notes.createLocalNote(LocalNoteInput(
            "My note", "Review this", null, null, KstMoment(today, null)
        )) as ApiResult.Success<org.deepmatcha.mad.contract.NoteItem>).data
        val item = demo.calendar.observeCalendar(range, includeCompleted = true).first().single { it.id == note.id }
        assertEquals(CalendarKind.ASSIGNMENT, item.kind)
        assertEquals(ApiResult.Success(item), demo.calendar.getCalendarItem(note.id))
        demo.notes.updateLocalNote(note.id, LocalNotePatch(title = PatchField.Set("Updated")))
        assertEquals("Updated", (demo.calendar.getCalendarItem(note.id) as ApiResult.Success<org.deepmatcha.mad.contract.CalendarItem>).data.title)
        demo.notes.deleteLocalNote(note.id)
        assertFalse(demo.calendar.observeCalendar(range, includeCompleted = true).first().any { it.id == note.id })
    }

    @Test
    fun demoCalendarIncludesBothOverlappingWeekendClasses() = runBlocking {
        val demo = DemoMadDependencies.create()
        val saturday = LocalDate.now(ZoneId.of("Asia/Seoul")).with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
        val occurrences = demo.calendar.observeCalendar(DateRange(saturday, saturday)).first()
            .filter { it.timetableEntryId != null }

        assertEquals(2, occurrences.size)
        assertEquals(2, occurrences.map { it.id }.distinct().size)
        assertEquals(ApiResult.Success(occurrences.first()), demo.calendar.getCalendarItem(occurrences.first().id))
    }

    @Test
    fun previewsKeepDateOnlyDeadlinesAndUndatedNotes() = runBlocking {
        val demo = DemoMadDependencies.create()
        val assignment = demo.school.observeAssignments().first().single { it.schoolCompleted }
        val note = demo.notes.observeNotes().first().first { it.kind == NoteKind.LOCAL }

        assertNull(checkNotNull(assignment.dueAt).time)
        assertNull(note.dateAt)
    }
}
