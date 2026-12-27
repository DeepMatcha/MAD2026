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
                "학교 계정 정보를 확인하지 못했습니다. 잠시 후 학교 계정으로 다시 로그인해 주세요."
            } else connected.schoolLoginMessage())
            is ApiResult.Success -> SchoolLoginUi(message = "학교 계정을 연결했습니다.")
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
    detail == "school_login_pending" -> "아직 학교의 승인이 도착하지 않았습니다."
    code == ApiErrorCode.FORBIDDEN -> "학교 계정 연결이 승인되지 않았습니다."
    code == ApiErrorCode.AUTH_EXPIRED || code == ApiErrorCode.INVALID_ARGUMENT ->
        "학교 로그인 요청이 만료되었거나 유효하지 않습니다. 다시 시작해 주세요."
    code == ApiErrorCode.RATE_LIMIT -> "요청이 많습니다. 잠시 후 다시 시도해 주세요."
    else -> "학교 계정 연결을 완료할 수 없습니다. 네트워크 상태를 확인하고 다시 시도해 주세요."
}
