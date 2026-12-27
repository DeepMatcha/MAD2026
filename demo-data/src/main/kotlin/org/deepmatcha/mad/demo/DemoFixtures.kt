package org.deepmatcha.mad.demo

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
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
        id("course-android"), "모바일 앱 개발", schoolSource("courses/10"), true, successful,
    )
    private val dataCourse = Course(
        id("course-data"), "데이터베이스", schoolSource("courses/20"), true, unavailable,
    )
    private val oopCourse = Course(
        id("course-oop"), "객체지향 프로그래밍", schoolSource("courses/30"), true, successful,
    )
    private val miningCourse = Course(
        id("course-mining"), "텍스트 마이닝", schoolSource("courses/40"), true, successful,
    )
    private val securityCourse = Course(
        id("course-security"), "정보보안", schoolSource("courses/50"), true, successful,
    )
    private val mathCourse = Course(
        id("course-math"), "이산수학", schoolSource("courses/60"), true, successful,
    )
    private val capstoneCourse = Course(
        id("course-capstone"), "캡스톤 디자인", schoolSource("courses/70"), true, successful,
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

    val assignments = listOf(
        Assignment(
            id = id("assignment-android"),
            courseId = androidCourse.id,
            title = "앱 시제품 제출",
            description = "시제품과 실행 방법을 제출합니다.",
            submissionFormat = "ZIP",
            submissionMethod = "eClass 과제 제출",
            gradingCriteria = null,
            availableAt = KstMoment(today.minusDays(2), LocalTime.of(9, 0)),
            dueAt = KstMoment(today.plusDays(2), LocalTime.of(18, 0)),
            schoolCompleted = false,
            userCompleted = false,
            hidden = false,
            source = schoolSource("courses/10/assignments/1"),
        ),
        Assignment(
            id = id("assignment-data"),
            courseId = dataCourse.id,
            title = "SQL 연습 문제",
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
        weeklyAssignment("db-homework", dataCourse, "DB 과제", DayOfWeek.MONDAY, LocalTime.of(11, 45)),
        weeklyAssignment("lab7", androidCourse, "Lab 7", DayOfWeek.FRIDAY, LocalTime.of(13, 30)),
        // 시각이 있는 마감
        weeklyAssignment("oop-homework", oopCourse, "OOP 과제", DayOfWeek.TUESDAY, LocalTime.of(13, 0)),
        weeklyAssignment("tm-report", miningCourse, "TM 리포트", DayOfWeek.WEDNESDAY, LocalTime.of(15, 0)),
        weeklyAssignment("security-quiz", securityCourse, "보안 퀴즈", DayOfWeek.THURSDAY, LocalTime.of(13, 30)),
        weeklyAssignment("security-homework", securityCourse, "보안 과제", DayOfWeek.THURSDAY, LocalTime.of(23, 59)),
        weeklyAssignment("capstone-report", capstoneCourse, "캡스톤 중간 보고", DayOfWeek.SATURDAY, LocalTime.of(20, 0)),
        weeklyAssignment("tm-quiz", miningCourse, "TM 퀴즈", DayOfWeek.SUNDAY, LocalTime.of(22, 0)),
        // 날짜만 있는 마감 (종일 칸)
        weeklyAssignment("dm-homework", mathCourse, "DM 과제", DayOfWeek.WEDNESDAY, null),
        weeklyAssignment("oop-lab-report", oopCourse, "OOP 실습 보고서", DayOfWeek.FRIDAY, null),
    )

    private val notice = Resource(
        id = id("notice-android"),
        courseId = androidCourse.id,
        kind = ResourceKind.NOTICE,
        title = "다음 발표 조 편성 안내",
        contentText = "발표용 조 편성은 다음 수업에서 안내합니다.",
        source = schoolSource("courses/10/announcements/3"),
        fileInfo = null,
        publishedAt = checkedAt.minusSeconds(86_400),
    )
    val resources = listOf(notice)

    val folders = courses.map { course ->
        NoteFolder(id("folder-${course.id}"), FolderKind.SCHOOL, course.id, course.name, course.name)
    }

    val notes = listOf(
        NoteItem(
            id = id("note-local"),
            kind = NoteKind.LOCAL,
            courseId = null,
            folderId = null,
            title = "발표 자료 준비",
            body = "실행 화면을 캡처하고 조원에게 공유하기.",
            dateAt = null,
            completed = false,
            hidden = false,
            link = null,
            source = null,
        ),
        NoteItem(
            id = id("note-notice"),
            kind = NoteKind.SCHOOL_RESOURCE,
            courseId = notice.courseId,
            folderId = folders.first().id,
            title = notice.title,
            body = notice.contentText,
            dateAt = null,
            completed = false,
            hidden = false,
            link = NoteLink(NoteLinkedKind.RESOURCE, notice.id),
            source = notice.source,
        ),
    )

    val timetable = listOf(
        TimetableEntry(
            id("weekend-entry"), androidCourse.id, "모바일 앱 개발 실습",
            DayOfWeek.SATURDAY, LocalTime.of(10, 0), LocalTime.of(12, 0), "실습실 302", null, null,
        ),
        TimetableEntry(
            id("weekend-overlap"), null, "팀 과제 실습",
            DayOfWeek.SATURDAY, LocalTime.of(11, 0), LocalTime.of(13, 0), null, null, null,
        ),
        TimetableEntry(
            id("class-data"), dataCourse.id, "데이터베이스",
            DayOfWeek.MONDAY, LocalTime.of(10, 0), LocalTime.of(12, 0), "공학관 301", null, null,
        ),
        TimetableEntry(
            id("class-math"), mathCourse.id, "이산수학",
            DayOfWeek.MONDAY, LocalTime.of(16, 0), LocalTime.of(17, 30), "자연관 210", null, null,
        ),
        TimetableEntry(
            id("class-oop"), oopCourse.id, "객체지향 프로그래밍",
            DayOfWeek.TUESDAY, LocalTime.of(13, 0), LocalTime.of(15, 0), "공학관 105", null, null,
        ),
        TimetableEntry(
            id("class-mining"), miningCourse.id, "텍스트 마이닝",
            DayOfWeek.WEDNESDAY, LocalTime.of(9, 0), LocalTime.of(11, 0), "공학관 412", null, null,
        ),
        TimetableEntry(
            id("class-capstone"), capstoneCourse.id, "캡스톤 디자인",
            DayOfWeek.WEDNESDAY, LocalTime.of(18, 30), LocalTime.of(20, 0), "창의관 201", null, null,
        ),
        TimetableEntry(
            id("class-security"), securityCourse.id, "정보보안",
            DayOfWeek.THURSDAY, LocalTime.of(10, 0), LocalTime.of(12, 0), "공학관 220", null, null,
        ),
        TimetableEntry(
            id("class-data-lab"), dataCourse.id, "데이터베이스 실습",
            DayOfWeek.THURSDAY, LocalTime.of(16, 0), LocalTime.of(17, 30), "실습실 204", null, null,
        ),
        TimetableEntry(
            id("class-android"), androidCourse.id, "모바일 앱 개발",
            DayOfWeek.FRIDAY, LocalTime.of(13, 0), LocalTime.of(15, 0), "공학관 301", null, null,
        ),
    )

    private val lecture = CalendarItem(
        id = id("lecture-online"),
        origin = Origin.SCHOOL,
        kind = CalendarKind.LECTURE,
        title = "데이터베이스 강의",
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
        title = "스터디",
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
            "security-online", securityCourse, "정보보안 보강",
            DayOfWeek.TUESDAY, LocalTime.of(9, 30), LocalTime.of(11, 30), ClassMode.ONLINE,
        ),
        weeklyLecture(
            "math-cancelled", mathCourse, "이산수학 보강",
            DayOfWeek.FRIDAY, LocalTime.of(9, 0), LocalTime.of(10, 30), ClassMode.CANCELLED,
        ),
        // 여러 날에 걸친 일정 (종일 칸의 막대)
        weeklyEvent("midterm", "중간고사 기간", DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY),
        weeklyEvent("festival", "학교 축제", DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
        weeklyEvent("mt", "MT", DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
    )

    val pending = PendingChange(
        id("pending-lecture"), lecture.id, "startAt", today.toString(), today.plusDays(1).toString(),
        lecture.source,
    )

    val evidence = Evidence(notice.source.url, notice.contentText, null, null)
    val candidate = ExtractedItem(
        kind = ExtractedKind.EVENT,
        title = "발표 조 편성",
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
