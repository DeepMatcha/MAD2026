package org.deepmatcha.mad.ui.notes
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.window.Dialog
import org.deepmatcha.mad.ui.components.Button as MoaButton
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.NoteCourseSummary
import org.deepmatcha.mad.contract.NoteItem
import org.deepmatcha.mad.contract.NoteKind
import org.deepmatcha.mad.contract.NoteLinkedKind
import org.deepmatcha.mad.ui.components.TaskCard
import org.deepmatcha.mad.ui.components.TaskUiModel
import org.deepmatcha.mad.ui.theme.MoaBlue
import org.deepmatcha.mad.ui.theme.MoaRed
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.text.style.TextAlign
private val NotesText = Color(0xFF171923)
private val NotesGray = Color(0xFF9297A2)
private val FolderBlue = Color(0xFF26BED8)

enum class NotesTab {
    COURSES,
    ALL_NOTES
}

@Composable
fun NotesScreen(
    selectedTab: NotesTab,
    onTabChange: (NotesTab) -> Unit,
    onFolderClick: (String) -> Unit,
    onAssignmentClick: (String) -> Unit,
    onNoteClick: (NoteItem) -> Unit,
    onAddClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val dependencies = remember(context.applicationContext) {
        (context.applicationContext as MadApplication).dependencies
    }

    val folders by remember(dependencies) {
        dependencies.notes.observeNoteCourseSummaries()
    }.collectAsState(initial = emptyList())

    val notes by remember(dependencies) {
        dependencies.notes.observeNotes()
    }.collectAsState(initial = emptyList())

    // All Notes에서는 지난 기한을 기본적으로 숨깁니다.
    var showOverdue by rememberSaveable {
        mutableStateOf(false)
    }

    // 한국 시간 계산은 공통 함수에서 담당합니다.
    val nowKst = rememberNoteNowKst()

    val visibleNotes = remember(notes, showOverdue, nowKst) {
        sortedNotesForDisplay(notes, showOverdue, nowKst)
    }

    val visibleDeletableNoteIds = visibleNotes
        .filter { it.kind == NoteKind.LOCAL }
        .map { it.id }
        .toSet()

    val scope = rememberCoroutineScope()

    var errorMessage by remember {
        mutableStateOf<String?>(null)
    }

    // ----------------------------------
    // 삭제 모드
    // ----------------------------------
    var isDeleteMode by rememberSaveable {
        mutableStateOf(false)
    }

    var selectedNoteIds by remember {
        mutableStateOf<Set<String>>(emptySet())
    }

    var selectedFolderIds by remember {
        mutableStateOf<Set<String>>(emptySet())
    }

    var showDeleteDialog by remember {
        mutableStateOf(false)
    }

    var isDeleting by remember {
        mutableStateOf(false)
    }

    // ----------------------------------
    // 새 폴더 생성 상태
    // ----------------------------------
    var showCreateFolderDialog by remember {
        mutableStateOf(false)
    }

    var newFolderName by remember {
        mutableStateOf("")
    }

    var folderError by remember {
        mutableStateOf<String?>(null)
    }

    var isCreatingFolder by remember {
        mutableStateOf(false)
    }

    // ----------------------------------
    // 삭제 가능한 항목
    // ----------------------------------

    // 직접 작성한 노트만 삭제 가능
    val deletableNoteIds = notes
        .filter { it.kind == NoteKind.LOCAL }
        .map { it.id }
        .toSet()

    // 현재 데이터 구조에서 로컬 폴더의
    // courseId는 null
    // 실제 삭제 시 Repository에서
    // FolderKind.LOCAL을 다시 확인
    val deletableFolderIds = folders
        .filter { it.courseId == null }
        .map { it.folderId }
        .toSet()

    // 필터로 숨겨진 노트는 삭제 대상으로 남겨두지 않습니다.
    LaunchedEffect(visibleDeletableNoteIds) {
        selectedNoteIds =
            selectedNoteIds.intersect(visibleDeletableNoteIds)
    }

    LaunchedEffect(deletableFolderIds) {
        selectedFolderIds =
            selectedFolderIds.intersect(deletableFolderIds)
    }

    // 삭제 모드에서 뒤로 가기를 누르면
    // 화면을 나가지 않고 선택 모드만 종료
    BackHandler(
        enabled = isDeleteMode &&
                !showDeleteDialog &&
                !isDeleting
    ) {
        isDeleteMode = false
        selectedNoteIds = emptySet()
        selectedFolderIds = emptySet()
    }

    // ----------------------------------
    // 선택 토글
    // ----------------------------------
    val toggleNoteSelection: (String) -> Unit = { id ->
        if (id in visibleDeletableNoteIds) {
            selectedNoteIds =
                if (id in selectedNoteIds) {
                    selectedNoteIds - id
                } else {
                    selectedNoteIds + id
                }
        }
    }

    val toggleFolderSelection: (String) -> Unit = { id ->
        if (id in deletableFolderIds) {
            selectedFolderIds =
                if (id in selectedFolderIds) {
                    selectedFolderIds - id
                } else {
                    selectedFolderIds + id
                }
        }
    }

    // ----------------------------------
    // 노트 열기
    // ----------------------------------
    var editingNote by remember { mutableStateOf<NoteItem?>(null) }

    val openNote: (String) -> Unit = { noteId ->
        val note = notes.firstOrNull { it.id == noteId }

        if (note != null) {
            val assignmentId = note.link
                ?.takeIf {
                    it.entityKind == NoteLinkedKind.ASSIGNMENT
                }
                ?.entityId

            if (assignmentId != null) {
                onAssignmentClick(assignmentId)
            } else if (note.kind == NoteKind.LOCAL && note.folderId == null && note.courseId == null) {
                editingNote = note
            } else {
                onNoteClick(note)
            }
        }
    }

    // ----------------------------------
    // 완료 상태 변경
    // ----------------------------------
    val toggleCompleted: (String, Boolean) -> Unit =
        { noteId, checked ->

            if (!isDeleteMode) {
                scope.launch {
                    try {
                        when (
                            dependencies.notes.setNoteCompleted(
                                noteId,
                                checked
                            )
                        ) {
                            is ApiResult.Success -> {
                                errorMessage = null
                            }

                            is ApiResult.Failure -> {
                                errorMessage =
                                    "완료 상태를 변경하지 못했어요."
                            }
                        }
                    } catch (e: Exception) {
                        errorMessage =
                            "완료 상태를 변경하지 못했어요."
                    }
                }
            }
        }

    // ----------------------------------
    // 새 폴더 생성 함수
    // ----------------------------------
    val createFolder: () -> Unit = {
        val name = newFolderName.trim()

        when {
            name.isBlank() -> {
                folderError = "폴더 이름을 입력해 주세요."
            }

            !isCreatingFolder -> {
                scope.launch {
                    isCreatingFolder = true
                    folderError = null

                    try {
                        when (
                            dependencies.notes.createNoteFolder(name)
                        ) {
                            is ApiResult.Success -> {
                                showCreateFolderDialog = false
                                newFolderName = ""
                                folderError = null
                                errorMessage = null
                            }

                            is ApiResult.Failure -> {
                                folderError =
                                    "폴더를 생성하지 못했어요."
                            }
                        }
                    } catch (e: Exception) {
                        folderError =
                            "폴더를 생성하지 못했어요."
                    } finally {
                        isCreatingFolder = false
                    }
                }
            }
        }
    }

    // ----------------------------------
    // 현재 탭에서 선택 가능한 항목
    // ----------------------------------
    val availableIds =
        if (selectedTab == NotesTab.COURSES) {
            deletableFolderIds
        } else {
            visibleDeletableNoteIds
        }

    val selectedIds =
        if (selectedTab == NotesTab.COURSES) {
            selectedFolderIds
        } else {
            selectedNoteIds
        }

    // ==================================
    // 화면 시작
    // ==================================
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.White)
    ) {

        Text(
            text = "Notes",
            modifier = Modifier.padding(
                start = 28.dp,
                top = 30.dp,
                bottom = 12.dp
            ),
            color = NotesText,
            fontSize = 27.sp,
            fontWeight = FontWeight.Bold
        )

        // ----------------------------------
        // Courses / All Notes / Delete / Add
        // ----------------------------------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 28.dp,
                    end = 20.dp,
                    bottom = 18.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NotesTabSelector(
                selectedTab = selectedTab,
                onTabChange = { tab ->
                    isDeleteMode = false
                    selectedNoteIds = emptySet()
                    selectedFolderIds = emptySet()
                    errorMessage = null

                    onTabChange(tab)
                }
            )

            Spacer(Modifier.weight(1f))

            // 삭제 모드 버튼
            IconButton(
                enabled = !isDeleting,
                onClick = {
                    isDeleteMode = !isDeleteMode
                    selectedNoteIds = emptySet()
                    selectedFolderIds = emptySet()
                    errorMessage = null
                }
            ) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription =
                        if (isDeleteMode) {
                            "삭제 모드 종료"
                        } else if (
                            selectedTab == NotesTab.COURSES
                        ) {
                            "폴더 삭제"
                        } else {
                            "노트 삭제"
                        },
                    tint = if (isDeleteMode) {
                        MoaRed
                    } else {
                        NotesText
                    },
                    modifier = Modifier.size(24.dp)
                )
            }

            // ----------------------------------
            // + 버튼
            // Courses -> 폴더 생성
            // All Notes -> 노트 작성
            // ----------------------------------
            IconButton(
                enabled = !isDeleting,
                onClick = {
                    isDeleteMode = false
                    selectedNoteIds = emptySet()
                    selectedFolderIds = emptySet()

                    if (selectedTab == NotesTab.COURSES) {
                        newFolderName = ""
                        folderError = null
                        showCreateFolderDialog = true
                    } else {
                        onAddClick()
                    }
                }
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription =
                        if (selectedTab == NotesTab.COURSES) {
                            "새 폴더 만들기"
                        } else {
                            "노트 추가"
                        },
                    modifier = Modifier.size(27.dp),
                    tint = NotesText
                )
            }
        }

        // ----------------------------------
        // 삭제 모드 툴바
        // ----------------------------------
        if (isDeleteMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 24.dp,
                        end = 24.dp,
                        bottom = 12.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${selectedIds.size}개 선택",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MoaBlue
                )

                Spacer(Modifier.weight(1f))

                TextButton(
                    enabled = !isDeleting &&
                            availableIds.isNotEmpty(),
                    onClick = {
                        if (selectedTab == NotesTab.COURSES) {
                            selectedFolderIds =
                                if (
                                    selectedFolderIds.size ==
                                    deletableFolderIds.size
                                ) {
                                    emptySet()
                                } else {
                                    deletableFolderIds
                                }
                        } else {
                            selectedNoteIds =
                                if (
                                    selectedNoteIds.size ==
                                    visibleDeletableNoteIds.size
                                ) {
                                    emptySet()
                                } else {
                                    visibleDeletableNoteIds
                                }
                        }
                    }
                ) {
                    Text(
                        text =
                            if (
                                availableIds.isNotEmpty() &&
                                selectedIds.size == availableIds.size
                            ) {
                                "선택 해제"
                            } else {
                                "전체 선택"
                            },
                        fontSize = 12.sp,
                        color = MoaBlue
                    )
                }

                Spacer(Modifier.width(6.dp))

                Button(
                    enabled = !isDeleting &&
                            selectedIds.isNotEmpty(),
                    onClick = {
                        showDeleteDialog = true
                    },
                    modifier = Modifier.height(40.dp),
                    shape = RoundedCornerShape(100.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MoaRed,
                        disabledContainerColor = Color(0xFFE5E7EB)
                    ),
                    contentPadding = PaddingValues(
                        horizontal = 14.dp
                    )
                ) {
                    Text(
                        text = "선택 삭제",
                        fontSize = 12.sp
                    )
                }
            }
        }

        errorMessage?.let { message ->
            Text(
                text = message,
                color = MoaRed,
                fontSize = 13.sp,
                modifier = Modifier.padding(
                    horizontal = 28.dp,
                    vertical = 8.dp
                )
            )
        }

        // ==================================
        // Courses / All Notes 화면
        // ==================================
        when (selectedTab) {

            NotesTab.COURSES -> {

                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 22.dp,
                        end = 22.dp,
                        top = 10.dp,
                        bottom = 140.dp
                    ),
                    horizontalArrangement =
                        Arrangement.spacedBy(10.dp),
                    verticalArrangement =
                        Arrangement.spacedBy(13.dp)
                ) {
                    gridItems(
                        items = folders,
                        key = { it.folderId }
                    ) { folder ->

                        val canDelete =
                            folder.folderId in deletableFolderIds

                        NotesFolderCard(
                            folder = folder,
                            selectMode = isDeleteMode,
                            canSelect = canDelete,
                            selected =
                                folder.folderId in selectedFolderIds,
                            onClick = {
                                if (isDeleteMode) {
                                    if (!isDeleting && canDelete) {
                                        toggleFolderSelection(
                                            folder.folderId
                                        )
                                    }
                                } else {
                                    onFolderClick(folder.folderId)
                                }
                            }
                        )
                    }
                }
            }

            NotesTab.ALL_NOTES -> {
                // Show passed tasks 체크박스 (정렬은 공통 함수에서 자동 적용)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 7.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .toggleable(
                            value = showOverdue,
                            role = Role.Checkbox,
                            onValueChange = { checked ->
                                showOverdue = checked
                                selectedNoteIds = emptySet()
                            }
                        )
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "Show past-due tasks",
                        fontSize = 12.sp,
                        color = NotesGray
                    )
                    Spacer(Modifier.width(6.dp))
                    Checkbox(
                        checked = showOverdue,
                        onCheckedChange = null, // Row 전체가 클릭을 처리
                        colors = CheckboxDefaults.colors(
                            checkedColor = MoaBlue
                        )
                    )
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 24.dp,
                        end = 24.dp,
                        top = 8.dp,
                        bottom = 140.dp
                    ),
                    verticalArrangement =
                        Arrangement.spacedBy(16.dp)
                ) {

                    if (visibleNotes.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier.fillParentMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (notes.isEmpty()) {
                                        "No notes yet"
                                    } else {
                                        "No notes to display.\nTurn on 'Show past-due task' to view past-due notes."
                                    },
                                    color = NotesGray,
                                    fontSize = 14.sp,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 21.sp,
                                    modifier = Modifier.padding(horizontal = 24.dp)
                                )
                            }
                        }
                    }

                    listItems(
                        items = visibleNotes,
                        key = { it.id }
                    ) { note ->

                        val folderName = folders
                            .firstOrNull {
                                it.folderId == note.folderId
                            }
                            ?.displayName
                            ?: "User Notes"

                        val canDelete =
                            note.id in deletableNoteIds

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isDeleteMode) {
                                Checkbox(
                                    modifier = Modifier.alpha(
                                        if (note.isNoteOverdue(nowKst)) 0.52f else 1f
                                    ),
                                    checked =
                                        note.id in selectedNoteIds,
                                    enabled =
                                        canDelete && !isDeleting,
                                    onCheckedChange = { checked ->
                                        if (canDelete) {
                                            selectedNoteIds =
                                                if (checked) {
                                                    selectedNoteIds + note.id
                                                } else {
                                                    selectedNoteIds - note.id
                                                }
                                        }
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = MoaBlue
                                    )
                                )
                            }

                            TaskCard(
                                date = note.dateAt?.date,
                                headerTitle = folderName,
                                showCount = false,
                                modifier = Modifier.weight(1f),
                                faded = note.isNoteOverdue(nowKst),
                                tasks = listOf(
                                    note.toTaskUiModel().copy(
                                        canComplete = !isDeleteMode,
                                        canOpen = !isDeleteMode ||
                                                canDelete
                                    )
                                ),
                                onTaskClick = { id ->
                                    if (isDeleteMode) {
                                        if (!isDeleting) {
                                            toggleNoteSelection(id)
                                        }
                                    } else {
                                        openNote(id)
                                    }
                                },
                                onToggleCompleted = { id, checked ->
                                    toggleCompleted(id, checked)
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    editingNote?.let { note ->
        LocalNoteActionsDialog(note = note, onDismiss = { editingNote = null })
    }

    // ==================================
    // 새 폴더 생성 팝업
    // ==================================

    if (showCreateFolderDialog) {

        var isFieldFocused by remember {
            mutableStateOf(false)
        }

        val dialogShape = RoundedCornerShape(28.dp)

        val closeDialog = {
            if (!isCreatingFolder) {
                showCreateFolderDialog = false
                newFolderName = ""
                folderError = null
            }
        }

        Dialog(
            onDismissRequest = closeDialog
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = 18.dp,
                        shape = dialogShape
                    )
                    .clip(dialogShape)
                    .background(Color(0xFFF9FAFD))
                    .padding(
                        horizontal = 24.dp,
                        vertical = 24.dp
                    ),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {

                // 상단 X 버튼
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    IconButton(
                        onClick = closeDialog,
                        enabled = !isCreatingFolder,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFEFF2F7))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "닫기",
                            tint = NotesGray,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                // 폴더 아이콘
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFE5F7FB)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = null,
                        tint = FolderBlue,
                        modifier = Modifier.size(32.dp)
                    )
                }

                Spacer(Modifier.height(16.dp))

                Text(
                    text = "New Folder",
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    color = NotesText
                )

                Spacer(Modifier.height(7.dp))

                Text(
                    text = "Keep your notes organized in one place.",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = NotesGray
                )

                Spacer(Modifier.height(29.dp))

                Text(
                    text = "Folder name",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 3.dp),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = NotesText
                )

                Spacer(Modifier.height(9.dp))

                // 이름 입력창
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White)
                        .border(
                            width = 1.dp,
                            color = when {
                                folderError != null -> MoaRed

                                isFieldFocused ->
                                    MoaBlue.copy(alpha = 0.75f)

                                else -> Color(0xFFD7DFEA)
                            },
                            shape = RoundedCornerShape(14.dp)
                        )
                        .padding(
                            horizontal = 16.dp,
                            vertical = 15.dp
                        ),
                    contentAlignment = Alignment.CenterStart
                ) {
                    BasicTextField(
                        value = newFolderName,
                        onValueChange = {
                            newFolderName = it
                            folderError = null
                        },
                        enabled = !isCreatingFolder,
                        singleLine = true,
                        textStyle = TextStyle(
                            fontSize = 15.sp,
                            color = NotesText
                        ),
                        keyboardOptions = KeyboardOptions(
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (
                                    newFolderName.isNotBlank() &&
                                    !isCreatingFolder
                                ) {
                                    createFolder()
                                }
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged {
                                isFieldFocused = it.isFocused
                            },
                        decorationBox = { innerTextField ->
                            Box(
                                contentAlignment =
                                    Alignment.CenterStart
                            ) {
                                if (newFolderName.isEmpty()) {
                                    Text(
                                        text = "e.g. My study notes",
                                        fontSize = 14.sp,
                                        color = Color(0xFFA7ACB6)
                                    )
                                }

                                innerTextField()
                            }
                        }
                    )
                }

                if (folderError != null) {
                    Spacer(Modifier.height(9.dp))

                    Text(
                        text = folderError.orEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                        fontSize = 12.sp,
                        color = MoaRed
                    )
                }

                Spacer(Modifier.height(28.dp))

                // 폴더 생성 버튼
                MoaButton(
                    text = "Create Folder",
                    onClick = createFolder,
                    enabled = newFolderName.isNotBlank(),
                    isLoading = isCreatingFolder,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }



    // ==================================
    // 삭제 확인 팝업
    // ==================================
    if (showDeleteDialog) {

        val deletingFolders =
            selectedTab == NotesTab.COURSES

        val selectionCount =
            if (deletingFolders) {
                selectedFolderIds.size
            } else {
                selectedNoteIds.size
            }

        AlertDialog(
            onDismissRequest = {
                if (!isDeleting) {
                    showDeleteDialog = false
                }
            },
            title = {
                Text(
                    if (deletingFolders) {
                        "선택한 폴더 삭제"
                    } else {
                        "선택한 노트 삭제"
                    }
                )
            },
            text = {
                Text(
                    if (deletingFolders) {
                        "${selectionCount}개의 폴더를 삭제할까요?\n" +
                                "폴더 안의 노트는 삭제되지 않고 " +
                                "All Notes에 남습니다."
                    } else {
                        "${selectionCount}개의 노트를 삭제할까요?\n" +
                                "삭제한 노트는 복구할 수 없어요."
                    }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !isDeleting &&
                            selectionCount > 0,
                    onClick = {
                        scope.launch {
                            isDeleting = true

                            val failedIds =
                                mutableSetOf<String>()

                            try {

                                if (deletingFolders) {

                                    val targets =
                                        selectedFolderIds.intersect(
                                            deletableFolderIds
                                        )

                                    for (id in targets) {
                                        try {
                                            when (
                                                dependencies.notes
                                                    .deleteNoteFolder(id)
                                            ) {
                                                is ApiResult.Success -> Unit

                                                is ApiResult.Failure -> {
                                                    failedIds.add(id)
                                                }
                                            }
                                        } catch (e: Exception) {
                                            failedIds.add(id)
                                        }
                                    }

                                    selectedFolderIds = failedIds

                                } else {

                                    val targets =
                                        selectedNoteIds.intersect(
                                            visibleDeletableNoteIds
                                        )

                                    for (id in targets) {
                                        try {
                                            when (
                                                dependencies.notes
                                                    .deleteLocalNote(id)
                                            ) {
                                                is ApiResult.Success -> Unit

                                                is ApiResult.Failure -> {
                                                    failedIds.add(id)
                                                }
                                            }
                                        } catch (e: Exception) {
                                            failedIds.add(id)
                                        }
                                    }

                                    selectedNoteIds = failedIds
                                }

                                showDeleteDialog = false

                                if (failedIds.isEmpty()) {
                                    isDeleteMode = false
                                    errorMessage = null
                                } else {
                                    errorMessage =
                                        "${failedIds.size}개 항목을 " +
                                                "삭제하지 못했어요."
                                }

                            } finally {
                                isDeleting = false
                            }
                        }
                    }
                ) {
                    Text(
                        text = "삭제",
                        color = MoaRed
                    )
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isDeleting,
                    onClick = {
                        showDeleteDialog = false
                    }
                ) {
                    Text("취소")
                }
            }
        )
    }
}

// ======================================
// 탭 전환 UI
// ======================================
@Composable
private fun NotesTabSelector(
    selectedTab: NotesTab,
    onTabChange: (NotesTab) -> Unit
) {
    val shape = RoundedCornerShape(100.dp)

    BoxWithConstraints(
        modifier = Modifier
            .width(212.dp)
            .height(38.dp)
            .clip(shape)
            .background(Color(0xFFD9D9D9))
    ) {
        val innerPadding = 3.dp
        val tabWidth = (maxWidth - innerPadding * 2) / 2

        val targetX = when (selectedTab) {
            NotesTab.COURSES -> innerPadding
            NotesTab.ALL_NOTES -> innerPadding + tabWidth
        }

        val indicatorX by animateDpAsState(
            targetValue = targetX,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "NotesTabSlide"
        )

        Box(
            modifier = Modifier
                .offset(
                    x = indicatorX,
                    y = innerPadding
                )
                .width(tabWidth)
                .height(maxHeight - innerPadding * 2)
                .shadow(
                    elevation = 5.dp,
                    shape = shape
                )
                .clip(shape)
                .background(
                    Color.White.copy(alpha = 0.92f)
                )
                .border(
                    width = 0.8.dp,
                    color = Color.White.copy(alpha = 0.95f),
                    shape = shape
                )
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                NotesTab.COURSES to "Courses",
                NotesTab.ALL_NOTES to "All Notes"
            ).forEach { (tab, label) ->

                val isSelected = selectedTab == tab

                val textColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        NotesText
                    } else {
                        NotesGray
                    },
                    label = "NotesTabTextColor"
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable {
                            onTabChange(tab)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = textColor,
                        fontSize = 12.sp,
                        fontWeight =
                            if (isSelected) {
                                FontWeight.Bold
                            } else {
                                FontWeight.Medium
                            }
                    )
                }
            }
        }
    }
}

// ======================================
// Courses 폴더 카드
// ======================================
@Composable
private fun NotesFolderCard(
    folder: NoteCourseSummary,
    selectMode: Boolean = false,
    canSelect: Boolean = false,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(17.dp)
    val unavailable = selectMode && !canSelect

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(94.dp)
            .shadow(4.dp, shape)
            .clip(shape)
            .background(Color(0xFFF9FAFB))
            .alpha(if (unavailable) 0.5f else 1f)
            .clickable(
                enabled = !unavailable,
                onClick = onClick
            )
            .padding(9.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement =
                Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Folder,
                contentDescription = null,
                tint = FolderBlue,
                modifier = Modifier.size(29.dp)
            )

            Text(
                text = folder.displayName,
                color = Color(0xFF868686),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${folder.noteCount} notes",
                modifier = Modifier.weight(1f),
                color = NotesText,
                fontSize = 10.sp,
                maxLines = 1
            )

            if (selectMode && canSelect) {
                Icon(
                    imageVector =
                        if (selected) {
                            Icons.Default.CheckCircle
                        } else {
                            Icons.Default.RadioButtonUnchecked
                        },
                    contentDescription =
                        if (selected) {
                            "선택됨"
                        } else {
                            "선택 안 됨"
                        },
                    tint = if (selected) {
                        MoaBlue
                    } else {
                        NotesGray
                    },
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

// ======================================
// NoteItem -> TaskUiModel
// ======================================
internal fun NoteItem.toTaskUiModel(): TaskUiModel {
    return TaskUiModel(
        id = id,
        title = title,
        subtitle = body
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "내용 없음",
        completed = completed,
        dueDate = dateAt?.date,
        dueTime = dateAt?.time,
        showDeadline = dateAt != null,
        canComplete = true,
        canOpen = true
    )
}
