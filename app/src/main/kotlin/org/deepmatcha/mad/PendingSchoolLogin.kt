package org.deepmatcha.mad

import org.deepmatcha.mad.backend.CanvasOAuthTokens
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult

internal data class SchoolLoginUi(val busy: Boolean = false, val pending: Boolean = false, val message: String? = null)

internal class PendingSchoolLogin private constructor(private val state: String, private val verifier: String) {
    // The broker emits one canonical URI. The state alphabet requires no URI escaping.
    fun acceptsCallback(rawUri: String): Boolean = rawUri == "mad2026://school-login/callback?state=$state"

    suspend fun complete(
        exchange: suspend (String, String) -> ApiResult<CanvasOAuthTokens>,
        connect: suspend (CanvasOAuthTokens) -> ApiResult<Unit>,
    ): SchoolLoginUi = when (val issued = exchange(state, verifier)) {
        is ApiResult.Failure -> SchoolLoginUi(pending = issued.retryable, message = issued.schoolLoginMessage())
        is ApiResult.Success -> when (val connected = connect(issued.data)) {
            // The exchange already consumed the one-use code, even if the account could not be connected.
            is ApiResult.Failure -> SchoolLoginUi(message = if (connected.retryable) {
                "Could not verify the school account. Try signing in again."
            } else connected.schoolLoginMessage())
            is ApiResult.Success -> SchoolLoginUi(message = "School account connected.")
        }
    }

    companion object {
        const val LIFETIME_MS = 600_000L
        private val stateFormat = Regex("[A-Za-z0-9_-]{32,128}")
        private val verifierFormat = Regex("[A-Za-z0-9._~-]{43,128}")

        fun restore(configuredBase: String?, savedBase: String?, state: String?, verifier: String?,
                    expiresAt: Long, now: Long): PendingSchoolLogin? {
            if (configuredBase.isNullOrBlank() || savedBase != configuredBase || expiresAt <= now ||
                state == null || !stateFormat.matches(state) ||
                verifier == null || !verifierFormat.matches(verifier)) return null
            return PendingSchoolLogin(state, verifier)
        }
    }
}

internal fun ApiResult.Failure.schoolLoginMessage(): String = when {
    detail == "school_login_pending" -> "Waiting for school account approval."
    code == ApiErrorCode.FORBIDDEN -> "The school account connection was denied."
    code == ApiErrorCode.AUTH_EXPIRED || code == ApiErrorCode.INVALID_ARGUMENT ->
        "The sign-in request expired or is invalid. Start again."
    code == ApiErrorCode.RATE_LIMIT -> "Too many requests. Try again shortly."
    else -> "Could not connect the school account. Check your connection and try again."
}
