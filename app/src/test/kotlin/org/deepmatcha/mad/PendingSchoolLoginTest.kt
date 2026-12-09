package org.deepmatcha.mad

import kotlinx.coroutines.runBlocking
import org.deepmatcha.mad.backend.CanvasOAuthTokens
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.junit.Assert.*
import org.junit.Test

class PendingSchoolLoginTest {
    private val base = "https://mad.example.edu/school"
    private val state = "aB-_".repeat(10) + "123"
    private val verifier = "abcdef0123456789".repeat(4)
    private val deadline = 101_000L
    private val callback = "mad2026://school-login/callback?state=$state"

    private fun restore(configured: String? = base, saved: String? = base, savedState: String? = state,
                        proof: String? = verifier, now: Long = deadline - 1) =
        PendingSchoolLogin.restore(configured, saved, savedState, proof, deadline, now)

    @Test fun savedRequestCanResumeAfterAppRecreationAndOnlyForTheConfiguredBroker() {
        val restored = requireNotNull(restore())
        assertTrue(restored.acceptsCallback(callback))
        assertNull(restore(configured = null, saved = null))
        assertNull(restore(configured = "https://unrelated.example/school"))
        assertNull(restore(saved = "https://mad.example.edu/different-path"))
        assertNull(restore(now = deadline))
        assertNull(restore(now = deadline + 1))
        assertNull(restore(savedState = null))
        assertNull(restore(savedState = "&state=$state"))
        assertNull(restore(proof = null))
        assertNull(restore(proof = "partial"))
    }

    @Test fun rejectedCallbacksDoNotMatchOrReplaceTheOriginalRequest() {
        val pending = requireNotNull(restore())
        val invalid = listOf(
            callback.replace("mad2026:", "https:"),
            callback.replace("school-login/", "school-login.example/"),
            callback.replace("school-login/", "user@school-login/"),
            callback.replace("school-login/", "school-login:443/"),
            callback.replace("/callback?", "/callback/another?"),
            callback.replace("/callback?", "/%63allback?"),
            callback.replace("state=", "st%61te="),
            callback.replace(state, "X".repeat(43)),
            "$callback&state=$state", "$callback&extra=1", "$callback#", "$callback#fragment",
            callback.substringBefore('?'), callback.substringBefore('=') + "=",
        )
        invalid.forEach { assertFalse(it, pending.acceptsCallback(it)) }
        assertTrue(pending.acceptsCallback(callback))
    }

    @Test fun temporaryOrPendingExchangeCanRetryAndThenConnect() = runBlocking {
        val pending = requireNotNull(restore())
        for (failure in listOf(ApiResult.Failure(ApiErrorCode.CONFLICT, true, "school_login_pending"),
                               ApiResult.Failure(ApiErrorCode.NETWORK, true))) {
            val result = pending.complete({ _, _ -> failure }, { error("no tokens issued") })
            assertTrue(result.pending)
            assertNotNull(result.message)
        }
        val issued = CanvasOAuthTokens("test-access", "test-refresh", 3600)
        val result = pending.complete(
            exchange = { restoredState, restoredVerifier ->
                assertEquals(state, restoredState)
                assertEquals(verifier, restoredVerifier)
                ApiResult.Success(issued)
            },
            connect = { tokens -> assertSame(issued, tokens); ApiResult.Success(Unit) },
        )
        assertFalse(result.pending)
        assertEquals("School account connected.", result.message)
    }

    @Test fun denialAndAlreadyRedeemedCodeCannotBeRetried() = runBlocking {
        val pending = requireNotNull(restore())
        val denied = pending.complete({ _, _ -> ApiResult.Failure(ApiErrorCode.FORBIDDEN, false) },
                                      { error("denied request must not connect") })
        assertFalse(denied.pending)
        assertEquals("The school account connection was denied.", denied.message)
        val afterRedemption = pending.complete(
            { _, _ -> ApiResult.Success(CanvasOAuthTokens("test-access", "test-refresh", 3600)) },
            { ApiResult.Failure(ApiErrorCode.NETWORK, true) },
        )
        assertFalse(afterRedemption.pending)
    }
}
