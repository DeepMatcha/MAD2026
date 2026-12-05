package org.deepmatcha.mad.ui.notes

import org.deepmatcha.mad.contract.KstMoment
import org.deepmatcha.mad.contract.LocalNotePatch
import org.deepmatcha.mad.contract.NoteItem
import org.deepmatcha.mad.contract.PatchField
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val NoteShortDateFormat: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)

internal val NoteDayDateFormat: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH)

internal val NoteTimeFormat: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

/**
 * Formats a note's optional deadline for list headers and detail views.
 * Examples: "Dec 5 · 14:00" when a time is set, "Dec 5" when date-only, null when unset.
 */
internal fun formatNoteDateTime(moment: KstMoment?): String? {
    if (moment == null) return null
    val dateLabel = moment.date.format(NoteShortDateFormat)
    val time = moment.time ?: return dateLabel
    return "$dateLabel · ${time.format(NoteTimeFormat)}"
}

/**
 * Formats the selected date and optional time for the note editor header.
 */
internal fun formatNoteEditorDateTime(date: LocalDate?, time: LocalTime?): String {
    if (date == null) return "No date"
    val dateLabel = date.format(NoteDayDateFormat)
    val effectiveTime = resolveEffectiveNoteTime(date, time) ?: return dateLabel
    return "$dateLabel · ${effectiveTime.format(NoteTimeFormat)}"
}

/**
 * Ensures clearing a note's date also clears its time.
 */
internal fun resolveEffectiveNoteTime(date: LocalDate?, time: LocalTime?): LocalTime? =
    if (date == null) null else time

/**
 * Builds a [LocalNotePatch] for editing an existing local note.
 * Keeps [LocalNotePatch.folderId] as [PatchField.Unset] when the folder did not change.
 */
internal fun buildLocalNotePatch(
    original: NoteItem,
    title: String,
    body: String,
    folderId: String?,
    date: LocalDate?,
    time: LocalTime?,
): LocalNotePatch {
    val effectiveTime = resolveEffectiveNoteTime(date, time)
    return LocalNotePatch(
        title = PatchField.Set(title.trim()),
        body = PatchField.Set(body.trim().takeIf { it.isNotEmpty() }),
        folderId = if (folderId != original.folderId) {
            PatchField.Set(folderId)
        } else {
            PatchField.Unset
        },
        dateAt = PatchField.Set(date?.let { KstMoment(date = it, time = effectiveTime) }),
    )
}
