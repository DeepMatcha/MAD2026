package org.deepmatcha.mad.ui
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import org.deepmatcha.mad.ui.analysis.AiReviewScreen
import org.deepmatcha.mad.ui.calendar.CalendarEventDetailDialog
import org.deepmatcha.mad.ui.calendar.LocalEventEditorDialog
import org.deepmatcha.mad.ui.calendar.PendingChangesScreen
import org.deepmatcha.mad.ui.notes.LocalNoteActionsDialog
import org.deepmatcha.mad.ui.notes.formatNoteDateTime
import org.deepmatcha.mad.ui.settings.HiddenItemsScreen
import org.deepmatcha.mad.ui.settings.SettingsScreen
import org.deepmatcha.mad.ui.settings.hasNotificationPermission
import org.deepmatcha.mad.ui.settings.hasRequestedNotificationPermission
import org.deepmatcha.mad.ui.settings.isNotificationPermissionRequired
import org.deepmatcha.mad.ui.settings.markNotificationPermissionRequested
import org.deepmatcha.mad.ui.settings.refreshBackendNotificationDelivery
import org.deepmatcha.mad.ui.sync.InitialCourseSelectionScreen
import org.deepmatcha.mad.ui.sync.SyncStatusScreen
import org.deepmatcha.mad.ui.sync.hasCompletedInitialCourseSelection
import org.deepmatcha.mad.contract.CalendarItem
import org.deepmatcha.mad.contract.NoteKind
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.MadApplication
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.deepmatcha.mad.contract.NoteItem
import org.deepmatcha.mad.ui.components.BottomBar
import org.deepmatcha.mad.ui.components.MoaTab
import org.deepmatcha.mad.ui.home.HomeScreen
import org.deepmatcha.mad.ui.summary.SummaryScreen
import org.deepmatcha.mad.ui.materials.ResourceDetailScreen
import org.deepmatcha.mad.ui.notes.FolderNotesScreen
import org.deepmatcha.mad.ui.notes.NoteEditorScreen
import org.deepmatcha.mad.ui.notes.NotesScreen
import org.deepmatcha.mad.ui.notes.NotesTab
import org.deepmatcha.mad.ui.tasks.TaskDetailScreen
import org.deepmatcha.mad.ui.weekly.TimetableRegisterScreen
import org.deepmatcha.mad.ui.weekly.WeeklyScreen
import androidx.compose.ui.unit.dp

@Composable
fun MoaMainScreen() {
    val context = LocalContext.current
    val dependencies = remember(context.applicationContext) {
        (context.applicationContext as MadApplication).dependencies
    }
    val scope = rememberCoroutineScope()
    var selectedTab by rememberSaveable {
        mutableStateOf(MoaTab.HOME)
    }

    var selectedNotesTab by rememberSaveable {
        mutableStateOf(NotesTab.COURSES)
    }

    var selectedFolderId by rememberSaveable {
        mutableStateOf<String?>(null)
    }

    var selectedAssignmentId by rememberSaveable {
        mutableStateOf<String?>(null)
    }

    var selectedResourceId by rememberSaveable {
        mutableStateOf<String?>(null)
    }
    // Home entry into the shared on-device summary screen.
    var isShowingSummary by rememberSaveable { mutableStateOf(false) }

    // 노트 추가 화면 상태
    var isAddingNote by rememberSaveable {
        mutableStateOf(false)
    }
    // 노트를 추가하기 시작한 폴더
    var editorStartFolderId by rememberSaveable {
        mutableStateOf<String?>(null)
    }

    var previewNote by remember {
        mutableStateOf<NoteItem?>(null)
    }
    var editingPreviewNote by remember { mutableStateOf<NoteItem?>(null) }
    val openLocalNote: (String) -> Unit = { id ->
        scope.launch {
            when (val result = dependencies.notes.getNote(id)) {
                is ApiResult.Success -> previewNote = result.data
                is ApiResult.Failure -> Unit
            }
        }
    }

    // 시간표 등록 화면 상태
    var isRegisteringTimetable by rememberSaveable {
        mutableStateOf(false)
    }
    // 시간표에서 수업을 눌러 들어온 경우, 고칠 수업
    var editingTimetableEntryId by rememberSaveable {
        mutableStateOf<String?>(null)
    }
    // 학교 일정 날짜 변경 검토 화면 상태
    var isReviewingPendingChanges by rememberSaveable {
        mutableStateOf(false)
    }
    // AI 자료 분석 수동 검토 화면 상태
    var isReviewingAiResults by rememberSaveable {
        mutableStateOf(false)
    }
    // 설정 화면 상태
    var isShowingSettings by rememberSaveable {
        mutableStateOf(false)
    }
    // 학교 동기화 상태 화면 (Settings 위에 쌓임)
    var isShowingSyncStatus by rememberSaveable {
        mutableStateOf(false)
    }
    // 숨긴 항목 관리 화면 (Settings 위에 쌓임)
    var isShowingHiddenItems by rememberSaveable {
        mutableStateOf(false)
    }
    // 일회성 개인 일정 상세 / 추가 / 수정 다이얼로그 상태
    var selectedCalendarEvent by remember { mutableStateOf<CalendarItem?>(null) }
    var editingCalendarEvent by remember { mutableStateOf<CalendarItem?>(null) }
    var creatingEventDate by remember { mutableStateOf<LocalDate?>(null) }

    // 최초 진입 시 과목 선택 온보딩 (닫힌 뒤 알림 권한 요청)
    val coursesOrNull by remember(dependencies) {
        dependencies.school.observeCourses()
    }.collectAsState(initial = null)
    var courseSelectionDone by remember {
        mutableStateOf(hasCompletedInitialCourseSelection(context))
    }
    val initialCourses = coursesOrNull.orEmpty()
    val showCourseSelection = !courseSelectionDone && initialCourses.isNotEmpty()

    // Android 13+ 알림 권한 최초 1회 요청 (과목 선택과 겹치지 않게 닫힌 뒤에 요청)
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        scope.launch {
            refreshBackendNotificationDelivery(dependencies)
        }
    }

    LaunchedEffect(coursesOrNull, courseSelectionDone) {
        val loadedCourses = coursesOrNull ?: return@LaunchedEffect
        if (!courseSelectionDone && loadedCourses.isNotEmpty()) return@LaunchedEffect
        if (
            isNotificationPermissionRequired() &&
            !hasNotificationPermission(context) &&
            !hasRequestedNotificationPermission(context)
        ) {
            markNotificationPermissionRequested(context)
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // 시스템 뒤로 가기
    BackHandler(
        enabled = !showCourseSelection && (
            isShowingSummary ||
                isShowingSyncStatus ||
                isShowingHiddenItems ||
                isShowingSettings ||
                isReviewingAiResults ||
                selectedResourceId != null ||
                selectedAssignmentId != null ||
                isReviewingPendingChanges ||
                isRegisteringTimetable ||
                isAddingNote ||
                selectedFolderId != null
        )
    ) {
        when {
            isShowingSummary -> {
                isShowingSummary = false
            }
            isShowingSyncStatus -> {
                isShowingSyncStatus = false
            }
            isShowingHiddenItems -> {
                isShowingHiddenItems = false
            }
            isShowingSettings -> {
                isShowingSettings = false
            }
            isReviewingAiResults -> {
                isReviewingAiResults = false
            }
            selectedResourceId != null -> {
                selectedResourceId = null
            }
            selectedAssignmentId != null -> {
                selectedAssignmentId = null
            }
            isReviewingPendingChanges -> {
                isReviewingPendingChanges = false
            }
            isRegisteringTimetable -> {
                isRegisteringTimetable = false
                editingTimetableEntryId = null
            }
            isAddingNote -> {
                isAddingNote = false
            }
            selectedFolderId != null -> {
                selectedFolderId = null
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            if (showCourseSelection) {
                InitialCourseSelectionScreen(
                    courses = initialCourses,
                    dependencies = dependencies,
                    onDone = { courseSelectionDone = true }
                )
            } else if (isShowingSummary) {
                SummaryScreen(onBack = { isShowingSummary = false })
            } else if (isShowingSyncStatus) {
                SyncStatusScreen(onBack = { isShowingSyncStatus = false })
            } else if (isShowingHiddenItems) {
                HiddenItemsScreen(onBack = { isShowingHiddenItems = false })
            } else if (isShowingSettings) {
                SettingsScreen(
                    onBack = { isShowingSettings = false },
                    onOpenSyncStatus = { isShowingSyncStatus = true },
                    onOpenHiddenItems = { isShowingHiddenItems = true }
                )
            } else {
                when (selectedTab) {
                MoaTab.HOME -> {
                    HomeScreen(
                        onSettingsClick = { isShowingSettings = true },
                        onTaskClick = { assignmentId ->
                            selectedAssignmentId = assignmentId
                        },
                        onLocalNoteClick = openLocalNote,
                        onEventClick = { event ->
                            selectedCalendarEvent = event
                        },
                        onAddEventClick = { date ->
                            creatingEventDate = date
                        },
                        onPendingChangesClick = {
                            isReviewingPendingChanges = true
                        },
                        onAiReviewClick = {
                            isReviewingAiResults = true
                        },
                        onSummaryClick = { isShowingSummary = true }
                    )
                }

                MoaTab.WEEKLY -> {
                    if (isRegisteringTimetable) {
                        TimetableRegisterScreen(
                            initialEntryId = editingTimetableEntryId,
                            onDone = {
                                isRegisteringTimetable = false
                                editingTimetableEntryId = null
                            }
                        )
                    } else {
                        WeeklyScreen(
                            onAssignmentClick = { assignmentId ->
                                selectedAssignmentId = assignmentId
                            },
                            onLocalNoteClick = openLocalNote,
                            onEventClick = { event ->
                                selectedCalendarEvent = event
                            },
                            onAddEventClick = { date ->
                                creatingEventDate = date
                            },
                            onPendingChangesClick = {
                                isReviewingPendingChanges = true
                            },
                            onRegisterClick = {
                                editingTimetableEntryId = null
                                isRegisteringTimetable = true
                            },
                            onClassClick = { entryId ->
                                editingTimetableEntryId = entryId
                                isRegisteringTimetable = true
                            }
                        )
                    }
                }

                MoaTab.NOTES -> {

                    when {
                        // 노트 추가 화면
                        isAddingNote -> {
                            NoteEditorScreen(
                                initialFolderId = editorStartFolderId,
                                onBackClick = {
                                    isAddingNote = false
                                },
                                onSaved = { savedNote ->
                                    isAddingNote = false

                                    // 저장된 노트가 있는 화면으로 이동
                                    if (savedNote.folderId != null) {
                                        selectedFolderId =
                                            savedNote.folderId
                                        selectedNotesTab =
                                            NotesTab.COURSES
                                    } else {
                                        selectedFolderId = null
                                        selectedNotesTab =
                                            NotesTab.ALL_NOTES
                                    }
                                }
                            )
                        }

                        // Notes 전체 / Courses
                        selectedFolderId == null -> {
                            NotesScreen(
                                selectedTab = selectedNotesTab,
                                onTabChange = {
                                    selectedNotesTab = it
                                },
                                onFolderClick = {
                                    selectedNotesTab = NotesTab.COURSES
                                    selectedFolderId = it
                                },
                                onAssignmentClick = {
                                    selectedAssignmentId = it
                                },
                                onNoteClick = {
                                    previewNote = it
                                },
                                onAddClick = {
                                    editorStartFolderId = null
                                    isAddingNote = true
                                }
                            )
                        }

                        // 선택한 과목의 노트
                        else -> {
                            val folderId = selectedFolderId!!

                            FolderNotesScreen(
                                folderId = folderId,
                                onBackClick = {
                                    selectedFolderId = null
                                },
                                onAddClick = {
                                    editorStartFolderId = folderId
                                    isAddingNote = true
                                },
                                onAssignmentClick = {
                                    selectedAssignmentId = it
                                },
                                onNoteClick = {
                                    previewNote = it
                                },
                                onResourceClick = {
                                    selectedResourceId = it
                                }
                            )
                        }
                    }
                }
            }
            }

            // 학교 일정 날짜 변경 승인·거절 화면
            if (isReviewingPendingChanges) {
                PendingChangesScreen(
                    onBack = { isReviewingPendingChanges = false },
                    onOpenAssignment = { assignmentId ->
                        selectedAssignmentId = assignmentId
                    }
                )
            }

            // 기존 과제 상세 화면
            selectedAssignmentId?.let { assignmentId ->
                TaskDetailScreen(
                    assignmentId = assignmentId,
                    onBackClick = {
                        selectedAssignmentId = null
                    },
                    onOpenAiReview = {
                        isReviewingAiResults = true
                    }
                )
            }

            // 과목 자료(공지·파일·강의) 상세 화면
            selectedResourceId?.let { resourceId ->
                ResourceDetailScreen(
                    resourceId = resourceId,
                    onBackClick = {
                        selectedResourceId = null
                    },
                    onOpenAiReview = {
                        isReviewingAiResults = true
                    }
                )
            }

            // AI 자료 분석 수동 검토 화면
            if (isReviewingAiResults) {
                AiReviewScreen(
                    onBack = { isReviewingAiResults = false }
                )
            }
        }

        // 노트 추가 화면에서는 BottomBar 유지
        // 과제 상세, 자료 상세, AI 검토, 날짜 변경 검토, 시간표 등록, 설정, 동기화 상태, 온보딩, AI 요약 화면에서는 숨김
        if (
            !showCourseSelection &&
            !isShowingSummary &&
            !isShowingSyncStatus &&
            !isShowingHiddenItems &&
            !isShowingSettings &&
            !isReviewingAiResults &&
            selectedResourceId == null &&
            selectedAssignmentId == null &&
            !isRegisteringTimetable &&
            !isReviewingPendingChanges
        ) {
            BottomBar(
                selectedTab = selectedTab,
                onTabSelected = { tab ->
                    selectedTab = tab
                    if (tab != MoaTab.NOTES) {
                        isAddingNote = false
                        selectedFolderId = null
                    }
                },
                modifier = Modifier.align(
                    Alignment.BottomCenter
                )
            )
        }
    }

    selectedCalendarEvent?.let { event ->
        CalendarEventDetailDialog(
            item = event,
            dependencies = dependencies,
            onDismiss = { selectedCalendarEvent = null },
            onEdit = {
                editingCalendarEvent = event
                selectedCalendarEvent = null
            },
            onDeleted = { selectedCalendarEvent = null }
        )
    }

    if (creatingEventDate != null || editingCalendarEvent != null) {
        LocalEventEditorDialog(
            initialDate = creatingEventDate
                ?: editingCalendarEvent?.startAt?.date
                ?: LocalDate.now(ZoneId.of("Asia/Seoul")),
            existingItem = editingCalendarEvent,
            dependencies = dependencies,
            onDismiss = {
                creatingEventDate = null
                editingCalendarEvent = null
            },
            onSaved = {
                creatingEventDate = null
                editingCalendarEvent = null
            }
        )
    }

    editingPreviewNote?.let { editing ->
        LocalNoteActionsDialog(note = editing, onDismiss = { editingPreviewNote = null })
    }

    // 일반 메모 내용 보기
    val note = previewNote

    if (note != null) {
        AlertDialog(
            onDismissRequest = {
                previewNote = null
            },
            title = {
                Text(note.title)
            },
            text = {
                val dateLabel = formatNoteDateTime(note.dateAt)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (dateLabel != null) {
                        Text(
                            text = dateLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        note.body
                            ?.takeIf { it.isNotBlank() }
                            ?: "No content yet."
                    )
                }
            },
            confirmButton = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (note.kind == NoteKind.LOCAL) {
                        TextButton(onClick = {
                            editingPreviewNote = note
                            previewNote = null
                        }) {
                            Icon(Icons.Outlined.Edit, contentDescription = null)
                            Spacer(Modifier.width(5.dp))
                            Text("Edit")
                        }
                    }
                    TextButton(onClick = { previewNote = null }) {
                        Text("Close")
                    }
                }
            }
        )
    }
}
