package org.deepmatcha.mad.ui.login

import org.deepmatcha.mad.contract.ApiErrorCode

// Use the same official profile settings link as the account management screen.
internal const val ECLASS_SETTINGS_URL = "https://eclass3.cau.ac.kr/profile/settings"

private val LEADING_BEARER_PREFIX = Regex("^(?i)bearer(\\s+|$)")

/**
 * Removes a leading Bearer scheme and whitespace inserted when a token is copied.
 */
internal fun sanitizeAccessToken(raw: String): String {
    val withoutBearer = raw.trim().replaceFirst(LEADING_BEARER_PREFIX, "")
    return withoutBearer.filterNot(Char::isWhitespace)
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
