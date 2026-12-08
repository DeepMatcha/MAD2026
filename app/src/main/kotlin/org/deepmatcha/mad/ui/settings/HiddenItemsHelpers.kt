package org.deepmatcha.mad.ui.settings

import org.deepmatcha.mad.contract.Assignment
import org.deepmatcha.mad.contract.NoteItem
import org.deepmatcha.mad.contract.NoteKind

internal fun filterHiddenAssignments(assignments: List<Assignment>): List<Assignment> =
    assignments.filter { it.hidden }

internal fun filterHiddenNotices(notes: List<NoteItem>): List<NoteItem> =
    notes.filter { it.kind == NoteKind.SCHOOL_RESOURCE && it.hidden }

internal fun hiddenNoticeTargetId(note: NoteItem): String =
    note.link?.entityId ?: note.id
