package org.deepmatcha.mad.backend.school

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.FileInfo
import org.deepmatcha.mad.contract.KstMoment
import org.deepmatcha.mad.contract.Provider
import org.deepmatcha.mad.contract.Resource
import org.deepmatcha.mad.contract.ResourceKind
import org.deepmatcha.mad.contract.SourceRef

/**
 * Built-in synthetic school data for development builds. Every course, assignment, notice, file and
 * lecture here is invented. URLs point to example.com so that "open original" flows can be exercised
 * without contacting eClass. Dates are relative to the first sync day so that Home and Weekly
 * always have upcoming work to show.
 *
 * Edge cases for UI work: an assignment and a notice without an original link, a notice without a
 * body, an assignment that is already open and one that opens later, an all-day due date, a past
 * completed assignment, and a course with no assignments or resources.
 */
internal class SyntheticSchoolSource(private val clock: Clock = Clock.systemUTC()) : SchoolAssignmentSource {
    override suspend fun fetchChanges(
        externalCourseId: String,
        checkpoint: AssignmentCheckpoint?,
    ): ApiResult<AssignmentDelta> {
        if (courses.none { it.externalId == externalCourseId }) {
            return ApiResult.Failure(ApiErrorCode.NOT_FOUND, retryable = false)
        }
        val upserts = if (checkpoint == CHECKPOINT) emptyList() else assignments(externalCourseId, today())
        return ApiResult.Success(AssignmentDelta(upserts, emptySet(), CHECKPOINT))
    }

    private fun today(): LocalDate = LocalDate.now(clock.withZone(SEOUL))

    companion object {
        /** Bump when the assignment fixtures change so that existing installs receive them. */
        private val CHECKPOINT = AssignmentCheckpoint("2")
        private val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
        private const val WEB = "https://example.com/eclass"
        private val PUBLISHED: Instant = Instant.parse("2026-12-01T00:00:00Z")

        val courses = listOf(
            course("sample-networks", "컴퓨터 네트워크"),
            course("sample-databases", "데이터베이스"),
            // No assignments or resources, for empty states.
            course("sample-mobile", "모바일 앱 개발"),
        )

        private fun course(id: String, name: String) =
            SchoolCourseRecord(id, name, url = "$WEB/courses/$id", remoteUpdatedAt = PUBLISHED)

        internal fun assignments(courseId: String, today: LocalDate): List<SchoolAssignmentRecord> = when (courseId) {
            "sample-networks" -> listOf(
                assignment(
                    courseId, "sample-packet", "Packet capture lab",
                    description = "Capture a TCP handshake with Wireshark and explain each flag in a short report.",
                    format = "PDF report", method = "Upload on eClass",
                    grading = "Capture accuracy 40%, explanation 40%, formatting 20%",
                    available = KstMoment(today.minusDays(5), LocalTime.of(9, 0)),
                    due = KstMoment(today.plusDays(2), LocalTime.of(23, 59)),
                ),
                assignment(
                    courseId, "sample-routing", "Routing table quiz",
                    description = "Online quiz on longest-prefix matching. Opens later this week.",
                    format = "Online quiz", method = "Submit on eClass",
                    available = KstMoment(today.plusDays(3), LocalTime.of(9, 0)),
                    due = KstMoment(today.plusDays(5), LocalTime.of(18, 0)),
                ),
            )
            "sample-databases" -> listOf(
                assignment(
                    courseId, "sample-schema", "Schema design draft",
                    description = "Draw an ER diagram for a library system and convert it to tables.",
                    format = "PDF or image", method = "Upload on eClass",
                    grading = "Normalization 50%, completeness 30%, clarity 20%",
                    due = KstMoment(today.plusDays(1), null),
                    hasUrl = false,
                ),
                assignment(
                    courseId, "sample-sql", "SQL practice set",
                    description = "Solve ten join and aggregation queries on the sample dataset.",
                    format = "SQL file", method = "Upload on eClass",
                    due = KstMoment(today.minusDays(2), LocalTime.of(23, 59)),
                    completed = true,
                ),
            )
            else -> emptyList()
        }

        /**
         * Notices, files and lectures for one course. [localCourseId] is the app's course ID and
         * [externalCourseId] the synthetic school ID.
         */
        internal fun resources(localCourseId: String, externalCourseId: String): List<Resource> = when (externalCourseId) {
            "sample-networks" -> listOf(
                notice(localCourseId, externalCourseId, "n1", "Lab room change",
                    "From next week the lab session moves to room 310. Bring your laptop and charger."),
                file(localCourseId, externalCourseId, "f1", "Week 12 slides - Transport layer", "week12-transport.pdf",
                    "application/pdf", 2_457_600),
                lecture(localCourseId, externalCourseId, "l1", "Week 12 lecture - TCP congestion control",
                    "Recorded lecture, 48 minutes."),
            )
            "sample-databases" -> listOf(
                notice(localCourseId, externalCourseId, "n1", "Midterm results posted",
                    "Midterm scores are available. Office hours for questions are on Thursday afternoon."),
                // A notice with no body and no original link
                notice(localCourseId, externalCourseId, "n2", "No class next Tuesday", null, hasUrl = false),
                file(localCourseId, externalCourseId, "f1", "Sample dataset", "library-sample.zip",
                    "application/zip", 830_000),
                file(localCourseId, externalCourseId, "f2", "Normalization cheat sheet", "normalization.pdf",
                    "application/pdf", 412_000),
            )
            else -> emptyList()
        }

        private fun assignment(
            courseId: String,
            id: String,
            title: String,
            description: String,
            format: String,
            method: String,
            grading: String? = null,
            available: KstMoment? = null,
            due: KstMoment?,
            completed: Boolean = false,
            hasUrl: Boolean = true,
        ) = SchoolAssignmentRecord(
            externalId = id,
            url = if (hasUrl) "$WEB/courses/$courseId/assignments/$id" else null,
            remoteUpdatedAt = PUBLISHED,
            title = title,
            description = description,
            submissionFormat = format,
            submissionMethod = method,
            gradingCriteria = grading,
            availableAt = available,
            dueAt = due,
            schoolCompleted = completed,
        )

        private fun notice(
            local: String,
            external: String,
            id: String,
            title: String,
            body: String?,
            hasUrl: Boolean = true,
        ) = Resource(
            id = "notice:$local:$id",
            courseId = local,
            kind = ResourceKind.NOTICE,
            title = title,
            contentText = body,
            source = SourceRef(
                Provider.SCHOOL, "$external-$id",
                if (hasUrl) "$WEB/courses/$external/announcements/$id" else null, PUBLISHED,
            ),
            fileInfo = null,
        )

        private fun file(
            local: String,
            external: String,
            id: String,
            title: String,
            name: String,
            mime: String,
            size: Long,
        ): Resource {
            val url = "$WEB/courses/$external/files/$id"
            return Resource(
                id = "file:$local:$id",
                courseId = local,
                kind = ResourceKind.FILE,
                title = title,
                contentText = null,
                source = SourceRef(Provider.SCHOOL, "$external-$id", url, PUBLISHED),
                fileInfo = FileInfo(name, mime, size, PUBLISHED, "$url/download", null),
            )
        }

        private fun lecture(local: String, external: String, id: String, title: String, body: String) = Resource(
            id = "lecture:$local:$id",
            courseId = local,
            kind = ResourceKind.LECTURE,
            title = title,
            contentText = body,
            source = SourceRef(Provider.SCHOOL, "$external-$id", "$WEB/courses/$external/modules/$id", PUBLISHED),
            fileInfo = null,
        )
    }
}

/**
 * Adds the synthetic courses and their notices, files and lectures. Existing resources keep their
 * hidden and completed state, and user-created data is never touched.
 */
internal suspend fun SchoolStore.seedSyntheticSchool(): ApiResult<Unit> {
    val courses = upsertCourses(SyntheticSchoolSource.courses)
    if (courses is ApiResult.Failure) return courses
    return update { state ->
        val seeded = state.courses.values.flatMap { stored ->
            val course = stored.course
            SyntheticSchoolSource.resources(course.id, course.source.externalId.orEmpty())
        }
        val missing = seeded.filter { it.id !in state.planner.notices }
        if (missing.isEmpty()) return@update state to ApiResult.Success(Unit)
        val notices = state.planner.notices + missing.associateBy { it.id }
        state.copy(planner = state.planner.copy(notices = notices)) to ApiResult.Success(Unit)
    }
}
