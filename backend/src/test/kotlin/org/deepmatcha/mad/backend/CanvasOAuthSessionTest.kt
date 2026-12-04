package org.deepmatcha.mad.backend

import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.deepmatcha.mad.backend.ai.AnalysisSecrets
import org.deepmatcha.mad.backend.school.canvas.CanvasResponse
import org.deepmatcha.mad.backend.school.canvas.CanvasTransport
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CanvasOAuthSessionTest {
    @get:Rule val temp = TemporaryFolder()
    private val clock = Clock.fixed(Instant.ofEpochSecond(50), java.time.ZoneOffset.UTC)
    private val issuer = "https://broker.example/school"
    private val owner = CanvasSessionStorage.accountKey("41")
    private val store by lazy {
        CanvasSessionStorage(temp.newFolder(), object : AnalysisSecrets {
            override fun seal(value: String) = Base64.getEncoder().encodeToString(value.toByteArray())
            override fun unseal(encrypted: String) = String(Base64.getDecoder().decode(encrypted))
        })
    }
    private val requests = CopyOnWriteArrayList<Pair<String, String>>()
    private fun transport(profile: (String) -> CanvasResponse = { CanvasResponse(200, """{"id":41}""") }) =
        CanvasTransport { uri, token ->
            requests.add(uri.path to token)
            if (uri.path.endsWith("/profile")) profile(token) else CanvasResponse(200, "[]")
        }

    private fun saveExpired() {
        store.save(CanvasSessionStorage.Credential(owner, "first",
            CanvasSessionStorage.OAuth(issuer, "refresh1", clock.instant().epochSecond)))
    }

    private fun withSession(block: suspend (CoroutineScope) -> Unit) = runBlocking {
        val app = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try { withTimeout(15_000) { block(app) } } finally { app.coroutineContext[Job]!!.cancelAndJoin() }
    }

    @Test fun initialGrantRequiresRefreshAndProfileAndPatStillUsesExistingFormat() = withSession { app ->
        val session = CanvasAccountSession(store, app, transport(), oauthBrokerId = issuer,
            refreshOAuth = { error("unexpected refresh") }, clock = clock)
        assertTrue(session.connectOAuth(CanvasOAuthTokens("first", null, 60)) is ApiResult.Failure)
        assertTrue(requests.isEmpty())
        assertNull(store.load())
        assertEquals(ApiResult.Success(Unit), session.connectOAuth(CanvasOAuthTokens("first", "refresh1", 60)))
        session.state.first { !it.syncing }
        assertEquals(owner, store.load()!!.account)
        assertEquals(issuer, store.load()!!.oauth!!.brokerId)
        assertEquals(110L, store.load()!!.oauth!!.expiresAt)
        assertEquals(ApiResult.Success(Unit), session.connectToken("personal"))
        session.state.first { !it.syncing }
        assertNull(store.load()!!.oauth)
        assertEquals("personal", store.load()!!.token)
    }

    @Test fun expiredGrantRotatesOnceAndPreservesThePriorRefreshTokenIfOmitted() = withSession { app ->
        saveExpired()
        val refreshes = CopyOnWriteArrayList<String>()
        val session = CanvasAccountSession(store, app, transport(), oauthBrokerId = issuer, refreshOAuth = {
            refreshes.add(it)
            ApiResult.Success(CanvasOAuthTokens("second", null, 60))
        }, clock = clock)
        session.restore(refreshOnRestore = false)
        val one = app.async { session.refresh() }
        val two = app.async { session.runScheduledSync() }
        assertEquals(ApiResult.Success(Unit), one.await())
        assertEquals(ApiResult.Success(Unit), two.await())
        assertEquals(listOf("refresh1"), refreshes)
        assertTrue(requests.isNotEmpty() && requests.all { it.second == "second" })
        assertEquals("refresh1", store.load()!!.oauth!!.refreshToken)
        assertFalse(store.load()!!.oauth!!.needsProfileCheck)
    }

    @Test fun transientProfileFailureRetainsRotatedRefreshButNeverExposesUnverifiedAccountData() = withSession { app ->
        saveExpired()
        var offline = true
        val client = transport { if (offline) throw IOException("fixture"); CanvasResponse(200, """{"id":41}""") }
        val session = CanvasAccountSession(store, app, client, oauthBrokerId = issuer, refreshOAuth = {
            ApiResult.Success(CanvasOAuthTokens("second", "refresh2", 60))
        }, clock = clock)
        assertEquals(ApiErrorCode.NETWORK, (session.runScheduledSync() as ApiResult.Failure).code)
        assertEquals("refresh2", store.load()!!.oauth!!.refreshToken)
        assertTrue(store.load()!!.oauth!!.needsProfileCheck)
        assertFalse(requests.any { it.first.endsWith("/courses") })
        offline = false
        val reopened = CanvasAccountSession(store, app, client, oauthBrokerId = issuer,
            refreshOAuth = { error("unnecessary rotation") }, clock = clock)
        assertEquals(ApiResult.Success(Unit), reopened.runScheduledSync())
        assertFalse(store.load()!!.oauth!!.needsProfileCheck)
    }

    @Test fun changedIssuerNeverReceivesOldRefreshOrAccessToken() = withSession { app ->
        saveExpired()
        val session = CanvasAccountSession(store, app, transport(), oauthBrokerId = "https://another.example",
            refreshOAuth = { error("wrong issuer") }, clock = clock)
        assertEquals(ApiErrorCode.AUTH_EXPIRED, (session.runScheduledSync() as ApiResult.Failure).code)
        assertTrue(requests.isEmpty())
        assertNull(store.load())
    }

    @Test fun cancellingPeriodicWorkDuringRotationPreservesTheNewCredentialForNextStartup() = withSession { app ->
        saveExpired()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val session = CanvasAccountSession(store, app, transport(), oauthBrokerId = issuer, refreshOAuth = {
            entered.complete(Unit)
            release.await()
            ApiResult.Success(CanvasOAuthTokens("second", "refresh2", 60))
        }, clock = clock)
        val periodic = app.async { session.runScheduledSync() }
        entered.await()
        periodic.cancel()
        release.complete(Unit)
        periodic.join()
        assertEquals("refresh2", store.load()!!.oauth!!.refreshToken)
        val restarter = CanvasAccountSession(store, app, transport(), oauthBrokerId = issuer,
            refreshOAuth = { error("a consumed refresh token must not be submitted again") }, clock = clock)
        assertEquals(ApiResult.Success(Unit), restarter.runScheduledSync())
        assertEquals("second", store.load()!!.token)
    }

    @Test fun rotatedCredentialForDifferentOwnerCannotWriteSchoolData() = withSession { app ->
        saveExpired()
        val session = CanvasAccountSession(store, app, transport { CanvasResponse(200, """{"id":42}""") },
            oauthBrokerId = issuer, refreshOAuth = { ApiResult.Success(CanvasOAuthTokens("other", null, 60)) },
            clock = clock)
        assertEquals(ApiErrorCode.UNAUTHENTICATED, (session.runScheduledSync() as ApiResult.Failure).code)
        assertTrue(requests.all { it.first.endsWith("/profile") })
        assertNull(store.load())
    }

    @Test fun replacementLoginWinsEvenWhenOldBrokerRequestCompletesLater() = withSession { app ->
        saveExpired()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val session = CanvasAccountSession(store, app, transport(), oauthBrokerId = issuer, refreshOAuth = {
            entered.complete(Unit)
            release.await()
            ApiResult.Success(CanvasOAuthTokens("obsolete", "obsolete-refresh", 60))
        }, clock = clock)
        val old = app.async { session.runScheduledSync() }
        entered.await()
        assertEquals(ApiResult.Success(Unit), session.connectToken("new-personal"))
        release.complete(Unit)
        old.await()
        assertEquals("new-personal", store.load()!!.token)
        assertNull(store.load()!!.oauth)
        assertFalse(requests.any { it.second == "obsolete" })
    }

    @Test fun profileRejectionRefreshesOnceEvenBeforeAdvertisedExpiry() = withSession { app ->
        store.save(CanvasSessionStorage.Credential(owner, "first", CanvasSessionStorage.OAuth(issuer, "r", 999)))
        val session = CanvasAccountSession(store, app,
            transport { token -> if (token == "first") CanvasResponse(401, "") else CanvasResponse(200, """{"id":41}""") },
            oauthBrokerId = issuer, refreshOAuth = { ApiResult.Success(CanvasOAuthTokens("second", "r2", 60)) },
            clock = clock)
        assertEquals(ApiResult.Success(Unit), session.runScheduledSync())
        assertEquals("second", store.load()!!.token)
        assertEquals("r2", store.load()!!.oauth!!.refreshToken)
    }
}
