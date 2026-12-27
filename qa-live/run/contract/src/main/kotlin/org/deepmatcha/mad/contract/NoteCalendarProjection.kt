package org.deepmatcha.mad.contract

/**
 * Local notes with a date appear as read-only deadlines in calendar lists.
 * The note stays in NotesRepository; this is not a separately stored event.
 * Hidden, undated, and school-derived notes are not projected here.
 */
fun NoteItem.asCalendarDeadline(): CalendarItem? {
    val due = dateAt ?: return null
    if (kind != NoteKind.LOCAL || hidden) return null
    return CalendarItem(
        id = id,
        origin = Origin.USER,
        kind = CalendarKind.ASSIGNMENT,
        title = title,
        description = body,
        startAt = due,
        endAt = null,
        courseId = courseId,
        assignmentId = null,
        classMode = null,
        location = null,
        timetableEntryId = null,
        completed = completed,
        hidden = hidden,
        source = null,
    )
}
