package org.deepmatcha.mad.ui.settings

import org.deepmatcha.mad.contract.CalendarItem

internal val SyncIntervalOptionsMinutes: List<Int> = listOf(15, 30, 60, 180, 360)

internal val DueReminderOptionsMinutes: List<Int> = listOf(10, 30, 60, 180, 1440)

/**
 * Formats an auto-sync interval (in minutes, minimum 15) for the Settings UI.
 */
internal fun formatSyncInterval(minutes: Int): String = when {
    minutes == 60 -> "1 hour"
    minutes > 60 && minutes % 60 == 0 -> "${minutes / 60} hours"
    else -> "$minutes min"
}

/**
 * Formats a due-reminder lead time (in minutes) for the Settings UI.
 */
internal fun formatDueReminderOffset(minutes: Int): String = when {
    minutes == 1440 -> "1 day before"
    minutes > 1440 && minutes % 1440 == 0 -> "${minutes / 1440} days before"
    minutes == 60 -> "1 hour before"
    minutes > 60 && minutes % 60 == 0 -> "${minutes / 60} hours before"
    else -> "$minutes min before"
}

/**
 * Filters out completed calendar items when the user disabled "Show completed items".
 * Items with `completed == null` or `completed == false` remain visible.
 */
internal fun filterCompletedCalendarItems(
    items: List<CalendarItem>,
    showCompleted: Boolean,
): List<CalendarItem> =
    if (showCompleted) items else items.filter { it.completed != true }
