
package org.deepmatcha.mad.ui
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
import org.deepmatcha.mad.ui.notes.FolderNotesScreen
import org.deepmatcha.mad.ui.notes.NoteEditorScreen
import org.deepmatcha.mad.ui.notes.NotesScreen
import org.deepmatcha.mad.ui.notes.NotesTab
import org.deepmatcha.mad.ui.tasks.TaskDetailScreen
import org.deepmatcha.mad.ui.weekly.TimetableRegisterScreen
import org.deepmatcha.mad.ui.weekly.WeeklyScreen

@Composable
fun MoaMainScreen() {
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

    // 시간표 등록 화면 상태
    var isRegisteringTimetable by rememberSaveable {
        mutableStateOf(false)
    }
    // 시간표에서 수업을 눌러 들어온 경우, 고칠 수업
    var editingTimetableEntryId by rememberSaveable {
        mutableStateOf<String?>(null)
    }

    // 시스템 뒤로 가기
    BackHandler(
        enabled = selectedAssignmentId != null ||
                isRegisteringTimetable ||
                isAddingNote ||
                selectedFolderId != null
    ) {
        when {
            selectedAssignmentId != null -> {
                selectedAssignmentId = null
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
            when (selectedTab) {
                MoaTab.HOME -> {
                    HomeScreen(
                        onTaskClick = { assignmentId ->
                            selectedAssignmentId = assignmentId
                        }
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
                                }
                            )
                        }
                    }
                }
            }

            // 기존 과제 상세 화면
            selectedAssignmentId?.let { assignmentId ->
                TaskDetailScreen(
                    assignmentId = assignmentId,
                    onBackClick = {
                        selectedAssignmentId = null
                    }
                )
            }
        }

        // 노트 추가 화면에서는 BottomBar 유지
        // 과제 상세와 시간표 등록 화면에서는 숨김
        if (selectedAssignmentId == null && !isRegisteringTimetable) {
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
                Text(
                    note.body
                        ?.takeIf { it.isNotBlank() }
                        ?: "작성된 내용이 없어요."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        previewNote = null
                    }
                ) {
                    Text("닫기")
                }
            }
        )
    }
}
