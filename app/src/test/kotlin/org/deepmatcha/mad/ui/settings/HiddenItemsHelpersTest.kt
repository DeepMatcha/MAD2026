package org.deepmatcha.mad.ui.settings

import org.deepmatcha.mad.contract.Assignment
import org.deepmatcha.mad.contract.NoteItem
import org.deepmatcha.mad.contract.NoteKind
import org.deepmatcha.mad.contract.NoteLink
import org.deepmatcha.mad.contract.NoteLinkedKind
import org.junit.Assert.assertEquals
import org.junit.Test

class HiddenItemsHelpersTest {

    private fun assignment(id: String, hidden: Boolean) = Assignment(
        id = id,
        courseId = "course-1",
        title = "Assignment $id",
        description = null,
        submissionFormat = null,
        submissionMethod = null,
        gradingCriteria = null,
        availableAt = null,
        dueAt = null,
        schoolCompleted = false,
        userCompleted = false,
        hidden = hidden,
        source = null,
    )

    private fun note(
        id: String,
        kind: NoteKind,
        hidden: Boolean,
        linkEntityId: String? = null,
    ) = NoteItem(
        id = id,
        kind = kind,
        courseId = "course-1",
        folderId = "folder-1",
        title = "Note $id",
        body = null,
        dateAt = null,
        completed = false,
        hidden = hidden,
        link = linkEntityId?.let { NoteLink(NoteLinkedKind.RESOURCE, it) },
        source = null,
    )

    @Test
    fun filterHiddenAssignmentsReturnsOnlyHiddenItems() {
        val list = listOf(
            assignment("a1", hidden = false),
            assignment("a2", hidden = true),
            assignment("a3", hidden = true),
        )
        assertEquals(listOf("a2", "a3"), filterHiddenAssignments(list).map { it.id })
    }

    @Test
    fun filterHiddenNoticesReturnsOnlyHiddenSchoolResources() {
        val list = listOf(
            note("n1", NoteKind.SCHOOL_RESOURCE, hidden = true),
            note("n2", NoteKind.SCHOOL_RESOURCE, hidden = false),
            note("n3", NoteKind.SCHOOL_ASSIGNMENT, hidden = true),
            note("n4", NoteKind.LOCAL, hidden = true),
        )
        assertEquals(listOf("n1"), filterHiddenNotices(list).map { it.id })
    }

    @Test
    fun hiddenNoticeTargetIdPrefersLinkedEntityId() {
        val linked = note("note-1", NoteKind.SCHOOL_RESOURCE, hidden = true, linkEntityId = "res-1")
        val direct = note("res-2", NoteKind.SCHOOL_RESOURCE, hidden = true, linkEntityId = null)

        assertEquals("res-1", hiddenNoticeTargetId(linked))
        assertEquals("res-2", hiddenNoticeTargetId(direct))
    }
}
