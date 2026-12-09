package org.deepmatcha.mad.backend

import android.content.Context
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.first
import org.deepmatcha.mad.backend.ai.CanvasAssignmentFact
import org.deepmatcha.mad.backend.ai.CanvasQuestionPdf
import org.deepmatcha.mad.backend.ai.CanvasLectureCatalog
import org.deepmatcha.mad.backend.ai.CanvasQuestionSource
import org.deepmatcha.mad.backend.school.canvas.canvasFileLinks
import org.deepmatcha.mad.backend.school.canvas.canvasHttpUnauthorized
import org.deepmatcha.mad.backend.school.canvas.fetchLectureItems
import org.deepmatcha.mad.backend.school.canvas.isPdf
import org.deepmatcha.mad.backend.school.canvas.toFileLink
import org.deepmatcha.mad.contract.Provider
import org.deepmatcha.mad.contract.Resource
import org.deepmatcha.mad.contract.ResourceKind
import org.deepmatcha.mad.contract.SchoolFileLink
import org.deepmatcha.mad.contract.SourceRef
import org.deepmatcha.mad.contract.SyncState
import java.io.File
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.deepmatcha.mad.backend.notifications.PlannerAlarmReceiver
import org.deepmatcha.mad.backend.ai.OnDeviceTextEngine
import org.deepmatcha.mad.backend.school.CauTimetable
import org.deepmatcha.mad.backend.school.LocalSchoolRepository
import org.deepmatcha.mad.backend.school.SchoolStore
import org.deepmatcha.mad.backend.school.canvas.CanvasDocuments
import org.deepmatcha.mad.backend.school.isCourseSyncEnabled
import org.deepmatcha.mad.backend.school.isCurrentCourse
import org.deepmatcha.mad.backend.school.registerSyncedCourses
import org.deepmatcha.mad.backend.school.canvas.CanvasClient
import org.deepmatcha.mad.backend.school.canvas.CanvasSchoolSource
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.Course
import org.deepmatcha.mad.contract.DateRange
import org.deepmatcha.mad.contract.MadDependencies

/** Read-only CAU eClass import for a caller with an approved, runtime-only Canvas credential. */
class CanvasSchoolBackend private constructor(
    private val store: SchoolStore,
    private val client: CanvasClient,
    private val source: CanvasSchoolSource,
    private val backend: SchoolBackend,
    private val documents: CanvasDocuments,
    private val ownsProfile: (String) -> Boolean,
) : MadDependencies by backend {

    internal suspend fun refreshDocuments(courseId: String): ApiResult<Unit> =
        rosterRefresh.withLock { documents.refresh(courseId) }

    internal suspend fun refreshTimetable(timetable: CauTimetable) = timetable.registerSyncedCourses(store)

    internal val syncIntervalMinutes: Int get() = store.state.value.settings.syncIntervalMinutes
    internal suspend fun retire() = store.retire()
    internal fun dismissNotifications(context: Context) = PlannerAlarmReceiver.reconcile(context, store.namespace, emptyList())

    suspend fun refreshGoogleEvents(range: DateRange) = backend.refreshGoogleEvents(range)
    suspend fun refreshNotificationDelivery() = backend.refreshNotificationDelivery()

    @Volatile private var rosterReadAt: Instant? = null
    private val noticesReadAt = ConcurrentHashMap<String, Instant>()
    suspend fun refreshNotices(courseId: String): ApiResult<Unit> = rosterRefresh.withLock {
        val started = Instant.now()
        noticesReadAt.remove(courseId)
        val external = store.state.value.courses[courseId]?.course?.source?.externalId
            ?: return@withLock ApiResult.Failure(ApiErrorCode.NOT_FOUND, false)
        when (val fetched = source.fetchNotices(courseId, external)) {
            is ApiResult.Failure -> fetched
            is ApiResult.Success -> store.update { state ->
                val planner = state.planner
                val notices = planner.notices.filterValues { it.courseId != courseId } + fetched.data.associateBy { it.id }
                state.copy(planner = planner.copy(notices = notices, completedNotices = planner.completedNotices.intersect(notices.keys),
                    hiddenNotices = planner.hiddenNotices.intersect(notices.keys))) to ApiResult.Success(Unit)
            }.also { if (it is ApiResult.Success) noticesReadAt[courseId] = started }
        }
    }
    private val rosterRefresh = Mutex()

    /** Explicitly refresh active student courses. A failed listing leaves the cached roster intact. */
    suspend fun refreshCourses(): ApiResult<List<Course>> = refreshCourses(null)

    private suspend fun refreshCourses(since: Instant?): ApiResult<List<Course>> = rosterRefresh.withLock {
        if (since != null && rosterReadAt?.let { it >= since } == true) {
            return@withLock ApiResult.Success(school.observeCourses().first())
        }
        val started = Instant.now()
        rosterReadAt = null
        val records = when (val result = source.fetchCourses(if (since == null) Int.MAX_VALUE else 10)) {
            is ApiResult.Failure -> return@withLock result
            is ApiResult.Success -> result.data
        }
        when (val saved = store.upsertCourses(records, replaceActiveRoster = true)) {
            is ApiResult.Failure -> saved
            is ApiResult.Success -> {
                val state = store.state.value
                rosterReadAt = started
                val now = Instant.now()
                ApiResult.Success(state.courses.values.map { it.course }.filter { state.isCurrentCourse(it.id, now) })
            }
        }
    }

    internal val questionSource: CanvasQuestionSource get() = QuestionSource()

    private inner class QuestionSource : CanvasQuestionSource {
        private var needsProfileCheck = false

        // A course 401 may only become a scoped warning after the profile confirms this account.
        // Batch the denials collected by this question and verify before any model request.
        private fun courseFailure(failure: ApiResult.Failure): ApiResult.Failure {
            if (failure != canvasHttpUnauthorized()) return failure
            needsProfileCheck = true
            return ApiResult.Failure(ApiErrorCode.FORBIDDEN, false)
        }

        override suspend fun confirmAccess(): ApiResult<Unit> {
            if (!needsProfileCheck) return ApiResult.Success(Unit)
            return when (val profile = client.accountId()) {
                is ApiResult.Failure -> profile
                is ApiResult.Success -> {
                    if (!ownsProfile(profile.data)) return ApiResult.Failure(ApiErrorCode.UNAUTHENTICATED, false)
                    needsProfileCheck = false
                    ApiResult.Success(Unit)
                }
            }
        }

        override fun current(course: Course): Boolean {
            val state = store.state.value
            val stored = state.courses[course.id]?.course ?: return false
            return stored.source.externalId == course.source.externalId && state.isCourseSyncEnabled(stored)
        }

        override suspend fun courses(since: Instant) = refreshCourses(since)

        override suspend fun assignments(course: Course, since: Instant): ApiResult<List<CanvasAssignmentFact>> {
            val state = store.state.value
            val remote = course.source.externalId ?: return missingCourse()
            if (!current(course)) return missingCourse()
            val saved = state.assignments.values.filter { it.courseId == course.id }
            val sync = state.courses[course.id]?.course?.sync
            val records = if (sync?.state == SyncState.SUCCESS && sync.lastAttemptAt?.let { it >= since } == true) {
                saved.map { it.remote }
            } else when (val result = source.fetchChanges(remote, null, maxPages = 5)) {
                is ApiResult.Failure -> return courseFailure(result)
                is ApiResult.Success -> result.data.upserts
            }
            val hidden = saved.filter { it.overrides.hidden }.mapTo(hashSetOf()) { it.remote.externalId }
            return ApiResult.Success(records.filter { it.externalId !in hidden }.map {
                val resource = Resource(it.externalId, course.id, ResourceKind.ASSIGNMENT, it.title, it.description,
                    SourceRef(Provider.SCHOOL, it.externalId, null, null), null, it.attachments)
                CanvasAssignmentFact(it.title, it.dueAt, it.canvasSubmission, it.description.orEmpty(), resource.canvasFileLinks(remote))
            })
        }

        override suspend fun notices(course: Course, since: Instant): ApiResult<List<Resource>> {
            val state = store.state.value
            if (!current(course)) return missingCourse()
            if (noticesReadAt[course.id]?.let { it >= since } == true) {
                return ApiResult.Success(school.observeResources(course.id, setOf(ResourceKind.NOTICE)).first())
            }
            val remote = course.source.externalId ?: return missingCourse()
            return when (val result = source.fetchNotices(course.id, remote, maxPages = 5)) {
                is ApiResult.Failure -> courseFailure(result)
                is ApiResult.Success -> ApiResult.Success(result.data.filter { it.id !in state.planner.hiddenNotices })
            }
        }

        override suspend fun lectures(course: Course): ApiResult<List<String>> = when (val result = lectureCatalog(course)) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> ApiResult.Success(result.data.entries)
        }

        override suspend fun lectureCatalog(course: Course, question: String): ApiResult<CanvasLectureCatalog> {
            val remote = course.source.externalId ?: return missingCourse()
            if (!current(course)) return missingCourse()
            return client.fetchLectureItems(remote, question, ::courseFailure)
        }

        override suspend fun files(course: Course): ApiResult<List<CanvasQuestionPdf>> {
            val remote = course.source.externalId ?: return missingCourse()
            if (!current(course)) return missingCourse()
            return when (val result = client.getList("/api/v1/courses/$remote/files?content_types%5B%5D=application%2Fpdf&per_page=100", maxPages = 3)) {
                is ApiResult.Failure -> courseFailure(result)
                is ApiResult.Success -> ApiResult.Success(result.data.mapNotNull { it.toFileLink() }
                    .filter { it.isPdf() }.map { attachment(course, it) })
            }
        }

        override fun attachment(course: Course, file: SchoolFileLink) =
            CanvasQuestionPdf("pdf:${course.id}:${file.id}", file.name ?: "PDF attachment") {
                val remote = course.source.externalId
                if (remote == null || !current(course)) missingCourse()
                else when (val result = documents.readConfirmedPdf(remote, file.id)) {
                    is ApiResult.Failure -> courseFailure(result)
                    is ApiResult.Success -> result
                }
            }

        private fun missingCourse() = ApiResult.Failure(ApiErrorCode.NOT_FOUND, false, "canvas_course_unavailable")
    }

    companion object {
        /**
         * Opens cached data without contacting eClass. Use one backend instance and an app-private
         * store file per approved account. The caller supplies a credential for that same account
         * from its approved runtime secret source. A null value indicates no available credential.
         */
        suspend fun open(
            file: File,
            scope: CoroutineScope,
            credential: suspend () -> String?,
        ): CanvasSchoolBackend = open(file, scope, CanvasClient(credential))

        /** Uses the caller-provisioned model runtime when the on-device analysis mode is selected. */
        suspend fun open(
            file: File,
            scope: CoroutineScope,
            device: OnDeviceTextEngine,
            credential: suspend () -> String?,
        ): CanvasSchoolBackend = open(file, scope, CanvasClient(credential), device)

        /** Supplies Android account authorization and OS reminders for an account-private store. */
        suspend fun open(context: Context, file: File, scope: CoroutineScope, device: OnDeviceTextEngine? = null,
            credential: suspend () -> String?): CanvasSchoolBackend =
            open(file, scope, CanvasClient(credential), device, context.applicationContext)

        internal suspend fun open(
            file: File,
            scope: CoroutineScope,
            client: CanvasClient,
            device: OnDeviceTextEngine? = null,
            context: Context? = null,
            ownsProfile: (String) -> Boolean = { false },
            schedule: suspend (Int) -> Unit = {},
        ): CanvasSchoolBackend = withContext(Dispatchers.IO) {
            val store = SchoolStore(file)
            val source = CanvasSchoolSource(client)
            val documents = CanvasDocuments(LocalSchoolRepository(store), store, client, context)
            val backend = SchoolBackend.open(store, source, scope, Clock.systemUTC(), device, context, documents, schedule)
            CanvasSchoolBackend(store, client, source, backend, documents, ownsProfile)
        }
    }
}
