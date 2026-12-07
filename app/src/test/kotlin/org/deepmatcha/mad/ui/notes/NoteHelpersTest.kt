package org.deepmatcha.mad.ui.notes

import org.deepmatcha.mad.contract.KstMoment
import org.deepmatcha.mad.contract.NoteItem
import org.deepmatcha.mad.contract.NoteKind
import org.deepmatcha.mad.contract.PatchField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class NoteHelpersTest {

    private fun sampleNote(
        folderId: String? = "folder-1",
        dateAt: KstMoment? = KstMoment(LocalDate.of(2026, 12, 5), LocalTime.of(14, 0)),
    ) = NoteItem(
        id = "note-1",
        kind = NoteKind.LOCAL,
        courseId = "course-1",
        folderId = folderId,
        title = "Original",
        body = "Original body",
        dateAt = dateAt,
        completed = false,
        hidden = false,
        link = null,
        source = null,
    )

    @Test
    fun formatNoteDateTimeHandlesTimedDateOnlyAndNull() {
        val date = LocalDate.of(2026, 12, 5)
        assertEquals("Dec 5 · 14:00", formatNoteDateTime(KstMoment(date, LocalTime.of(14, 0))))
        assertEquals("Dec 5 · 09:05", formatNoteDateTime(KstMoment(date, LocalTime.of(9, 5))))
        assertEquals("Dec 5", formatNoteDateTime(KstMoment(date, null)))
        assertNull(formatNoteDateTime(null))
    }

    @Test
    fun formatNoteEditorDateTimeClearsTimeWhenDateIsNull() {
        val date = LocalDate.of(2026, 12, 5)
        val time = LocalTime.of(14, 0)
        assertEquals("Sat, Dec 5 · 14:00", formatNoteEditorDateTime(date, time))
        assertEquals("Sat, Dec 5", formatNoteEditorDateTime(date, null))
        assertEquals("No date", formatNoteEditorDateTime(null, time))
        assertEquals("No date", formatNoteEditorDateTime(null, null))
    }

    @Test
    fun resolveEffectiveNoteTimeDropsTimeWhenDateIsCleared() {
        val date = LocalDate.of(2026, 12, 5)
        val time = LocalTime.of(18, 30)
        assertEquals(time, resolveEffectiveNoteTime(date, time))
        assertNull(resolveEffectiveNoteTime(date, null))
        assertNull(resolveEffectiveNoteTime(null, time))
    }

    @Test
    fun buildLocalNotePatchLeavesFolderUnsetWhenUnchanged() {
        val original = sampleNote(folderId = "folder-1")
        val patch = buildLocalNotePatch(
            original = original,
            title = "  Updated title  ",
            body = "   ",
            folderId = "folder-1",
            date = LocalDate.of(2026, 12, 6),
            time = LocalTime.of(9, 30),
        )

        assertEquals(PatchField.Set("Updated title"), patch.title)
        assertEquals(PatchField.Set(null), patch.body)
        assertEquals(PatchField.Unset, patch.folderId)
        assertEquals(PatchField.Unset, patch.courseId)
        assertEquals(
            PatchField.Set(KstMoment(LocalDate.of(2026, 12, 6), LocalTime.of(9, 30))),
            patch.dateAt,
        )
    }

    @Test
    fun buildLocalNotePatchSetsFolderWhenMovedToAnotherFolderOrUnsorted() {
        val original = sampleNote(folderId = "folder-1")

        val movedToFolder = buildLocalNotePatch(
            original = original,
            title = "Note",
            body = "Body",
            folderId = "folder-2",
            date = LocalDate.of(2026, 12, 5),
            time = null,
        )
        assertEquals(PatchField.Set("folder-2"), movedToFolder.folderId)
        assertEquals(
            PatchField.Set(KstMoment(LocalDate.of(2026, 12, 5), null)),
            movedToFolder.dateAt,
        )

        val movedToUnsorted = buildLocalNotePatch(
            original = original,
            title = "Note",
            body = "Body",
            folderId = null,
            date = null,
            time = LocalTime.of(14, 0),
        )
        assertEquals(PatchField.Set<String?>(null), movedToUnsorted.folderId)
        assertEquals(PatchField.Set<KstMoment?>(null), movedToUnsorted.dateAt)
    }

    @Test
    fun buildLocalNotePatchSetsFolderWhenMovedFromUnsortedToFolder() {
        val unsorted = sampleNote(folderId = null, dateAt = null)
        val patch = buildLocalNotePatch(
            original = unsorted,
            title = "Note",
            body = "Body",
            folderId = "folder-3",
            date = null,
            time = null,
        )
        assertEquals(PatchField.Set("folder-3"), patch.folderId)
    }
}
