package org.deepmatcha.mad.backend

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.deepmatcha.mad.backend.ai.AnalysisSecrets
import org.deepmatcha.mad.backend.school.CauCampus
import org.deepmatcha.mad.backend.school.CauTerm
import org.deepmatcha.mad.backend.school.CauTimetable
import org.deepmatcha.mad.backend.school.CauTimetableTransport
import org.deepmatcha.mad.backend.school.canvas.CanvasResponse
import org.deepmatcha.mad.backend.school.canvas.CanvasTransport
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.AppSettingsPatch
import org.deepmatcha.mad.contract.PatchField
import org.deepmatcha.mad.contract.TimetableEntryInput
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CanvasAccountSessionTest {
    @get:Rule val temp = TemporaryFolder()

    private val fixtureSecrets = object : AnalysisSecrets {
        override fun seal(value: String): String = Base64.getEncoder().encodeToString(value.toByteArray())
        override fun unseal(encrypted: String): String = String(Base64.getDecoder().decode(encrypted))
    }

    private class StartupRoster {
        val requests = CopyOnWriteArrayList<String>()
        val entered = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val transport = CanvasTransport { uri, _ ->
            requests.add(uri.path)
            when (uri.path) {
                "/api/v1/users/self/profile" -> CanvasResponse(200, """{"id":41}""")
                "/api/v1/courses" -> {
                    entered.complete(Unit)
                    finish.await()
                    CanvasResponse(200, """[{"id":1,"name":"Fixture course","term":{"start_at":"2000-01-01","end_at":"2100-01-01"}}]""")
                }
                else -> CanvasResponse(200, "[]")
            }
        }

        suspend fun assertOneCompletedRefresh(session: CanvasAccountSession) {
            val state = session.state.first { !it.syncing }
            assertNull(state.error)
            assertEquals("Fixture course", state.backend!!.school.observeCourses().first().single().name)
            assertEquals(1, requests.count { it == "/api/v1/users/self/profile" })
            assertEquals(1, requests.count { it == "/api/v1/courses" })
        }
    }

    private fun withColdAccount(test: suspend CoroutineScope.(CanvasAccountSession, StartupRoster) -> Unit) = runBlocking {
        val storage = CanvasSessionStorage(temp.newFolder(), fixtureSecrets)
        storage.save(CanvasSessionStorage.Credential(CanvasSessionStorage.accountKey("41"), "fixture-first"))
        val roster = StartupRoster()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            withTimeout(15_000) { test(CanvasAccountSession(storage, scope, roster.transport), roster) }
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }

    @Test fun cacheOnlyBootstrapThenForegroundRestoreRefreshesOnceAcrossRotations() = withColdAccount { session, roster ->
        assertTrue(session.state.value.restoring)
        assertNull(session.state.value.authenticatedAccountKey)
        session.restore(refreshOnRestore = false)
        assertEquals(CanvasSessionStorage.accountKey("41"), session.state.value.authenticatedAccountKey)
        assertNotNull(session.state.value.backend)
        assertFalse(session.state.value.syncing)
        assertTrue(roster.requests.isEmpty())

        session.restore()
        assertTrue(session.state.value.syncing)
        roster.entered.await()
        session.restore()
        roster.finish.complete(Unit)
        session.state.first { !it.syncing }
        session.restore()
        roster.assertOneCompletedRefresh(session)
    }

    @Test fun foregroundRestoreKeepsTheColdPeriodicRunAliveAfterJobStop() = withColdAccount { session, roster ->
        val periodic = launch { session.runScheduledSync() }
        roster.entered.await()
        session.restore()
        periodic.cancelAndJoin()
        assertTrue(session.state.value.syncing)
        roster.finish.complete(Unit)
        roster.assertOneCompletedRefresh(session)
    }

    @Test fun accountSyncOnlyImportsUniqueCurrentSectionsAndPreservesManualEdits() = runBlocking {
        val storage = CanvasSessionStorage(temp.newFolder(), fixtureSecrets)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val currentTerm = """{"name":"2026학년도 2학기","start_at":"2000-01-01","end_at":"2100-01-01"}"""
        val transport = CanvasTransport { uri, _ ->
            val body = when (uri.path) {
                "/api/v1/users/self/profile" -> """{"id":41}"""
                "/api/v1/courses" -> """[
                    {"id":1,"name":"분반과목 02분반","term":$currentTerm},
                    {"id":2,"name":"동명과목","term":$currentTerm},
                    {"id":3,"name":"재시도과목","term":$currentTerm},
                    {"id":4,"name":"직접등록과목","term":$currentTerm},
                    {"id":5,"name":"이전학기","term":${currentTerm.replace("2026", "2025")}},
                    {"id":6,"name":"계절학기","term":${currentTerm.replace("2학기", "겨울학기")}},
                    {"id":7,"name":"미정시간","term":$currentTerm},
                    {"id":8,"name":"별도등록과목","term":$currentTerm}
                ]"""
                else -> "[]"
            }
            CanvasResponse(200, body)
        }
        val failDavinci = AtomicBoolean(true)
        val lookups = CopyOnWriteArrayList<Pair<String, CauCampus>>()
        val public = object : CauTimetableTransport {
            override fun calendar(year: Int) = jsonObject("""{"data":[
                {"SUBJECT":"2026년 2학기 개강일","START_Y":"2026","START_M":"09","START_D":"01"},
                {"SUBJECT":"2026년 2학기 기말시험","END_Y":"2026","END_M":"12","END_D":"21"}
            ]}""")

            override fun lectures(term: CauTerm, campus: CauCampus, name: String): JsonObject {
                assertEquals("2026-2", term.key)
                lookups.add(name to campus)
                if (failDavinci.get() && (name in setOf("직접등록과목", "별도등록과목") ||
                        name == "재시도과목" && campus == CauCampus.DAVINCI)) {
                    throw IOException("fixture public source unavailable")
                }
                val roomAndTime = if (name == "미정시간") "월미정" else "월1 / 310관 101호"
                val section = when {
                    name == "분반과목" && campus == CauCampus.DAVINCI -> "01"
                    name == "분반과목" -> "02"
                    name == "동명과목" -> "01"
                    campus == CauCampus.DAVINCI -> null
                    else -> "01"
                }
                val row = if (section == null) "" else """{"clssnm":"$name","sbjtno":"12345",
                    "clssno":"$section","campcd":"${campus.code}","shtm":"2","ltbdrm":"$roomAndTime"}"""
                return jsonObject("""{"msgCode":"success","selectSust":[$row]}""")
            }
        }
        val timetable = CauTimetable(Clock.fixed(Instant.parse("2026-12-07T08:00:00Z"), ZoneOffset.UTC), public)
        try {
            withTimeout(15_000) {
                val session = CanvasAccountSession(storage, scope, transport, timetable = timetable)
                assertEquals(ApiResult.Success(Unit), session.connectToken("fixture-first"))
                val backend = session.state.first { !it.syncing }.also { assertNull(it.error) }.backend!!
                val courseIds = backend.school.observeCourses().first().associate { it.name to it.id }
                val added = backend.timetable.observeTimetableEntries().first().single()
                assertEquals(courseIds["분반과목 02분반"], added.courseId)
                assertEquals(LocalDate.of(2026, 9, 1), added.validFrom)
                assertEquals(LocalDate.of(2026, 12, 21), added.validUntil)
                assertFalse(lookups.any { it.first in setOf("이전학기", "계절학기") })

                val manualCourseId = courseIds.getValue("직접등록과목")
                val manual = TimetableEntryInput(manualCourseId, "직접 입력", DayOfWeek.MONDAY,
                    LocalTime.of(10, 0), LocalTime.of(10, 50), null, null, null)
                assertTrue(backend.timetable.createTimetableEntry(manual) is ApiResult.Success)
                val independent = manual.copy(courseId = null, title = "별도등록과목", startTime = LocalTime.of(9, 0),
                    endTime = LocalTime.of(9, 50))
                assertTrue(backend.timetable.createTimetableEntry(independent) is ApiResult.Success)
                assertEquals(ApiResult.Success(Unit), backend.timetable.deleteTimetableEntry(added.id))
                failDavinci.set(false)
                assertEquals(ApiResult.Success(Unit), session.runScheduledSync())
                assertEquals(ApiResult.Success(Unit), session.refresh())
                assertEquals(ApiResult.Success(Unit), session.disconnect())
                assertEquals(ApiResult.Success(Unit), session.connectToken("fixture-first"))
                val reopened = session.state.first { !it.syncing }.also { assertNull(it.error) }.backend!!
                val remaining = reopened.timetable.observeTimetableEntries().first()
                assertEquals(setOf("직접 입력", "재시도과목", "별도등록과목"), remaining.map { it.title }.toSet())
                assertEquals(3, remaining.size)
                assertEquals(2, lookups.count { it.first == "분반과목" })
            }
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }

    private fun jsonObject(body: String) = JsonParser.parseString(body).asJsonObject

    @Test fun rejectsMalformedIdentityAndUnverifiedCredentialBeforeSaving() = runBlocking {
        val storage = CanvasSessionStorage(temp.newFolder(), fixtureSecrets)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport = CanvasTransport { uri, token ->
            assertEquals("https://eclass3.cau.ac.kr/api/v1/users/self/profile", uri.toString())
            if (token == "fixture-shape") CanvasResponse(200, """{"id":"../1","name":"fixture"}""")
            else CanvasResponse(401, "")
        }
        try {
            val session = CanvasAccountSession(storage, scope, transport)
            session.restore()
            assertEquals(ApiErrorCode.PARSE_FAILED, (session.connectToken("fixture-shape") as ApiResult.Failure).code)
            assertEquals(ApiErrorCode.UNAUTHENTICATED, (session.connectToken("fixture-denied") as ApiResult.Failure).code)
            assertNull(session.state.value.backend)
            assertNull(storage.load())
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }

    @Test fun aCourseReturning401KeepsTheVerifiedSessionAndOtherCourses() = runBlocking {
        val storage = CanvasSessionStorage(temp.newFolder(), fixtureSecrets)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport = CanvasTransport { uri, _ ->
            when (uri.path) {
                "/api/v1/users/self/profile" -> CanvasResponse(200, """{"id":41}""")
                "/api/v1/courses" -> {
                    val term = """{"start_at":"2000-01-01","end_at":"2100-01-01"}"""
                    CanvasResponse(200, """[{"id":1,"name":"First","term":$term},{"id":2,"name":"Second","term":$term}]""")
                }
                "/api/v1/courses/1/discussion_topics" -> CanvasResponse(401, "{}")
                "/api/v1/courses/2/discussion_topics" -> CanvasResponse(200, """[{"id":5,"title":"Exam","message":"Exam schedule"}]""")
                else -> CanvasResponse(200, "[]")
            }
        }
        try {
            withTimeout(15000) {
                val session = CanvasAccountSession(storage, scope, transport)
                assertTrue(session.connectToken("fixture-first") is ApiResult.Success)
                val state = session.state.first { !it.syncing && it.backend != null }
                assertEquals(ApiErrorCode.FORBIDDEN, state.error)
                assertNotNull(storage.load())
                val school = state.backend!!.school
                val second = school.observeCourses().first().single { it.source.externalId == "2" }
                assertEquals("Exam", (school.listDocuments(second.id) as ApiResult.Success).data.single().title)
            }
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }

    @Test fun retainsCorrectAccountCacheOfflineAndClearsExpiredSession() = runBlocking {
        val storage = CanvasSessionStorage(temp.newFolder(), fixtureSecrets)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val registrations = CopyOnWriteArrayList<Int?>()
        val schedule: (Int?) -> Unit = { registrations.add(it) }
        var online = true
        var expired = false
        val transport = CanvasTransport { uri, token ->
            when {
                !online -> throw IOException("fixture offline")
                expired -> CanvasResponse(401, "")
                uri.path == "/api/v1/users/self/profile" ->
                    CanvasResponse(200, if (token == "fixture-first") """{"id":41}""" else """{"id":"42"}""")
                else -> CanvasResponse(200, "[]")
            }
        }
        try {
            withTimeout(15000) {
                val session = CanvasAccountSession(storage, scope, transport, schedule = schedule)
                assertTrue(session.connectToken("fixture-first") is ApiResult.Success)
                session.state.first { !it.syncing }
                assertEquals(CanvasSessionStorage.accountKey("41"), session.state.value.authenticatedAccountKey)
                val first = session.state.value.backend!!
                assertEquals(60, registrations.last())
                val interval = AppSettingsPatch(syncIntervalMinutes = PatchField.Set(25))
                assertTrue(first.settings.updateSettings(interval) is ApiResult.Success)
                assertEquals(25, registrations.last())
                assertTrue(first.notes.createNoteFolder("first folder") is ApiResult.Success)
                assertTrue(session.connectToken("fixture-second") is ApiResult.Success)
                session.state.first { !it.syncing }
                assertEquals(CanvasSessionStorage.accountKey("42"), session.state.value.authenticatedAccountKey)
                val second = session.state.value.backend!!
                assertEquals(60, registrations.last())
                assertFalse(second.notes.observeNoteCourseSummaries().first().any { it.displayName == "first folder" })
                assertTrue(session.disconnect() is ApiResult.Success)
                assertNull(registrations.last())
                assertNull(storage.load())
                assertNull(session.state.value.backend)
                assertNull(session.state.value.authenticatedAccountKey)
                assertEquals(ApiErrorCode.UNAUTHENTICATED, (session.runScheduledSync() as ApiResult.Failure).code)
                assertTrue(session.connectToken("fixture-first") is ApiResult.Success)
                session.state.first { !it.syncing }
                assertEquals(25, registrations.last())
                val activeRegistrations = registrations.toList()
                second.settings.updateSettings(AppSettingsPatch(syncIntervalMinutes = PatchField.Set(35)))
                assertEquals(activeRegistrations, registrations.toList())
                online = false
                registrations.clear()
                val reopened = CanvasAccountSession(storage, scope, transport, schedule = schedule)
                reopened.restore()
                val offline = reopened.state.first { !it.syncing }
                assertEquals(25, registrations.last())
                assertEquals(ApiErrorCode.NETWORK, offline.error)
                assertEquals(CanvasSessionStorage.accountKey("41"), offline.authenticatedAccountKey)
                assertTrue(offline.backend!!.notes.observeNoteCourseSummaries().first().any { it.displayName == "first folder" })
                online = true
                expired = true
                assertEquals(ApiErrorCode.UNAUTHENTICATED, (reopened.refresh() as ApiResult.Failure).code)
                assertNull(registrations.last())
                assertNull(reopened.state.value.backend)
                assertNull(reopened.state.value.authenticatedAccountKey)
                assertNull(storage.load())
            }
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }

    @Test fun schedulerFailurePreservesTheConnectedAccountButCannotPreventLogout() = runBlocking {
        val storage = CanvasSessionStorage(temp.newFolder(), fixtureSecrets)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport = CanvasTransport { uri, _ ->
            CanvasResponse(200, if (uri.path.endsWith("/profile")) """{"id":41}""" else "[]")
        }
        val session = CanvasAccountSession(storage, scope, transport, schedule = { interval ->
            when (interval) {
                60 -> throw IllegalStateException("fixture scheduler unavailable")
                null -> throw SecurityException("fixture cancellation denied")
                else -> Unit
            }
        })
        try {
            withTimeout(15_000) {
                val failed = session.connectToken("fixture-first") as ApiResult.Failure
                assertEquals(ApiErrorCode.INTERNAL, failed.code)
                assertTrue(failed.retryable)
                val connected = session.state.first { !it.syncing && it.backend != null }
                assertEquals(ApiErrorCode.INTERNAL, connected.error)
                assertNotNull(storage.load())
                val retry = AppSettingsPatch(syncIntervalMinutes = PatchField.Set(25))
                assertTrue(connected.backend!!.settings.updateSettings(retry) is ApiResult.Success)
                assertNull(session.state.value.error)

                assertEquals(ApiErrorCode.FORBIDDEN, (session.disconnect() as ApiResult.Failure).code)
                assertNull(session.state.value.backend)
                assertNull(storage.load())
            }
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }

    @Test fun stoppedPeriodicRunCancelsItsAssignmentFetchAndAllowsALaterRun() = runBlocking {
        val storage = CanvasSessionStorage(temp.newFolder(), fixtureSecrets)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val entered = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val transport = CanvasTransport { uri, _ ->
            when (uri.path) {
                "/api/v1/users/self/profile" -> CanvasResponse(200, """{"id":41}""")
                "/api/v1/courses" -> CanvasResponse(200,
                    """[{"id":1,"name":"Fixture","term":{"start_at":"2000-01-01","end_at":"2100-01-01"}}]""")
                "/api/v1/courses/1/assignments" -> if (entered.complete(Unit)) {
                    try { awaitCancellation() } finally { stopped.complete(Unit) }
                } else CanvasResponse(200, """[{"id":2,"name":"Recovered assignment"}]""")
                else -> CanvasResponse(200, "[]")
            }
        }
        try {
            withTimeout(15_000) {
                storage.save(CanvasSessionStorage.Credential(CanvasSessionStorage.accountKey("41"), "fixture-first"))
                val session = CanvasAccountSession(storage, scope, transport)
                val run = launch { session.runScheduledSync() }
                entered.await()
                run.cancelAndJoin()
                stopped.await()
                assertTrue(session.runScheduledSync() is ApiResult.Success)
                val backend = session.state.first { !it.syncing && it.backend != null }.backend!!
                assertEquals("Recovered assignment", backend.school.observeAssignments().first().single().title)
            }
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }

    @Test fun stoppingPeriodicSyncDoesNotCancelAForegroundRefreshSharingItsRosterRequest() = runBlocking {
        val storage = CanvasSessionStorage(temp.newFolder(), fixtureSecrets)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val listings = AtomicInteger()
        val entered = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val transport = CanvasTransport { uri, _ ->
            when (uri.path) {
                "/api/v1/users/self/profile" -> CanvasResponse(200, """{"id":41}""")
                "/api/v1/courses" -> {
                    listings.incrementAndGet()
                    entered.complete(Unit)
                    finish.await()
                    CanvasResponse(200, "[]")
                }
                else -> error("Unexpected path ${uri.path}")
            }
        }
        try {
            withTimeout(15_000) {
                storage.save(CanvasSessionStorage.Credential(CanvasSessionStorage.accountKey("41"), "fixture-first"))
                val session = CanvasAccountSession(storage, scope, transport)
                val periodic = launch { session.runScheduledSync() }
                entered.await()
                val foreground = async(start = CoroutineStart.UNDISPATCHED) { session.refresh() }
                periodic.cancelAndJoin()
                finish.complete(Unit)
                assertEquals(ApiResult.Success(Unit), foreground.await())
                assertEquals(1, listings.get())
            }
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }
}
