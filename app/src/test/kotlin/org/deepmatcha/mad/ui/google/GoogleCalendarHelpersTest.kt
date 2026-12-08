package org.deepmatcha.mad.ui.google

import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.AuthState
import org.deepmatcha.mad.contract.ExportReceipt
import org.deepmatcha.mad.contract.ExportState
import org.deepmatcha.mad.contract.GoogleCalendarInfo
import org.deepmatcha.mad.contract.IntegrationStatus
import org.deepmatcha.mad.contract.Provider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleCalendarHelpersTest {

    @Test
    fun connectionStatusLabelAndFlagsReflectAuthState() {
        assertEquals("Not connected", googleConnectionStatusLabel(null))
        assertFalse(isGoogleConnected(null))
        assertFalse(needsGoogleReconnect(null))

        val disconnected = IntegrationStatus(
            provider = Provider.GOOGLE_CALENDAR,
            connected = false,
            authState = AuthState.DISCONNECTED,
            sync = null,
        )
        assertEquals("Not connected", googleConnectionStatusLabel(disconnected))
        assertFalse(isGoogleConnected(disconnected))
        assertFalse(needsGoogleReconnect(disconnected))

        val connected = disconnected.copy(connected = true, authState = AuthState.AUTHENTICATED)
        assertEquals("Connected", googleConnectionStatusLabel(connected))
        assertTrue(isGoogleConnected(connected))
        assertFalse(needsGoogleReconnect(connected))

        val expired = disconnected.copy(connected = true, authState = AuthState.EXPIRED)
        assertEquals("Reconnect", googleConnectionStatusLabel(expired))
        assertFalse(isGoogleConnected(expired))
        assertTrue(needsGoogleReconnect(expired))
    }

    @Test
    fun selectPrimaryWritableCalendarRequiresBothPrimaryAndWritable() {
        val readOnlyPrimary = GoogleCalendarInfo("cal-1", "Primary RO", primary = true, writable = false)
        val writableSecondary = GoogleCalendarInfo("cal-2", "Work", primary = false, writable = true)
        val writablePrimary = GoogleCalendarInfo("cal-3", "Personal", primary = true, writable = true)

        assertNull(selectPrimaryWritableCalendar(listOf(readOnlyPrimary, writableSecondary)))
        assertEquals(
            writablePrimary,
            selectPrimaryWritableCalendar(listOf(readOnlyPrimary, writableSecondary, writablePrimary)),
        )
        assertEquals(
            listOf(writableSecondary, writablePrimary),
            writableGoogleCalendars(listOf(readOnlyPrimary, writableSecondary, writablePrimary)),
        )
    }

    @Test
    fun exportStateLabelMapsAllStatesAndErrors() {
        assertEquals("Exported", exportStateLabel(ExportState.SENT))
        assertEquals("Waiting to send", exportStateLabel(ExportState.QUEUED))
        assertEquals("Can't export this item", exportStateLabel(ExportState.NOT_APPLICABLE))
        assertEquals(
            "Couldn't reach Google Calendar. Check your connection.",
            exportStateLabel(ExportState.FAILED, ApiErrorCode.NETWORK),
        )
        assertEquals(
            "Exported",
            exportReceiptLabel(
                ExportReceipt(
                    localItemId = "item-1",
                    googleEventId = "g-1",
                    state = ExportState.SENT,
                    errorCode = null,
                )
            ),
        )
    }

    @Test
    fun googleCalendarErrorMessageHandlesKnownAndFallbackCodes() {
        assertEquals(
            "Google sign-in was cancelled.",
            googleCalendarErrorMessage(ApiErrorCode.CANCELLED),
        )
        assertEquals(
            "Google Calendar sign-in isn't configured in this build.",
            googleCalendarErrorMessage(ApiErrorCode.UNSUPPORTED),
        )
        assertEquals(
            googleCalendarErrorMessage(ApiErrorCode.UNAUTHENTICATED),
            googleCalendarErrorMessage(ApiErrorCode.AUTH_EXPIRED),
        )
        assertEquals(
            "Couldn't complete Google Calendar request. Please try again.",
            googleCalendarErrorMessage(null),
        )
    }
}
