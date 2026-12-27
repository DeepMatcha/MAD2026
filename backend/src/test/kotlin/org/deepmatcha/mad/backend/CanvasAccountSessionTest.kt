package org.deepmatcha.mad.backend

import java.io.IOException
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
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
import org.deepmatcha.mad.backend.school.canvas.CanvasResponse
import org.deepmatcha.mad.backend.school.canvas.CanvasTransport
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.AppSettingsPatch
import org.deepmatcha.mad.contract.PatchField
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
