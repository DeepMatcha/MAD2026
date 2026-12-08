package org.deepmatcha.mad.ui.tasks

import org.deepmatcha.mad.contract.KstMoment
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val TaskKstZone: ZoneId = ZoneId.of("Asia/Seoul")

private val AvailabilityDateFormat: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)

private val AvailabilityTimeFormat: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

/**
 * Formats an assignment's optional availability moment relative to KST [now].
 * Examples: "Opens Dec 11 · 09:00", "Opened Dec 3 · 09:00", or date-only when time is null.
 */
internal fun formatAssignmentAvailability(
    availableAt: KstMoment?,
    now: LocalDateTime = LocalDateTime.now(TaskKstZone),
): String? {
    if (availableAt == null) return null
    val isFuture = if (availableAt.time != null) {
        LocalDateTime.of(availableAt.date, availableAt.time).isAfter(now)
    } else {
        availableAt.date.isAfter(now.toLocalDate())
    }
    val prefix = if (isFuture) "Opens" else "Opened"
    val dateLabel = availableAt.date.format(AvailabilityDateFormat)
    val timeLabel = availableAt.time?.format(AvailabilityTimeFormat)
    return if (timeLabel != null) {
        "$prefix $dateLabel · $timeLabel"
    } else {
        "$prefix $dateLabel"
    }
}
