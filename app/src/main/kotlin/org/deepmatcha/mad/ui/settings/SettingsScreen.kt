package org.deepmatcha.mad.ui.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.contract.AIConfigPublic
import org.deepmatcha.mad.contract.AIMode
import org.deepmatcha.mad.contract.AIReadiness
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.AppSettings
import org.deepmatcha.mad.contract.AppSettingsPatch
import org.deepmatcha.mad.contract.NotificationSettings
import org.deepmatcha.mad.contract.NotificationSettingsPatch
import org.deepmatcha.mad.contract.PatchField
import org.deepmatcha.mad.contract.Provider
import org.deepmatcha.mad.contract.SyncState
import org.deepmatcha.mad.contract.SyncStatus
import org.deepmatcha.mad.ui.analysis.aiModeLabel
import org.deepmatcha.mad.ui.analysis.aiReadinessLabel
import org.deepmatcha.mad.ui.analysis.analysisErrorMessage
import org.deepmatcha.mad.ui.google.GoogleCalendarSettingsContent
import org.deepmatcha.mad.ui.sync.formatLastSynced
import org.deepmatcha.mad.ui.sync.syncBadgePalette
import org.deepmatcha.mad.ui.sync.syncStateLabel
import org.deepmatcha.mad.ui.theme.MoaBlue
import org.deepmatcha.mad.ui.theme.MoaRed

private val SettingsBg = Color(0xFFF8F9FB)
private val SettingsInk = Color(0xFF171923)
private val SettingsSub = Color(0xFF8A8A99)
private val SettingsBorder = Color(0xFFE6E6EC)
private val SettingsSoftBlue = Color(0xFFEEF3FA)
private val SettingsSoftGreen = Color(0xFFEAF7EF)
private val SettingsGreenInk = Color(0xFF24804B)
private val SettingsSoftAmber = Color(0xFFFFF6E5)
private val SettingsAmberBorder = Color(0xFFF5D89A)
private val SettingsAmberInk = Color(0xFF9A5B13)

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenSyncStatus: () -> Unit = {},
    onOpenHiddenItems: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val dependencies = remember(context.applicationContext) {
        (context.applicationContext as MadApplication).dependencies
    }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val appSettings by remember(dependencies) {
        dependencies.settings.observeSettings()
    }.collectAsState(initial = AppSettings())

    val notificationSettings by remember(dependencies) {
        dependencies.settings.observeNotificationSettings()
    }.collectAsState(initial = NotificationSettings())

    val syncStatus by remember(dependencies) {
        dependencies.sync.observeSyncStatus(Provider.SCHOOL)
    }.collectAsState(initial = SyncStatus(SyncState.IDLE, null, null, null))

    var aiConfig by remember {
        mutableStateOf(
            AIConfigPublic(
                baseUrl = null,
                modelId = null,
                configured = false,
                connected = false,
                mode = AIMode.DISABLED,
                readiness = AIReadiness.DISABLED,
            )
        )
    }
    var aiBaseUrl by remember { mutableStateOf("") }
    var aiApiKey by remember { mutableStateOf("") }
    var aiModelId by remember { mutableStateOf("") }
    var aiBusy by remember { mutableStateOf(false) }
    var aiTestStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    suspend fun reloadAiConfig() {
        when (val result = dependencies.analysis.getAIConfig()) {
            is ApiResult.Success -> {
                aiConfig = result.data
                if (aiBaseUrl.isBlank() && !result.data.baseUrl.isNullOrBlank()) {
                    aiBaseUrl = result.data.baseUrl.orEmpty()
                }
                if (aiModelId.isBlank() && !result.data.modelId.isNullOrBlank()) {
                    aiModelId = result.data.modelId.orEmpty()
                }
            }
            is ApiResult.Failure -> Unit
        }
    }

    LaunchedEffect(dependencies) {
        reloadAiConfig()
    }

    var notificationPermissionGranted by remember {
        mutableStateOf(hasNotificationPermission(context))
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationPermissionGranted = granted || hasNotificationPermission(context)
        scope.launch {
            refreshBackendNotificationDelivery(dependencies)
        }
    }

    DisposableEffect(lifecycleOwner, context, dependencies) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowGranted = hasNotificationPermission(context)
                val becameGranted = !notificationPermissionGranted && nowGranted
                notificationPermissionGranted = nowGranted
                if (becameGranted) {
                    scope.launch {
                        refreshBackendNotificationDelivery(dependencies)
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun updateApp(patch: AppSettingsPatch) {
        scope.launch {
            val result = dependencies.settings.updateSettings(patch)
            if (result is ApiResult.Failure) {
                snackbarHostState.showSnackbar("Couldn't save setting. Please try again.")
            }
        }
    }

    fun updateNotification(patch: NotificationSettingsPatch) {
        scope.launch {
            val result = dependencies.settings.updateNotificationSettings(patch)
            if (result is ApiResult.Failure) {
                snackbarHostState.showSnackbar("Couldn't save notification setting. Please try again.")
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = SettingsBg,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "Back",
                        tint = SettingsInk,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Text(
                    text = "Settings",
                    color = SettingsInk,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                item(key = "general-section") {
                    SettingsSection(title = "General") {
                        SettingsSwitchRow(
                            title = "Show completed items",
                            subtitle = "Display finished assignments and tasks in Home and Weekly",
                            checked = appSettings.showCompletedItems,
                            onCheckedChange = { checked ->
                                updateApp(AppSettingsPatch(showCompletedItems = PatchField.Set(checked)))
                            }
                        )
                        SettingsDivider()
                        SettingsDropdownRow(
                            title = "Auto sync interval",
                            subtitle = "How often school data refreshes in the background",
                            selectedLabel = formatSyncInterval(appSettings.syncIntervalMinutes),
                            options = SyncIntervalOptionsMinutes,
                            optionLabel = ::formatSyncInterval,
                            selectedOption = appSettings.syncIntervalMinutes,
                            onSelect = { minutes ->
                                if (minutes != appSettings.syncIntervalMinutes) {
                                    updateApp(AppSettingsPatch(syncIntervalMinutes = PatchField.Set(minutes)))
                                }
                            }
                        )
                    }
                }

                item(key = "school-sync-section") {
                    SettingsSection(title = "School sync") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenSyncStatus)
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Sync status & courses",
                                    color = SettingsInk,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = formatLastSynced(syncStatus.lastSuccessAt),
                                    color = SettingsSub,
                                    fontSize = 12.sp
                                )
                            }
                            val syncBadge = syncBadgePalette(
                                syncStatus.state,
                                syncStatus.lastSuccessAt
                            )
                            Text(
                                text = syncStateLabel(syncStatus.state, syncStatus.lastSuccessAt),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(syncBadge.bg)
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                color = syncBadge.fg,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Open school sync",
                                tint = SettingsSub,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        SettingsDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenHiddenItems)
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Hidden items",
                                    color = SettingsInk,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Restore hidden assignments and notices",
                                    color = SettingsSub,
                                    fontSize = 12.sp
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Open hidden items",
                                tint = SettingsSub,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                item(key = "google-calendar-section") {
                    SettingsSection(title = "Google Calendar") {
                        GoogleCalendarSettingsContent(
                            dependencies = dependencies,
                            appSettings = appSettings,
                            snackbarHostState = snackbarHostState,
                        )
                    }
                }

                item(key = "ai-analysis-section") {
                    SettingsSection(title = "AI analysis") {
                        AiAnalysisSectionContent(
                            config = aiConfig,
                            baseUrl = aiBaseUrl,
                            onBaseUrlChange = {
                                aiBaseUrl = it
                                aiTestStatus = null
                            },
                            serverKeyInput = aiApiKey,
                            onServerKeyInputChange = {
                                aiApiKey = it
                                aiTestStatus = null
                            },
                            modelId = aiModelId,
                            onModelIdChange = {
                                aiModelId = it
                                aiTestStatus = null
                            },
                            busy = aiBusy,
                            testStatus = aiTestStatus,
                            autoAnalyze = appSettings.autoAnalyze,
                            autoApplyAIResult = appSettings.autoApplyAIResult,
                            onSelectMode = { mode ->
                                if (mode == AIMode.CHATGPT_SUBSCRIPTION || aiBusy) return@AiAnalysisSectionContent
                                scope.launch {
                                    aiBusy = true
                                    aiTestStatus = null
                                    when (val result = dependencies.analysis.setAIMode(mode)) {
                                        is ApiResult.Success -> reloadAiConfig()
                                        is ApiResult.Failure -> {
                                            snackbarHostState.showSnackbar(
                                                analysisErrorMessage(result.code)
                                            )
                                        }
                                    }
                                    aiBusy = false
                                }
                            },
                            onSaveServer = {
                                val trimmedUrl = aiBaseUrl.trim()
                                if (trimmedUrl.isEmpty()) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Enter a server Base URL.")
                                    }
                                    return@AiAnalysisSectionContent
                                }
                                scope.launch {
                                    aiBusy = true
                                    aiTestStatus = null
                                    val keyToSave = aiApiKey
                                    val result = dependencies.analysis.setAIConfig(
                                        trimmedUrl,
                                        keyToSave,
                                        aiModelId.trim().takeIf { it.isNotEmpty() },
                                    )
                                    when (result) {
                                        is ApiResult.Success -> {
                                            aiApiKey = ""
                                            reloadAiConfig()
                                            snackbarHostState.showSnackbar("AI server settings saved.")
                                        }
                                        is ApiResult.Failure -> {
                                            snackbarHostState.showSnackbar(
                                                analysisErrorMessage(result.code)
                                            )
                                        }
                                    }
                                    aiBusy = false
                                }
                            },
                            onTestConnection = {
                                scope.launch {
                                    aiBusy = true
                                    aiTestStatus = null
                                    when (val result = dependencies.analysis.testAIConnection()) {
                                        is ApiResult.Success -> {
                                            aiTestStatus = if (result.data.connected) {
                                                true to "Connection succeeded"
                                            } else {
                                                false to (result.data.errorCode?.let(::analysisErrorMessage) ?: "Connection failed")
                                            }
                                            reloadAiConfig()
                                        }
                                        is ApiResult.Failure -> {
                                            aiTestStatus = false to analysisErrorMessage(result.code)
                                            reloadAiConfig()
                                        }
                                    }
                                    aiBusy = false
                                }
                            },
                            onToggleAutoAnalyze = { checked ->
                                updateApp(AppSettingsPatch(autoAnalyze = PatchField.Set(checked)))
                            },
                            onToggleAutoApply = { checked ->
                                updateApp(AppSettingsPatch(autoApplyAIResult = PatchField.Set(checked)))
                            },
                        )
                    }
                }

                item(key = "notifications-section") {
                    SettingsSection(title = "Notifications") {
                        NotificationPermissionRow(
                            granted = notificationPermissionGranted,
                            onAllowClick = {
                                if (shouldOpenNotificationSystemSettings(context)) {
                                    openAppNotificationSettings(context)
                                } else if (isNotificationPermissionRequired()) {
                                    markNotificationPermissionRequested(context)
                                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = "Due reminders",
                            subtitle = "Remind you before an assignment deadline",
                            checked = notificationSettings.dueReminderEnabled,
                            onCheckedChange = { checked ->
                                updateNotification(
                                    NotificationSettingsPatch(dueReminderEnabled = PatchField.Set(checked))
                                )
                            }
                        )
                        SettingsDivider()
                        SettingsDropdownRow(
                            title = "Reminder time",
                            subtitle = "How early to send due reminders",
                            selectedLabel = formatDueReminderOffset(notificationSettings.dueReminderMinutes),
                            options = DueReminderOptionsMinutes,
                            optionLabel = ::formatDueReminderOffset,
                            selectedOption = notificationSettings.dueReminderMinutes,
                            enabled = notificationSettings.dueReminderEnabled,
                            onSelect = { minutes ->
                                if (minutes != notificationSettings.dueReminderMinutes) {
                                    updateNotification(
                                        NotificationSettingsPatch(dueReminderMinutes = PatchField.Set(minutes))
                                    )
                                }
                            }
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = "New assignments",
                            subtitle = "Notify when a new school assignment is added",
                            checked = notificationSettings.newAssignmentEnabled,
                            onCheckedChange = { checked ->
                                updateNotification(
                                    NotificationSettingsPatch(newAssignmentEnabled = PatchField.Set(checked))
                                )
                            }
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = "Assignment opens",
                            subtitle = "Notify when a locked assignment becomes available",
                            checked = notificationSettings.assignmentAvailableEnabled,
                            onCheckedChange = { checked ->
                                updateNotification(
                                    NotificationSettingsPatch(assignmentAvailableEnabled = PatchField.Set(checked))
                                )
                            }
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = "Class changes",
                            subtitle = "Notify about cancellations or mode changes",
                            checked = notificationSettings.classChangeEnabled,
                            onCheckedChange = { checked ->
                                updateNotification(
                                    NotificationSettingsPatch(classChangeEnabled = PatchField.Set(checked))
                                )
                            }
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = "Date change approvals",
                            subtitle = "Notify when school updates a date for your review",
                            checked = notificationSettings.dateChangeApprovalNotificationEnabled,
                            onCheckedChange = { checked ->
                                updateNotification(
                                    NotificationSettingsPatch(
                                        dateChangeApprovalNotificationEnabled = PatchField.Set(checked)
                                    )
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AiAnalysisSectionContent(
    config: AIConfigPublic,
    baseUrl: String,
    onBaseUrlChange: (String) -> Unit,
    serverKeyInput: String,
    onServerKeyInputChange: (String) -> Unit,
    modelId: String,
    onModelIdChange: (String) -> Unit,
    busy: Boolean,
    testStatus: Pair<Boolean, String>?,
    autoAnalyze: Boolean,
    autoApplyAIResult: Boolean,
    onSelectMode: (AIMode) -> Unit,
    onSaveServer: () -> Unit,
    onTestConnection: () -> Unit,
    onToggleAutoAnalyze: (Boolean) -> Unit,
    onToggleAutoApply: (Boolean) -> Unit,
) {
    val readinessColors = when (config.readiness) {
        AIReadiness.CONNECTED -> SettingsSoftGreen to SettingsGreenInk
        AIReadiness.CONFIGURED -> SettingsSoftBlue to MoaBlue
        AIReadiness.NEEDS_SETUP -> SettingsSoftAmber to SettingsAmberInk
        AIReadiness.UNAVAILABLE, AIReadiness.DISABLED -> Color(0xFFF1F2F6) to SettingsSub
    }
    val switchesEnabled = config.mode != AIMode.DISABLED && !busy

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "Analysis mode",
                color = SettingsInk,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Extract dates and tasks from course materials",
                color = SettingsSub,
                fontSize = 12.sp,
            )
        }
        Text(
            text = aiReadinessLabel(config.readiness),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(readinessColors.first)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            color = readinessColors.second,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }

    val modes = listOf(
        AIMode.ON_DEVICE,
        AIMode.PERSONAL_SERVER,
        AIMode.CHATGPT_SUBSCRIPTION,
        AIMode.DISABLED,
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        modes.forEach { mode ->
            val unavailable = mode == AIMode.CHATGPT_SUBSCRIPTION
            val selected = config.mode == mode
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = !unavailable && !busy) { onSelectMode(mode) }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .alpha(if (unavailable) 0.5f else 1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RadioButton(
                    selected = selected,
                    onClick = if (unavailable || busy) null else ({ onSelectMode(mode) }),
                    enabled = !unavailable && !busy,
                    colors = RadioButtonDefaults.colors(selectedColor = MoaBlue),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = aiModeLabel(mode),
                        color = if (unavailable) SettingsSub else SettingsInk,
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    if (unavailable) {
                        Text(
                            text = "Not available yet",
                            color = SettingsSub,
                            fontSize = 11.sp,
                        )
                    }
                }
            }
        }
    }

    if (config.mode == AIMode.PERSONAL_SERVER) {
        SettingsDivider()
        val fieldColors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MoaBlue,
            unfocusedBorderColor = SettingsBorder,
            focusedLabelColor = MoaBlue,
            unfocusedLabelColor = SettingsSub,
            cursorColor = MoaBlue,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = baseUrl,
                onValueChange = onBaseUrlChange,
                label = { Text("Base URL") },
                placeholder = { Text("https://example.com/v1") },
                singleLine = true,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = fieldColors,
            )
            OutlinedTextField(
                value = serverKeyInput,
                onValueChange = onServerKeyInputChange,
                label = { Text("API key") },
                placeholder = {
                    Text(if (config.configured) "Saved (enter to replace)" else "Optional")
                },
                singleLine = true,
                enabled = !busy,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = fieldColors,
            )
            OutlinedTextField(
                value = modelId,
                onValueChange = onModelIdChange,
                label = { Text("Model ID (optional)") },
                singleLine = true,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = fieldColors,
            )

            if (testStatus != null) {
                Text(
                    text = testStatus.second,
                    color = if (testStatus.first) SettingsGreenInk else MoaRed,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MoaBlue)
                        .clickable(enabled = !busy, onClick = onSaveServer)
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (busy) "Saving…" else "Save",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(SettingsSoftBlue)
                        .clickable(enabled = !busy, onClick = onTestConnection)
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Test connection",
                        color = MoaBlue,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }

    SettingsDivider()
    SettingsSwitchRow(
        title = "Analyze new materials automatically",
        subtitle = "Run AI analysis when new school materials sync",
        checked = autoAnalyze,
        enabled = switchesEnabled,
        onCheckedChange = onToggleAutoAnalyze,
    )
    SettingsDivider()
    SettingsSwitchRow(
        title = "Apply results without review",
        subtitle = "Results still go to review when the AI is unsure.",
        checked = autoApplyAIResult,
        enabled = switchesEnabled,
        onCheckedChange = onToggleAutoApply,
    )
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            color = SettingsSub,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 6.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Color.White)
                .border(1.dp, SettingsBorder, RoundedCornerShape(18.dp))
        ) {
            content()
        }
    }
}

@Composable
internal fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 1.dp,
        color = Color(0xFFF0F1F5)
    )
}

@Composable
private fun NotificationPermissionRow(
    granted: Boolean,
    onAllowClick: () -> Unit
) {
    if (granted) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(SettingsSoftGreen),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.NotificationsActive,
                    contentDescription = null,
                    tint = SettingsGreenInk,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Notifications allowed",
                    color = SettingsInk,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "System notification permission is enabled",
                    color = SettingsSub,
                    fontSize = 12.sp
                )
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SettingsSoftAmber)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.NotificationsOff,
                    contentDescription = null,
                    tint = SettingsAmberInk,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Notifications are off",
                        color = SettingsAmberInk,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Allow notifications so reminders and updates can reach you.",
                        color = SettingsAmberInk,
                        fontSize = 12.sp
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White)
                    .border(1.dp, SettingsAmberBorder, RoundedCornerShape(10.dp))
                    .clickable(onClick = onAllowClick)
                    .padding(horizontal = 14.dp, vertical = 9.dp)
            ) {
                Text(
                    text = "Allow notifications",
                    color = SettingsAmberInk,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
internal fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = SettingsInk,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                color = SettingsSub,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = MoaBlue
            )
        )
    }
}

@Composable
private fun <T> SettingsDropdownRow(
    title: String,
    subtitle: String,
    selectedLabel: String,
    options: List<T>,
    optionLabel: (T) -> String,
    selectedOption: T,
    enabled: Boolean = true,
    onSelect: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (enabled) 1f else 0.45f)
                .clickable(enabled = enabled) { expanded = true }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    color = SettingsInk,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    color = SettingsSub,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }
            // 메뉴가 값 버튼 바로 아래에 뜨도록 버튼을 앵커로 감싼다
            Box {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(SettingsSoftBlue)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = selectedLabel,
                        color = MoaBlue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MoaBlue,
                        modifier = Modifier.size(16.dp)
                    )
                }

                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    offset = DpOffset(0.dp, 4.dp),
                    containerColor = Color.White
                ) {
                    options.forEach { option ->
                        val isSelected = option == selectedOption
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = optionLabel(option),
                                    color = if (isSelected) MoaBlue else SettingsInk,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = 14.sp
                                )
                            },
                            onClick = {
                                expanded = false
                                onSelect(option)
                            }
                        )
                    }
                }
            }
        }
    }
}
