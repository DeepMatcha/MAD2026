package org.deepmatcha.mad.backend.school

import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.TimetableEntry

private val sectionSuffix = Regex("""\s*\(?(\d{1,3})\s*분반\)?\s*$""")
private val languageSuffix = Regex("""\s*\(영어[A-Z]?강의\)\s*$""")

class CauCourseName(name: String) {
    val title: String = name.replace(sectionSuffix, "").trim()
    private val section = sectionSuffix.find(name)?.groupValues?.get(1)?.toIntOrNull()
    private val key = title.cauCourseSearchKey()

    fun matches(lecture: CauLecture): Boolean = key == lecture.title.cauCourseSearchKey() &&
        (section == null || section == lecture.section.toIntOrNull())
}

internal fun String.cauCourseSearchKey(): String = replace(languageSuffix, "").filterNot(Char::isWhitespace).lowercase()

internal suspend fun CauTimetable.registerSyncedCourses(store: SchoolStore) {
    withTimeoutOrNull(25_000) {
        val state = store.state.value
        val current = now()
        val candidates = state.courses.values.filter { course ->
            val key = course.cauTermKey
            key != null && canRegisterRosterCourse(state, course, key, current)
        }
        if (candidates.isEmpty()) return@withTimeoutOrNull
        val term = (currentTerm() as? ApiResult.Success)?.data ?: return@withTimeoutOrNull
        val timetable = LocalTimetable(store)
        for (course in candidates) {
            if (!store.state.value.canRegisterCauCourse(course, term, now())) continue
            val name = CauCourseName(course.course.name)
            val query = name.title.replace(languageSuffix, "").trim()
            if (!validCauQuery(query)) continue
            val responses = coroutineScope {
                CauCampus.entries.map { campus ->
                    async { lectures(term, campus, query, includeFlexible = true) }
                }.awaitAll()
            }
            if (responses.any { it is ApiResult.Failure }) continue
            val lecture = responses.flatMap { (it as? ApiResult.Success)?.data.orEmpty() }
                .filter(name::matches).singleOrNull() ?: continue
            if (lecture.meetings.isEmpty()) continue
            timetable.importCauCourse(course, lecture, ::now)
        }
    }
}

private fun canRegisterRosterCourse(state: SchoolState, course: StoredCourse, key: String, now: Instant): Boolean {
    val saved = state.courses[course.course.id] ?: return false
    return state.activeCourseExternalIds != null && saved.course.syncEnabled && saved.cauTermKey == key &&
        saved.course.name == course.course.name && state.isCurrentCourse(saved.course.id, now) &&
        state.planner.cauTimetableImportedTerms?.get(saved.course.id) != key
}

internal fun SchoolState.canRegisterCauCourse(course: StoredCourse, term: CauTerm, now: Instant): Boolean =
    now.atZone(SEOUL).toLocalDate() in term && canRegisterRosterCourse(this, course, term.key, now) &&
        planner.timetable.values.none { it.courseId == course.course.id && it.overlaps(term) }

internal fun TimetableEntry.overlaps(term: CauTerm) =
    (validFrom ?: term.start) <= term.end && (validUntil ?: term.end) >= term.start
