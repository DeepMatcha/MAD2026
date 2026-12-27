package org.deepmatcha.mad.backend.school

import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.deepmatcha.mad.contract.*

internal class LocalTimetable(private val store: SchoolStore) : TimetableRepository {
    override fun observeTimetableEntries() = store.state.map { state ->
        val now = Instant.now()
        state.planner.timetable.values.filter { state.isCurrentCourse(it.courseId, now) }.sortedWith(compareBy<TimetableEntry> { it.dayOfWeek }.thenBy { it.startTime }.thenBy { it.id })
    }.distinctUntilChanged()

    override suspend fun getTimetableEntry(entryId: String) = store.state.value.planner.timetable[entryId].orNotFound()

    override suspend fun createTimetableEntry(input: TimetableEntryInput) = store.update { state ->
        state.save(input.asEntry())
    }

    override suspend fun importTimetableEntries(inputs: List<TimetableEntryInput>) =
        store.update { it.importEntries(inputs, Instant.now()) }

    internal suspend fun importCauCourse(course: StoredCourse, lecture: CauLecture, now: () -> Instant) = store.update { state ->
        val current = now()
        if (!state.canRegisterCauCourse(course, lecture.term, current)) return@update state to ApiResult.Success(0)
        val title = lecture.title.cauCourseSearchKey()
        val independent = state.planner.timetable.values.filter { entry ->
            entry.courseId == null && entry.overlaps(lecture.term) && entry.title.cauCourseSearchKey() == title
        }
        val missing = lecture.entries(course.course.id).filterNot { input ->
            independent.any { it.dayOfWeek == input.dayOfWeek && it.startTime == input.startTime && it.endTime == input.endTime }
        }
        val (updated, result) = if (missing.isEmpty()) state to ApiResult.Success(0) else state.importEntries(missing, current)
        if (result !is ApiResult.Success) return@update state to result
        val imported = state.planner.cauTimetableImportedTerms.orEmpty() + (course.course.id to lecture.term.key)
        updated.copy(planner = updated.planner.copy(cauTimetableImportedTerms = imported)) to result
    }

    private fun SchoolState.importEntries(inputs: List<TimetableEntryInput>, now: Instant): Pair<SchoolState, ApiResult<Int>> {
        if (inputs.isEmpty()) return this to invalid()
        val entries = inputs.distinct().map { it.asEntry() }
        for (entry in entries) {
            val failure = validate(entry)
            if (failure != null) return this to failure
            if (!isCurrentCourse(entry.courseId, now)) return this to notFound()
        }
        val existing = planner.timetable
        val additions = entries.filterNot { candidate ->
            existing.values.any { candidate.copy(id = it.id) == it }
        }
        return copy(planner = planner.copy(timetable = existing + additions.associateBy { it.id })) to
            ApiResult.Success(additions.size)
    }

    override suspend fun updateTimetableEntry(entryId: String, patch: TimetableEntryPatch) = store.update { state ->
        val old = state.planner.timetable[entryId] ?: return@update state to notFound()
        state.save(old.copy(courseId = patch.courseId.or(old.courseId), title = patch.title.or(old.title),
            dayOfWeek = patch.dayOfWeek.or(old.dayOfWeek), startTime = patch.startTime.or(old.startTime),
            endTime = patch.endTime.or(old.endTime), location = patch.location.or(old.location),
            validFrom = patch.validFrom.or(old.validFrom), validUntil = patch.validUntil.or(old.validUntil)))
    }

    override suspend fun deleteTimetableEntry(entryId: String) = store.update { state ->
        if (entryId !in state.planner.timetable) return@update state to notFound()
        state.copy(planner = state.planner.copy(timetable = state.planner.timetable - entryId)) to ApiResult.Success(Unit)
    }

    private fun SchoolState.save(entry: TimetableEntry): Pair<SchoolState, ApiResult<TimetableEntry>> {
        validate(entry)?.let { return this to it }
        val next = planner.copy(timetable = planner.timetable + (entry.id to entry))
        return copy(planner = next) to ApiResult.Success(entry)
    }

    private fun SchoolState.validate(entry: TimetableEntry): ApiResult.Failure? {
        val from = entry.validFrom
        val until = entry.validUntil
        if (entry.title.isBlank() || entry.endTime <= entry.startTime ||
            (from != null && until != null && from > until)) return invalid()
        if (entry.courseId != null && entry.courseId !in courses) return notFound()
        return null
    }

    private fun TimetableEntryInput.asEntry() =
        TimetableEntry(newId(), courseId, title, dayOfWeek, startTime, endTime, location, validFrom, validUntil)
}

internal fun TimetableEntry.occurrences(range: DateRange): List<CalendarItem> {
    val first = maxOf(range.from, validFrom ?: range.from)
    val last = minOf(range.to, validUntil ?: range.to)
    val weekdayOffset = (dayOfWeek.value - first.dayOfWeek.value + 7) % 7
    if (last.toEpochDay() - first.toEpochDay() < weekdayOffset) return emptyList()
    return generateSequence(first.plusDays(weekdayOffset.toLong())) { date ->
        if (last.toEpochDay() - date.toEpochDay() >= 7) date.plusWeeks(1) else null
    }.map { occurrence(it) }.toList()
}

internal fun SchoolState.timetableOccurrence(itemId: String): CalendarItem? {
    if (':' !in itemId) return null
    val entry = planner.timetable[itemId.substringBefore(':')] ?: return null
    val date = runCatching { LocalDate.parse(itemId.substringAfter(':')) }.getOrNull() ?: return null
    return entry.occurrences(DateRange(date, date)).firstOrNull()
}

private fun TimetableEntry.occurrence(date: LocalDate) = CalendarItem(
    id = "$id:$date",
    origin = Origin.USER,
    kind = CalendarKind.CLASS,
    title = title,
    description = null,
    startAt = KstMoment(date, startTime),
    endAt = KstMoment(date, endTime),
    courseId = courseId,
    assignmentId = null,
    classMode = null,
    location = location,
    timetableEntryId = id,
    completed = null,
    hidden = false,
    source = null,
)
