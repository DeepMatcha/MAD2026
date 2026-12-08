package org.deepmatcha.mad.ui.google

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.AppSettings
import org.deepmatcha.mad.contract.GoogleAuthResult
import org.deepmatcha.mad.contract.GoogleCalendarInfo
import org.deepmatcha.mad.contract.JobStatus
import org.deepmatcha.mad.contract.MadDependencies
import org.deepmatcha.mad.contract.Provider
import org.deepmatcha.mad.contract.SyncState
import org.deepmatcha.mad.contract.SyncStatus
import org.deepmatcha.mad.ui.settings.SettingsDivider
import org.deepmatcha.mad.ui.settings.SettingsSwitchRow
import org.deepmatcha.mad.ui.sync.formatLastSynced
import org.deepmatcha.mad.ui.sync.syncBadgePalette
import org.deepmatcha.mad.ui.sync.syncStateLabel
import org.deepmatcha.mad.ui.theme.MoaBlue
import org.deepmatcha.mad.ui.theme.MoaRed

private val GCalInk = Color(0xFF171923)
private val GCalSub = Color(0xFF8A8A99)
private val GCalSoftBlue = Color(0xFFEEF3FA)
private val GCalSoftGreen = Color(0xFFEAF7EF)
private val GCalGreenInk = Color(0xFF24804B)
private val GCalSoftAmber = Color(0xFFFFF6E5)
private val GCalAmberInk = Color(0xFF9A5B13)
private val GCalSoftRed = Color(0xFFFDECEC)
private val GCalChipBg = Color(0xFFF1F2F6)

@Composable
internal fun GoogleCalendarSettingsContent(
    dependencies: MadDependencies,
    appSettings: AppSettings,
    snackbarHostState: SnackbarHostState,
) {
    val scope = rememberCoroutineScope()

    val integrations by remember(dependencies) {
        dependencies.integrations.observeIntegrations()
    }.collectAsState(initial = emptyList())
    val googleStatus = integrations.firstOrNull { it.provider == Provider.GOOGLE_CALENDAR }
    val connected = isGoogleConnected(googleStatus)
    val needsReconnect = needsGoogleReconnect(googleStatus)

    val syncStatus by remember(dependencies) {
        dependencies.sync.observeSyncStatus(Provider.GOOGLE_CALENDAR)
    }.collectAsState(initial = SyncStatus(SyncState.IDLE, null, null, null))

    var activeSyncJobId by rememberSaveable { mutableStateOf<String?>(null) }
    val syncJobState by remember(dependencies, activeSyncJobId) {
        val id = activeSyncJobId
        if (id != null) dependencies.sync.observeSyncJob(id) else flowOf(null)
    }.collectAsState(initial = null)
    var handledSyncJobId by remember { mutableStateOf<String?>(null) }

    var calendars by remember { mutableStateOf<List<GoogleCalendarInfo>>(emptyList()) }
    var loadingCalendars by remember { mutableStateOf(false) }
    var calendarsError by remember { mutableStateOf<String?>(null) }

    var authBusy by remember { mutableStateOf(false) }
    var autoExportBusy by remember { mutableStateOf(false) }
    var showDisconnectDialog by remember { mutableStateOf(false) }
    var pendingAuthRequestId by remember { mutableStateOf<String?>(null) }

    suspend fun loadCalendars() {
        loadingCalendars = true
        calendarsError = null
        when (val result = dependencies.googleCalendar.getGoogleCalendars()) {
            is ApiResult.Success -> calendars = result.data
            is ApiResult.Failure -> {
                calendars = emptyList()
                calendarsError = googleCalendarErrorMessage(result.code)
            }
        }
        loadingCalendars = false
    }

    LaunchedEffect(connected) {
        if (connected) {
            loadCalendars()
        } else {
            calendars = emptyList()
            calendarsError = null
        }
    }

    LaunchedEffect(activeSyncJobId, syncJobState?.state) {
        val id = activeSyncJobId ?: return@LaunchedEffect
        val state = syncJobState?.state ?: return@LaunchedEffect
        if (state == JobStatus.QUEUED || state == JobStatus.RUNNING || handledSyncJobId == id) {
            return@LaunchedEffect
        }
        handledSyncJobId = id
        when (state) {
            JobStatus.SUCCEEDED, JobStatus.PARTIAL -> {
                snackbarHostState.showSnackbar("Google Calendar refreshed.")
                if (connected) loadCalendars()
            }
            JobStatus.FAILED, JobStatus.CANCELLED -> {
                snackbarHostState.showSnackbar(
                    googleCalendarErrorMessage(syncJobState?.errorCode)
                )
            }
            else -> Unit
        }
    }

    fun handleAuthActivityResult(activityResult: ActivityResult) {
        val requestId = pendingAuthRequestId
        pendingAuthRequestId = null
        if (requestId == null) {
            authBusy = false
            return
        }
        scope.launch {
            when (
                val result = dependencies.integrations.completeGoogleAuth(
                    GoogleAuthResult(
                        requestId = requestId,
                        resultCode = activityResult.resultCode,
                        data = activityResult.data,
                    )
                )
            ) {
                is ApiResult.Success -> {
                    snackbarHostState.showSnackbar("Google Calendar connected.")
                }
                is ApiResult.Failure -> {
                    snackbarHostState.showSnackbar(googleCalendarErrorMessage(result.code))
                }
            }
            authBusy = false
        }
    }

    val intentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
        onResult = ::handleAuthActivityResult,
    )

    val intentSenderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
        onResult = ::handleAuthActivityResult,
    )

    fun startGoogleAuth() {
        if (authBusy) return
        scope.launch {
            authBusy = true
            when (val result = dependencies.integrations.beginGoogleAuth()) {
                is ApiResult.Success -> {
                    val req = result.data
                    pendingAuthRequestId = req.requestId
                    val launched = when {
                        req.launchIntent != null -> runCatching {
                            intentLauncher.launch(req.launchIntent!!)
                        }.isSuccess
                        req.intentSender != null -> runCatching {
                            intentSenderLauncher.launch(req.intentSender!!)
                        }.isSuccess
                        else -> false
                    }
                    if (!launched) {
                        pendingAuthRequestId = null
                        authBusy = false
                        snackbarHostState.showSnackbar(
                            "Couldn't open Google sign-in on this device."
                        )
                    }
                }
                is ApiResult.Failure -> {
                    authBusy = false
                    snackbarHostState.showSnackbar(googleCalendarErrorMessage(result.code))
                }
            }
        }
    }

    val statusPalette = when {
        connected -> GCalSoftGreen to GCalGreenInk
        needsReconnect -> GCalSoftAmber to GCalAmberInk
        else -> GCalChipBg to GCalSub
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "Google account",
                color = GCalInk,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = when {
                    needsReconnect -> "Session expired. Reconnect to keep calendars in sync."
                    connected -> "Read-only import from Google Calendar"
                    else -> "Import Google events and export your app events"
                },
                color = GCalSub,
                fontSize = 12.sp,
            )
        }
        Spacer(Modifier.size(10.dp))
        Text(
            text = googleConnectionStatusLabel(googleStatus),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(statusPalette.first)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            color = statusPalette.second,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!connected) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MoaBlue)
                    .clickable(enabled = !authBusy, onClick = ::startGoogleAuth)
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = when {
                        authBusy -> "Connecting…"
                        needsReconnect -> "Reconnect"
                        else -> "Connect"
                    },
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        } else {
            val isSyncing = syncStatus.state == SyncState.RUNNING ||
                syncJobState?.state == JobStatus.QUEUED ||
                syncJobState?.state == JobStatus.RUNNING
            Row(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(GCalSoftBlue)
                    .clickable(enabled = !isSyncing && !authBusy) {
                        scope.launch {
                            when (val result = dependencies.sync.startSync(Provider.GOOGLE_CALENDAR)) {
                                is ApiResult.Success -> {
                                    handledSyncJobId = null
                                    activeSyncJobId = result.data
                                }
                                is ApiResult.Failure -> {
                                    snackbarHostState.showSnackbar(
                                        googleCalendarErrorMessage(result.code)
                                    )
                                }
                            }
                        }
                    }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = null,
                    tint = MoaBlue,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    text = if (isSyncing) "Refreshing…" else "Refresh now",
                    color = MoaBlue,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(GCalSoftRed)
                    .clickable(enabled = !authBusy) { showDisconnectDialog = true }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Disconnect",
                    color = MoaRed,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }

    if (connected) {
        val syncRunning = syncStatus.state == SyncState.RUNNING ||
            syncJobState?.state == JobStatus.QUEUED ||
            syncJobState?.state == JobStatus.RUNNING
        if (syncRunning) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(100.dp)),
                color = MoaBlue,
                trackColor = GCalSoftBlue,
            )
            Spacer(Modifier.height(10.dp))
        }

        SettingsDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Last sync",
                    color = GCalInk,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = formatLastSynced(syncStatus.lastSuccessAt),
                    color = GCalSub,
                    fontSize = 12.sp,
                )
            }
            val (badgeBg, badgeFg) = syncBadgePalette(syncStatus.state)
            Text(
                text = syncStateLabel(syncStatus.state),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(badgeBg)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                color = badgeFg,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        SettingsDivider()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Calendars",
                color = GCalInk,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            when {
                loadingCalendars -> {
                    Text(
                        text = "Loading calendars…",
                        color = GCalSub,
                        fontSize = 12.sp,
                    )
                }
                calendarsError != null -> {
                    Text(
                        text = calendarsError.orEmpty(),
                        color = MoaRed,
                        fontSize = 12.sp,
                    )
                }
                calendars.isEmpty() -> {
                    Text(
                        text = "No Google calendars found.",
                        color = GCalSub,
                        fontSize = 12.sp,
                    )
                }
                else -> {
                    calendars.forEach { cal ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = cal.name,
                                modifier = Modifier.weight(1f),
                                color = GCalInk,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (cal.primary) {
                                Text(
                                    text = "Primary",
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(GCalSoftBlue)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                    color = MoaBlue,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            if (!cal.writable) {
                                Text(
                                    text = "Read-only",
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(GCalChipBg)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                    color = GCalSub,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }

        SettingsDivider()
        val primaryWritable = selectPrimaryWritableCalendar(calendars)
        val canToggleAutoExport = primaryWritable != null && !autoExportBusy
        SettingsSwitchRow(
            title = "Export my events automatically",
            subtitle = if (primaryWritable != null) {
                "Only events you create in the app are exported."
            } else {
                "No writable primary calendar available. Only events you create in the app are exported."
            },
            checked = appSettings.googleAutoExport && primaryWritable != null,
            enabled = canToggleAutoExport,
            onCheckedChange = { checked ->
                val targetId = primaryWritable?.id ?: return@SettingsSwitchRow
                scope.launch {
                    autoExportBusy = true
                    when (
                        val result = dependencies.googleCalendar.setAutoExport(
                            enabled = checked,
                            calendarId = if (checked) targetId else null,
                        )
                    ) {
                        is ApiResult.Success -> Unit
                        is ApiResult.Failure -> {
                            snackbarHostState.showSnackbar(googleCalendarErrorMessage(result.code))
                        }
                    }
                    autoExportBusy = false
                }
            },
        )
    }

    if (showDisconnectDialog) {
        AlertDialog(
            onDismissRequest = { if (!authBusy) showDisconnectDialog = false },
            title = { Text("Disconnect Google Calendar?") },
            text = {
                Text("Imported Google events will stop syncing, and automatic export will turn off.")
            },
            confirmButton = {
                TextButton(
                    enabled = !authBusy,
                    onClick = {
                        scope.launch {
                            authBusy = true
                            when (val result = dependencies.integrations.disconnectGoogle()) {
                                is ApiResult.Success -> {
                                    showDisconnectDialog = false
                                    calendars = emptyList()
                                    snackbarHostState.showSnackbar("Google Calendar disconnected.")
                                }
                                is ApiResult.Failure -> {
                                    snackbarHostState.showSnackbar(
                                        googleCalendarErrorMessage(result.code)
                                    )
                                }
                            }
                            authBusy = false
                        }
                    },
                ) {
                    Text("Disconnect", color = MoaRed)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !authBusy,
                    onClick = { showDisconnectDialog = false },
                ) {
                    Text("Cancel")
                }
            },
        )
    }
}
