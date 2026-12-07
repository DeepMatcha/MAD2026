package org.deepmatcha.mad.ui.login

import org.deepmatcha.mad.contract.ApiErrorCode

/**
 * Placeholder URL for the CAU eClass token settings page.
 * Verify the exact path after signing in to CAU eClass.
 */
internal const val ECLASS_SETTINGS_URL = "https://eclass3.cau.ac.kr/profile/settings"

private val LEADING_BEARER_PREFIX = Regex("^(?i)bearer(\\s+|$)")
private val LINE_BREAKS = Regex("[\\r\\n]+")

/**
 * Strips leading/trailing whitespace, accidental line breaks, and a leading
 * "Bearer " prefix (case-insensitive) so pasted tokens match backend validation.
 */
internal fun sanitizeAccessToken(raw: String): String {
    val withoutBearer = raw.trim().replaceFirst(LEADING_BEARER_PREFIX, "")
    return withoutBearer.replace(LINE_BREAKS, "").trim()
}

/**
 * Separates token-specific failures (red input border + disabled CTA until edited)
 * from transient/server failures (normal input border + banner + "Try again").
 */
internal sealed interface TokenLoginError {
    val message: String

    data class FieldError(override val message: String) : TokenLoginError
    data class BannerError(override val message: String) : TokenLoginError
}

/**
 * Maps every [ApiErrorCode] exhaustively to either an inline field error,
 * a separate banner error, or null when the attempt was cancelled.
 */
internal fun mapTokenLoginError(code: ApiErrorCode): TokenLoginError? = when (code) {
    ApiErrorCode.UNAUTHENTICATED,
    ApiErrorCode.AUTH_EXPIRED,
    ApiErrorCode.INVALID_ARGUMENT ->
        TokenLoginError.FieldError(
            "Invalid or expired token. Check your token or generate a new one."
        )

    ApiErrorCode.FORBIDDEN ->
        TokenLoginError.FieldError(
            "This token doesn't have permission to read your courses."
        )

    ApiErrorCode.NETWORK ->
        TokenLoginError.BannerError(
            "You're offline. Check your connection and try again."
        )

    ApiErrorCode.SOURCE_UNAVAILABLE ->
        TokenLoginError.BannerError(
            "eClass isn't responding right now. Try again later."
        )

    ApiErrorCode.RATE_LIMIT ->
        TokenLoginError.BannerError(
            "Too many attempts. Wait a moment and try again."
        )

    ApiErrorCode.CANCELLED -> null

    ApiErrorCode.NOT_FOUND,
    ApiErrorCode.UNSUPPORTED,
    ApiErrorCode.PARSE_FAILED,
    ApiErrorCode.CONFLICT,
    ApiErrorCode.INTERNAL ->
        TokenLoginError.BannerError(
            "Something went wrong. Try again."
        )
}
