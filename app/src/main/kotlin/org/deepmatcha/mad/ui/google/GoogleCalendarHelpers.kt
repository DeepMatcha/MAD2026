package org.deepmatcha.mad.ui.google

import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.AuthState
import org.deepmatcha.mad.contract.ExportReceipt
import org.deepmatcha.mad.contract.ExportState
import org.deepmatcha.mad.contract.GoogleCalendarInfo
import org.deepmatcha.mad.contract.IntegrationStatus

internal fun googleConnectionStatusLabel(status: IntegrationStatus?): String {
    if (status == null) return "Not connected"
    return when {
        status.authState == AuthState.EXPIRED -> "Reconnect"
        status.connected && status.authState == AuthState.AUTHENTICATED -> "Connected"
        status.connected -> "Connected"
        else -> "Not connected"
    }
}

internal fun isGoogleConnected(status: IntegrationStatus?): Boolean =
    status != null && status.connected && status.authState != AuthState.EXPIRED

internal fun needsGoogleReconnect(status: IntegrationStatus?): Boolean =
    status?.authState == AuthState.EXPIRED

internal fun selectPrimaryWritableCalendar(
    calendars: List<GoogleCalendarInfo>,
): GoogleCalendarInfo? = calendars.firstOrNull { it.primary && it.writable }

internal fun writableGoogleCalendars(
    calendars: List<GoogleCalendarInfo>,
): List<GoogleCalendarInfo> = calendars.filter { it.writable }

internal fun exportStateLabel(
    state: ExportState,
    errorCode: ApiErrorCode? = null,
): String = when (state) {
    ExportState.SENT -> "Exported"
    ExportState.QUEUED -> "Waiting to send"
    ExportState.FAILED -> googleCalendarErrorMessage(errorCode)
    ExportState.NOT_APPLICABLE -> "Can't export this item"
}

internal fun exportReceiptLabel(receipt: ExportReceipt): String =
    exportStateLabel(receipt.state, receipt.errorCode)

internal fun googleCalendarErrorMessage(errorCode: ApiErrorCode?): String = when (errorCode) {
    ApiErrorCode.UNSUPPORTED -> "Google Calendar sign-in isn't configured in this build."
    ApiErrorCode.CANCELLED -> "Google sign-in was cancelled."
    ApiErrorCode.UNAUTHENTICATED,
    ApiErrorCode.AUTH_EXPIRED -> "Your Google session expired. Reconnect in Settings."
    ApiErrorCode.FORBIDDEN -> "You don't have permission to access this Google calendar."
    ApiErrorCode.NETWORK -> "Couldn't reach Google Calendar. Check your connection."
    ApiErrorCode.SOURCE_UNAVAILABLE -> "Google Calendar is temporarily unavailable. Try again later."
    ApiErrorCode.RATE_LIMIT -> "Too many requests to Google Calendar. Try again in a moment."
    ApiErrorCode.NOT_FOUND -> "The selected Google calendar or item wasn't found."
    ApiErrorCode.INVALID_ARGUMENT -> "Invalid Google Calendar request."
    else -> "Couldn't complete Google Calendar request. Please try again."
}
