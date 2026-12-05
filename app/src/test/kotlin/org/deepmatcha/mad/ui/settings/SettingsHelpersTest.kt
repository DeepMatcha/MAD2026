package org.deepmatcha.mad.ui.settings

import org.deepmatcha.mad.contract.CalendarItem
import org.deepmatcha.mad.contract.CalendarKind
import org.deepmatcha.mad.contract.KstMoment
import org.deepmatcha.mad.contract.Origin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SettingsHelpersTest {

    private fun sampleItem(id: String, completed: Boolean?): CalendarItem = CalendarItem(
        id = id,
        origin = Origin.SCHOOL,
        kind = CalendarKind.ASSIGNMENT,
        title = "Item $id",
        description = null,
        startAt = KstMoment(LocalDate.of(2026, 12, 5), null),
        endAt = null,
        courseId = "course-1",
        assignmentId = "assign-$id",
        classMode = null,
        location = null,
        timetableEntryId = null,
        completed = completed,
        hidden = false,
        source = null,
    )

    @Test
    fun formatSyncIntervalFormatsPresetsAndCustomValues() {
        assertEquals("15 min", formatSyncInterval(15))
        assertEquals("30 min", formatSyncInterval(30))
        assertEquals("1 hour", formatSyncInterval(60))
        assertEquals("3 hours", formatSyncInterval(180))
        assertEquals("6 hours", formatSyncInterval(360))
        assertEquals("45 min", formatSyncInterval(45))
        assertTrue(SyncIntervalOptionsMinutes.all { it >= 15 })
    }

    @Test
    fun formatDueReminderOffsetFormatsPresetsAndCustomValues() {
        assertEquals("10 min before", formatDueReminderOffset(10))
        assertEquals("30 min before", formatDueReminderOffset(30))
        assertEquals("1 hour before", formatDueReminderOffset(60))
        assertEquals("3 hours before", formatDueReminderOffset(180))
        assertEquals("1 day before", formatDueReminderOffset(1440))
        assertEquals("2 days before", formatDueReminderOffset(2880))
        assertEquals("45 min before", formatDueReminderOffset(45))
    }

    @Test
    fun filterCompletedCalendarItemsHidesOnlyCompletedWhenDisabled() {
        val items = listOf(
            sampleItem("open", completed = false),
            sampleItem("done", completed = true),
            sampleItem("neutral", completed = null),
        )

        assertEquals(
            listOf("open", "done", "neutral"),
            filterCompletedCalendarItems(items, showCompleted = true).map { it.id }
        )
        assertEquals(
            listOf("open", "neutral"),
            filterCompletedCalendarItems(items, showCompleted = false).map { it.id }
        )
    }
}
