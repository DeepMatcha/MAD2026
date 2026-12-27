package org.deepmatcha.mad.ui.login

import org.deepmatcha.mad.contract.ApiErrorCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenLoginLogicTest {

    @Test
    fun sanitizeAccessToken_trimsWhitespaceAndLineBreaks() {
        assertEquals("abc~123", sanitizeAccessToken("  abc~123 \n "))
        assertEquals("abc~123", sanitizeAccessToken("abc\r\n  ~123"))
    }

    @Test
    fun sanitizeAccessToken_stripsLeadingBearerCaseInsensitively() {
        assertEquals("tok_123", sanitizeAccessToken("Bearer tok_123"))
        assertEquals("tok_123", sanitizeAccessToken("  bearer   tok_123\n"))
        assertEquals("tok_123", sanitizeAccessToken("BEARER\ttok_123"))
        assertEquals("tok_123", sanitizeAccessToken("Bearer\ntok_123"))
    }

    @Test
    fun sanitizeAccessToken_returnsEmptyForBlankOrBearerOnly() {
        assertEquals("", sanitizeAccessToken("   \n\t "))
        assertEquals("", sanitizeAccessToken("Bearer   "))
    }

    @Test
    fun mapTokenLoginError_mapsAuthErrorsToFieldError() {
        val codes = listOf(
            ApiErrorCode.UNAUTHENTICATED,
            ApiErrorCode.AUTH_EXPIRED,
            ApiErrorCode.INVALID_ARGUMENT
        )
        for (code in codes) {
            val mapped = mapTokenLoginError(code)
            assertTrue("Expected FieldError for $code", mapped is TokenLoginError.FieldError)
            assertEquals(
                "Invalid or expired token. Check your token or generate a new one.",
                mapped?.message
            )
        }
    }

    @Test
    fun mapTokenLoginError_mapsForbiddenToPermissionFieldError() {
        val mapped = mapTokenLoginError(ApiErrorCode.FORBIDDEN)
        assertTrue(mapped is TokenLoginError.FieldError)
        assertEquals(
            "This token doesn't have permission to read your courses.",
            mapped?.message
        )
    }

    @Test
    fun mapTokenLoginError_mapsTransientErrorsToDistinctBanners() {
        assertEquals(
            TokenLoginError.BannerError("You're offline. Check your connection and try again."),
            mapTokenLoginError(ApiErrorCode.NETWORK)
        )
        assertEquals(
            TokenLoginError.BannerError("eClass isn't responding right now. Try again later."),
            mapTokenLoginError(ApiErrorCode.SOURCE_UNAVAILABLE)
        )
        assertEquals(
            TokenLoginError.BannerError("Too many attempts. Wait a moment and try again."),
            mapTokenLoginError(ApiErrorCode.RATE_LIMIT)
        )
    }

    @Test
    fun mapTokenLoginError_mapsCancelledToNull() {
        assertNull(mapTokenLoginError(ApiErrorCode.CANCELLED))
    }

    @Test
    fun mapTokenLoginError_coversAllRemainingErrorCodesAsBanner() {
        val fallbackCodes = listOf(
            ApiErrorCode.NOT_FOUND,
            ApiErrorCode.UNSUPPORTED,
            ApiErrorCode.PARSE_FAILED,
            ApiErrorCode.CONFLICT,
            ApiErrorCode.INTERNAL
        )
        for (code in fallbackCodes) {
            assertEquals(
                TokenLoginError.BannerError("Something went wrong. Try again."),
                mapTokenLoginError(code)
            )
        }
        // Ensures every enum value in ApiErrorCode is accounted for.
        assertEquals(13, ApiErrorCode.entries.size)
    }
}
