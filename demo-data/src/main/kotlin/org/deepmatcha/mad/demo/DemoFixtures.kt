package org.deepmatcha.mad.demo

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.UUID
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.Assignment
import org.deepmatcha.mad.contract.CalendarItem
import org.deepmatcha.mad.contract.CalendarKind
import org.deepmatcha.mad.contract.ClassMode
import org.deepmatcha.mad.contract.Course
import org.deepmatcha.mad.contract.Evidence
import org.deepmatcha.mad.contract.ExtractedItem
import org.deepmatcha.mad.contract.ExtractedKind
import org.deepmatcha.mad.contract.FolderKind
import org.deepmatcha.mad.contract.KstMoment
import org.deepmatcha.mad.contract.NoteFolder
import org.deepmatcha.mad.contract.NoteItem
import org.deepmatcha.mad.contract.NoteKind
import org.deepmatcha.mad.contract.NoteLink
import org.deepmatcha.mad.contract.NoteLinkedKind
import org.deepmatcha.mad.contract.Origin
import org.deepmatcha.mad.contract.PendingChange
import org.deepmatcha.mad.contract.Provider
import org.deepmatcha.mad.contract.Resource
import org.deepmatcha.mad.contract.ResourceKind
import org.deepmatcha.mad.contract.ReviewItem
import org.deepmatcha.mad.contract.ReviewReason
import org.deepmatcha.mad.contract.ReviewStatus
import org.deepmatcha.mad.contract.SourceRef
import org.deepmatcha.mad.contract.SyncState
import org.deepmatcha.mad.contract.SyncStatus
import org.deepmatcha.mad.contract.TimetableEntry

internal class DemoFixtures(val today: LocalDate) {
    private val checkedAt = Instant.now().minusSeconds(2_400)
    val idle = SyncStatus(SyncState.IDLE, null, null, null)
    val successful = SyncStatus(SyncState.SUCCESS, checkedAt, checkedAt, null)
    val unavailable = SyncStatus(SyncState.FAILED, checkedAt, null, ApiErrorCode.SOURCE_UNAVAILABLE)
    val partial = SyncStatus(SyncState.PARTIAL_SUCCESS, checkedAt, checkedAt, ApiErrorCode.SOURCE_UNAVAILABLE)

    private val androidCourse = Course(
        id("course-android"), "Mobile App Development", schoolSource("courses/10"), true, successful,
    )
    private val dataCourse = Course(
        id("course-data"), "Database", schoolSource("courses/20"), true, unavailable,
    )
    private val oopCourse = Course(
        id("course-oop"), "Object-Oriented Programming", schoolSource("courses/30"), true, successful,
    )
    private val miningCourse = Course(
        id("course-mining"), "Text Mining", schoolSource("courses/40"), true, successful,
    )
    private val securityCourse = Course(
        id("course-security"), "Information Security", schoolSource("courses/50"), true, successful,
    )
    private val mathCourse = Course(
        id("course-math"), "Discrete Mathematics", schoolSource("courses/60"), true, successful,
    )
    private val capstoneCourse = Course(
        id("course-capstone"), "Capstone Design", schoolSource("courses/70"), true, successful,
    )
    val courses = listOf(
        androidCourse, dataCourse, oopCourse, miningCourse, securityCourse, mathCourse, capstoneCourse,
    )

    // 이번 주(월~일)에 고정한 예시. 주간 시간표에서 여러 경우를 한 번에 볼 수 있게 한다.
    private val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    private fun weekday(day: DayOfWeek): LocalDate = monday.plusDays((day.value - 1).toLong())

    private fun weeklyAssignment(
        name: String,
        course: Course,
        title: String,
        day: DayOfWeek,
        time: LocalTime?,
    ) = Assignment(
        id = id("assignment-$name"),
        courseId = course.id,
        title = title,
        description = null,
        submissionFormat = null,
        submissionMethod = null,
        gradingCriteria = null,
        availableAt = null,
        dueAt = KstMoment(weekday(day), time),
        schoolCompleted = false,
        userCompleted = false,
        hidden = false,
        source = schoolSource("courses/${course.source.externalId}/assignments/$name"),
    )

    private fun weeklyEvent(
        name: String,
        title: String,
        from: DayOfWeek,
        to: DayOfWeek,
    ) = CalendarItem(
        id = id("event-$name"),
        origin = Origin.USER,
        kind = CalendarKind.EVENT,
        title = title,
        description = null,
        startAt = KstMoment(weekday(from), null),
        endAt = KstMoment(weekday(to), null),
        courseId = null,
        assignmentId = null,
        classMode = null,
        location = null,
        timetableEntryId = null,
        completed = null,
        hidden = false,
        source = null,
    )

    private fun weeklyLecture(
        name: String,
        course: Course,
        title: String,
        day: DayOfWeek,
        start: LocalTime,
        end: LocalTime,
        mode: ClassMode,
    ) = CalendarItem(
        id = id("lecture-$name"),
        origin = Origin.SCHOOL,
        kind = CalendarKind.LECTURE,
        title = title,
        description = null,
        startAt = KstMoment(weekday(day), start),
        endAt = KstMoment(weekday(day), end),
        courseId = course.id,
        assignmentId = null,
        classMode = mode,
        location = null,
        timetableEntryId = null,
        completed = null,
        hidden = false,
        source = schoolSource("courses/${course.source.externalId}/lectures/$name"),
    )

    private val originalDue = KstMoment(today.plusDays(1), LocalTime.of(18, 0))
    val revisedDue = originalDue.copy(date = originalDue.date.plusDays(1))
    private val prototypeId = id("assignment-android")
    private val prototypeTitle = "App Prototype Submission"
    private val noticeDate = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)

    val assignments = listOf(
        Assignment(
            id = prototypeId,
            courseId = androidCourse.id,
            title = prototypeTitle,
            description = "Submit your project files and a short guide to running the app. Test the installation on a second device before uploading.",
            submissionFormat = "One ZIP file per team",
            submissionMethod = "eClass assignment submission",
            gradingCriteria = "Working prototype and clear setup instructions",
            availableAt = KstMoment(today.minusDays(2), LocalTime.of(9, 0)),
            dueAt = originalDue,
            schoolCompleted = false,
            userCompleted = false,
            hidden = false,
            source = schoolSource("courses/10/assignments/1"),
        ),
        Assignment(
            id = id("assignment-data"),
            courseId = dataCourse.id,
            title = "SQL Practice Problems",
            description = null,
            submissionFormat = null,
            submissionMethod = null,
            gradingCriteria = null,
            availableAt = null,
            dueAt = KstMoment(today.plusDays(1), null),
            schoolCompleted = true,
            userCompleted = false,
            hidden = false,
            source = schoolSource("courses/20/assignments/2"),
        ),
        // 수업 시간과 겹치는 마감 (칸을 절반씩 나누는 경우)
        weeklyAssignment("db-homework", dataCourse, "DB Assignment", DayOfWeek.MONDAY, LocalTime.of(11, 45)),
        weeklyAssignment("lab7", androidCourse, "Lab 7", DayOfWeek.FRIDAY, LocalTime.of(13, 30)),
        // 시각이 있는 마감
        weeklyAssignment("oop-homework", oopCourse, "OOP Assignment", DayOfWeek.TUESDAY, LocalTime.of(13, 0)),
        weeklyAssignment("tm-report", miningCourse, "TM Report", DayOfWeek.WEDNESDAY, LocalTime.of(15, 0)),
        weeklyAssignment("security-quiz", securityCourse, "Security Quiz", DayOfWeek.THURSDAY, LocalTime.of(13, 30)),
        weeklyAssignment("security-homework", securityCourse, "Security Assignment", DayOfWeek.THURSDAY, LocalTime.of(23, 59)),
        weeklyAssignment("capstone-report", capstoneCourse, "Capstone Midterm Report", DayOfWeek.SATURDAY, LocalTime.of(20, 0)),
        weeklyAssignment("tm-quiz", miningCourse, "TM Quiz", DayOfWeek.SUNDAY, LocalTime.of(22, 0)),
        // 날짜만 있는 마감 (종일 칸)
        weeklyAssignment("dm-homework", mathCourse, "DM Assignment", DayOfWeek.WEDNESDAY, null),
        weeklyAssignment("oop-lab-report", oopCourse, "OOP Lab Report", DayOfWeek.FRIDAY, null),
    )

    private val notice = Resource(
        id = id("notice-android"),
        courseId = androidCourse.id,
        kind = ResourceKind.NOTICE,
        title = "Presentation Group Assignments",
        contentText = "Presentation groups will be announced in the next class.",
        source = schoolSource("courses/10/announcements/3"),
        fileInfo = null,
        publishedAt = checkedAt.minusSeconds(86_400),
    )
    // The announcement and the structured school update describe the same change.
    // No generated text is included in the fixture or used to change a deadline.
    private val extension = Resource(
        id = id("notice-extension"),
        courseId = androidCourse.id,
        kind = ResourceKind.NOTICE,
        title = "Prototype submission update",
        contentText = """
            Several teams asked for more time to check their apps on a second device. Please use this extra time to test the installation steps and make sure your teammates can open the project.

            The deadline for $prototypeTitle has moved from ${originalDue.date.format(noticeDate)} to ${revisedDue.date.format(noticeDate)} at ${revisedDue.time} KST.

            Upload one ZIP file per team to eClass. Include your project files and a short guide to running the app. The submission format and grading criteria remain the same.
        """.trimIndent(),
        source = schoolSource("courses/10/announcements/4"),
        fileInfo = null,
        publishedAt = checkedAt,
    )
    val resources = listOf(notice, extension)

    val folders = courses.map { course ->
        NoteFolder(id("folder-${course.id}"), FolderKind.SCHOOL, course.id, course.name, course.name)
    }

    val notes = listOf(
        NoteItem(
            id = id("note-local"),
            kind = NoteKind.LOCAL,
            courseId = null,
            folderId = null,
            title = "Prepare presentation slides",
            body = "Capture the app screens and share them with the team.",
            dateAt = null,
            completed = false,
            hidden = false,
            link = null,
            source = null,
        ),
    ) + resources.map { resource ->
        NoteItem(
            id = id("note-${resource.id}"),
            kind = NoteKind.SCHOOL_RESOURCE,
            courseId = resource.courseId,
            folderId = folders.single { it.sourceCourseId == resource.courseId }.id,
            title = resource.title,
            body = resource.contentText,
            dateAt = null,
            completed = false,
            hidden = false,
            link = NoteLink(NoteLinkedKind.RESOURCE, resource.id),
            source = resource.source,
        )
    }

    val timetable = listOf(
        TimetableEntry(
            id("weekend-entry"), androidCourse.id, "Mobile App Development Lab",
            DayOfWeek.SATURDAY, LocalTime.of(10, 0), LocalTime.of(12, 0), "Lab 302", null, null,
        ),
        TimetableEntry(
            id("weekend-overlap"), null, "Team Project Lab",
            DayOfWeek.SATURDAY, LocalTime.of(11, 0), LocalTime.of(13, 0), null, null, null,
        ),
        TimetableEntry(
            id("class-data"), dataCourse.id, "Database",
            DayOfWeek.MONDAY, LocalTime.of(10, 0), LocalTime.of(12, 0), "Engineering Hall 301", null, null,
        ),
        TimetableEntry(
            id("class-math"), mathCourse.id, "Discrete Mathematics",
            DayOfWeek.MONDAY, LocalTime.of(16, 0), LocalTime.of(17, 30), "Science Hall 210", null, null,
        ),
        TimetableEntry(
            id("class-oop"), oopCourse.id, "Object-Oriented Programming",
            DayOfWeek.TUESDAY, LocalTime.of(13, 0), LocalTime.of(15, 0), "Engineering Hall 105", null, null,
        ),
        TimetableEntry(
            id("class-mining"), miningCourse.id, "Text Mining",
            DayOfWeek.WEDNESDAY, LocalTime.of(9, 0), LocalTime.of(11, 0), "Engineering Hall 412", null, null,
        ),
        TimetableEntry(
            id("class-capstone"), capstoneCourse.id, "Capstone Design",
            DayOfWeek.WEDNESDAY, LocalTime.of(18, 30), LocalTime.of(20, 0), "Innovation Hall 201", null, null,
        ),
        TimetableEntry(
            id("class-security"), securityCourse.id, "Information Security",
            DayOfWeek.THURSDAY, LocalTime.of(10, 0), LocalTime.of(12, 0), "Engineering Hall 220", null, null,
        ),
        TimetableEntry(
            id("class-data-lab"), dataCourse.id, "Database Lab",
            DayOfWeek.THURSDAY, LocalTime.of(16, 0), LocalTime.of(17, 30), "Lab 204", null, null,
        ),
        TimetableEntry(
            id("class-android"), androidCourse.id, "Mobile App Development",
            DayOfWeek.FRIDAY, LocalTime.of(13, 0), LocalTime.of(15, 0), "Engineering Hall 301", null, null,
        ),
    )

    private val lecture = CalendarItem(
        id = id("lecture-online"),
        origin = Origin.SCHOOL,
        kind = CalendarKind.LECTURE,
        title = "Database Lecture",
        description = null,
        startAt = KstMoment(today, LocalTime.of(14, 0)),
        endAt = KstMoment(today, LocalTime.of(15, 0)),
        courseId = dataCourse.id,
        assignmentId = null,
        classMode = ClassMode.ONLINE,
        location = null,
        timetableEntryId = null,
        completed = null,
        hidden = false,
        source = schoolSource("courses/20/lectures/10"),
    )
    val googleEvent = CalendarItem(
        id = id("google-study"),
        origin = Origin.GOOGLE,
        kind = CalendarKind.EVENT,
        title = "Study Group",
        description = null,
        startAt = KstMoment(today.plusDays(1), LocalTime.of(17, 0)),
        endAt = KstMoment(today.plusDays(1), LocalTime.of(18, 0)),
        courseId = null,
        assignmentId = null,
        classMode = null,
        location = null,
        timetableEntryId = null,
        completed = null,
        hidden = false,
        source = SourceRef(Provider.GOOGLE_CALENDAR, "demo-calendar-event", null, checkedAt),
    )
    val events = listOf(
        lecture,
        googleEvent,
        // 온라인 전환과 휴강
        weeklyLecture(
            "security-online", securityCourse, "Information Security Makeup Class",
            DayOfWeek.TUESDAY, LocalTime.of(9, 30), LocalTime.of(11, 30), ClassMode.ONLINE,
        ),
        weeklyLecture(
            "math-cancelled", mathCourse, "Discrete Mathematics Makeup Class",
            DayOfWeek.FRIDAY, LocalTime.of(9, 0), LocalTime.of(10, 30), ClassMode.CANCELLED,
        ),
        // 여러 날에 걸친 일정 (종일 칸의 막대)
        weeklyEvent("midterm", "Midterm Exam Period", DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY),
        weeklyEvent("festival", "School Festival", DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
        weeklyEvent("mt", "MT", DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
    )

    val pending = PendingChange(
        id("pending-prototype"), prototypeId, "dueAt",
        "${originalDue.date}T${originalDue.time}", "${revisedDue.date}T${revisedDue.time}",
        assignments.single { it.id == prototypeId }.source,
    )

    val evidence = Evidence(notice.source.url, notice.contentText, null, null)
    val candidate = ExtractedItem(
        kind = ExtractedKind.EVENT,
        title = "Presentation Groups",
        description = null,
        submissionFormat = null,
        submissionMethod = null,
        gradingCriteria = null,
        availableAt = null,
        dueAt = null,
        evidence = listOf(evidence),
    )
    val review = ReviewItem(
        id("notice-review"), notice.id, ReviewReason.INCOMPLETE, listOf(candidate), ReviewStatus.OPEN,
    )

    private fun schoolSource(path: String) =
        SourceRef(Provider.SCHOOL, path.substringAfterLast('/'), "https://school.example.invalid/$path", checkedAt)

    private fun id(name: String): String = UUID.nameUUIDFromBytes("mad-demo:$name".toByteArray()).toString()
}
