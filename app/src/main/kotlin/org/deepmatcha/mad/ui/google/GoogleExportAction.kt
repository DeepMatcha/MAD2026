package org.deepmatcha.mad.ui.google

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.ExportReceipt
import org.deepmatcha.mad.contract.ExportState
import org.deepmatcha.mad.contract.GoogleCalendarInfo
import org.deepmatcha.mad.contract.MadDependencies
import org.deepmatcha.mad.contract.Provider
import org.deepmatcha.mad.ui.theme.MoaBlue
import org.deepmatcha.mad.ui.theme.MoaRed

private val ExportInk = Color(0xFF171923)
private val ExportSub = Color(0xFF8A8A99)
private val ExportBorder = Color(0xFFE6E6EC)
private val ExportSoftBlue = Color(0xFFEEF3FA)
private val ExportSoftGreen = Color(0xFFEAF7EF)
private val ExportGreenInk = Color(0xFF24804B)
private val ExportSoftAmber = Color(0xFFFFF6E5)
private val ExportAmberInk = Color(0xFF9A5B13)
private val ExportSoftRed = Color(0xFFFDECEC)
private val ExportNeutralBg = Color(0xFFF1F2F6)

@Composable
internal fun GoogleExportAction(
    itemId: String,
    dependencies: MadDependencies,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()

    val integrations by remember(dependencies) {
        dependencies.integrations.observeIntegrations()
    }.collectAsState(initial = emptyList())
    val googleStatus = integrations.firstOrNull { it.provider == Provider.GOOGLE_CALENDAR }
    if (!isGoogleConnected(googleStatus)) return

    var busy by remember(itemId) { mutableStateOf(false) }
    var lastReceipt by remember(itemId) { mutableStateOf<ExportReceipt?>(null) }
    var failureMessage by remember(itemId) { mutableStateOf<String?>(null) }
    var lastCalendarId by remember(itemId) { mutableStateOf<String?>(null) }
    var calendarChoices by remember(itemId) { mutableStateOf<List<GoogleCalendarInfo>?>(null) }

    fun performExport(calendarId: String) {
        scope.launch {
            busy = true
            failureMessage = null
            lastCalendarId = calendarId
            when (
                val result = dependencies.googleCalendar.exportToGoogle(
                    localItemIds = listOf(itemId),
                    calendarId = calendarId,
                )
            ) {
                is ApiResult.Success -> {
                    lastReceipt = result.data
                    failureMessage = null
                }
                is ApiResult.Failure -> {
                    lastReceipt = null
                    failureMessage = googleCalendarErrorMessage(result.code)
                }
            }
            busy = false
        }
    }

    fun startExportFlow() {
        if (busy) return
        scope.launch {
            busy = true
            failureMessage = null
            when (val result = dependencies.googleCalendar.getGoogleCalendars()) {
                is ApiResult.Success -> {
                    val writable = writableGoogleCalendars(result.data)
                    when {
                        writable.isEmpty() -> {
                            busy = false
                            lastReceipt = null
                            failureMessage = "No writable Google calendar found."
                        }
                        writable.size == 1 -> {
                            busy = false
                            performExport(writable.first().id)
                        }
                        else -> {
                            busy = false
                            calendarChoices = writable
                        }
                    }
                }
                is ApiResult.Failure -> {
                    busy = false
                    lastReceipt = null
                    failureMessage = googleCalendarErrorMessage(result.code)
                }
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(ExportSoftBlue)
                .border(1.dp, ExportBorder, RoundedCornerShape(12.dp))
                .clickable(enabled = !busy, onClick = ::startExportFlow)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.CloudUpload,
                contentDescription = null,
                tint = MoaBlue,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (busy) "Exporting…" else "Export to Google Calendar",
                color = MoaBlue,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        val receipt = lastReceipt
        if (receipt != null) {
            when (receipt.state) {
                ExportState.SENT -> {
                    ExportStatusChip(
                        text = exportReceiptLabel(receipt),
                        bg = ExportSoftGreen,
                        fg = ExportGreenInk,
                    )
                }
                ExportState.QUEUED -> {
                    ExportStatusChip(
                        text = exportReceiptLabel(receipt),
                        bg = ExportSoftAmber,
                        fg = ExportAmberInk,
                    )
                }
                ExportState.NOT_APPLICABLE -> {
                    ExportStatusChip(
                        text = exportReceiptLabel(receipt),
                        bg = ExportNeutralBg,
                        fg = ExportSub,
                    )
                }
                ExportState.FAILED -> {
                    ExportFailureRow(
                        message = exportReceiptLabel(receipt),
                        enabled = !busy,
                        onRetry = {
                            val calId = lastCalendarId
                            if (calId != null) performExport(calId) else startExportFlow()
                        },
                    )
                }
            }
        } else if (failureMessage != null) {
            ExportFailureRow(
                message = failureMessage.orEmpty(),
                enabled = !busy,
                onRetry = {
                    val calId = lastCalendarId
                    if (calId != null) performExport(calId) else startExportFlow()
                },
            )
        }
    }

    calendarChoices?.let { choices ->
        AlertDialog(
            onDismissRequest = { calendarChoices = null },
            title = { Text("Choose a Google calendar") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    choices.forEach { cal ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFFF8F9FB))
                                .clickable {
                                    calendarChoices = null
                                    performExport(cal.id)
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = cal.name,
                                modifier = Modifier.weight(1f),
                                color = ExportInk,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (cal.primary) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Primary",
                                    color = MoaBlue,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { calendarChoices = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun ExportStatusChip(
    text: String,
    bg: Color,
    fg: Color,
) {
    Text(
        text = text,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        color = fg,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun ExportFailureRow(
    message: String,
    enabled: Boolean,
    onRetry: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ExportSoftRed)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = message,
            modifier = Modifier.weight(1f),
            color = MoaRed,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.width(8.dp))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White)
                .clickable(enabled = enabled, onClick = onRetry)
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Refresh,
                contentDescription = null,
                tint = MoaRed,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = "Retry",
                color = MoaRed,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
