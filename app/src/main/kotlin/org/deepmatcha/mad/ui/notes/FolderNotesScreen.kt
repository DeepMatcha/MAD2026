package org.deepmatcha.mad.ui.notes
import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Folder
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.KstMoment
import org.deepmatcha.mad.contract.LocalNotePatch
import org.deepmatcha.mad.contract.NoteItem
import org.deepmatcha.mad.contract.NoteKind
import org.deepmatcha.mad.contract.NoteLinkedKind
import org.deepmatcha.mad.contract.PatchField
import org.deepmatcha.mad.ui.components.TaskCard
import org.deepmatcha.mad.ui.theme.MoaBlue
import org.deepmatcha.mad.ui.theme.MoaRed
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.window.Dialog
import org.deepmatcha.mad.ui.components.Button as MoaButton
import androidx.compose.ui.text.style.TextAlign
private val NoteText = Color(0xFF171923)
private val NoteGray = Color(0xFF9297A2)
private val NoteFolderBlue = Color(0xFF26BED8)

@Composable
fun FolderNotesScreen(
    folderId: String,
    onBackClick: () -> Unit,
    onAddClick: () -> Unit,
    onAssignmentClick: (String) -> Unit,
    onNoteClick: (NoteItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val dependencies = remember(context.applicationContext) {
        (context.applicationContext as MadApplication).dependencies
    }
    val scope = rememberCoroutineScope()

    val folders by remember(dependencies) {
        dependencies.notes.observeNoteCourseSummaries()
    }.collectAsState(initial = emptyList())

    val notes by remember(dependencies, folderId) {
        dependencies.notes.observeNotes(folderId = folderId)
    }.collectAsState(initial = emptyList())

    var showOverdue by rememberSaveable(folderId) {
        mutableStateOf(false)
    }

    // 한국 시간 계산은 공통 함수에서 담당합니다.
    val nowKst = rememberNoteNowKst()

    val visibleNotes = remember(notes, showOverdue, nowKst) {
        sortedNotesForDisplay(notes, showOverdue, nowKst)
    }

    // 노트마다 하나의 카드를 보여주며, 정렬된 visibleNotes 순서를 유지합니다.

    val visibleEditableNoteIds = visibleNotes
        .filter { it.kind == NoteKind.LOCAL }
        .map { it.id }
        .toSet()

    val folderName = folders.firstOrNull {
        it.folderId == folderId
    }?.displayName ?: "폴더"

    // 삭제 선택 모드
    var isDeleteMode by rememberSaveable(folderId) {
        mutableStateOf(false)
    }

    var selectedNoteIds by remember(folderId) {
        mutableStateOf<Set<String>>(emptySet())
    }

    var showDeleteDialog by remember {
        mutableStateOf(false)
    }

    // 폴더 이름 변경
    var showRenameDialog by remember {
        mutableStateOf(false)
    }

    var newFolderName by remember {
        mutableStateOf("")
    }

    // 노트 수정
    var editingNote by remember {
        mutableStateOf<NoteItem?>(null)
    }

    var editTitle by remember {
        mutableStateOf("")
    }

    var editBody by remember {
        mutableStateOf("")
    }

    var editDate by remember {
        mutableStateOf<LocalDate?>(null)
    }

    var errorMessage by remember {
        mutableStateOf<String?>(null)
    }

    var dialogError by remember {
        mutableStateOf<String?>(null)
    }

    var isBusy by remember {
        mutableStateOf(false)
    }

    // 삭제되거나 이동된 노트는 선택 상태에서 제외
    LaunchedEffect(visibleEditableNoteIds) {
        selectedNoteIds =
            selectedNoteIds.intersect(visibleEditableNoteIds)
    }

    fun toggleSelection(noteId: String) {
        selectedNoteIds = if (noteId in selectedNoteIds) {
            selectedNoteIds - noteId
        } else {
            selectedNoteIds + noteId
        }
    }

    // 일반 모드: 노트 열기 / 수정
    // 삭제 모드: 삭제 대상 선택
    val openNote: (String) -> Unit = { noteId ->
        val note = notes.firstOrNull { it.id == noteId }

        if (note != null) {
            if (isDeleteMode) {
                if (note.id in visibleEditableNoteIds) {
                    toggleSelection(note.id)
                }
            } else if (note.kind == NoteKind.LOCAL) {
                // 직접 작성한 노트는 수정 가능
                editingNote = note
                editTitle = note.title
                editBody = note.body.orEmpty()
                editDate = note.dateAt?.date
                dialogError = null
            } else {
                // 학교 연동 과제는 기존 상세 화면
                val assignmentId = note.link
                    ?.takeIf {
                        it.entityKind == NoteLinkedKind.ASSIGNMENT
                    }
                    ?.entityId

                if (assignmentId != null) {
                    onAssignmentClick(assignmentId)
                } else {
                    onNoteClick(note)
                }
            }
        }
    }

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

    

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.White)
    ) {
        // 상단 Notes / 쓰레기통 / 추가
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 28.dp,
                    end = 20.dp,
                    top = 30.dp,
                    bottom = 12.dp
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Notes",
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold,
                color = NoteText
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        isDeleteMode = !isDeleteMode
                        selectedNoteIds = emptySet()
                        errorMessage = null
                    }
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = if (isDeleteMode) {
                            "삭제 선택 모드 종료"
                        } else {
                            "삭제할 노트 선택"
                        },
                        modifier = Modifier.size(24.dp),
                        tint = if (isDeleteMode) {
                            MoaRed
                        } else {
                            NoteText
                        }
                    )
                }

                IconButton(
                    onClick = {
                        isDeleteMode = false
                        selectedNoteIds = emptySet()
                        onAddClick()
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "노트 추가",
                        modifier = Modifier.size(27.dp),
                        tint = NoteText
                    )
                }
            }
        }

        // 폴더 이름 옆 연필 아이콘으로 이름 변경
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 19.dp,
                    end = 22.dp,
                    top = 4.dp,
                    bottom = 20.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    if (isDeleteMode) {
                        isDeleteMode = false
                        selectedNoteIds = emptySet()
                    } else {
                        onBackClick()
                    }
                }
            ) {
                Icon(
                    imageVector = Icons.Default.ArrowBack,
                    contentDescription = "뒤로 가기",
                    tint = NoteText
                )
            }

            Icon(
                imageVector = Icons.Default.Folder,
                contentDescription = null,
                tint = NoteFolderBlue,
                modifier = Modifier.size(30.dp)
            )

            Spacer(Modifier.width(10.dp))


            // 폴더 이름
            Text(
                text = folderName,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(vertical = 8.dp),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF292929),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.width(4.dp))

            // 폴더 이름 변경 아이콘
            IconButton(
                onClick = {
                    newFolderName = folderName
                    dialogError = null
                    showRenameDialog = true
                },
                enabled = !isBusy && !isDeleteMode,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = "폴더 이름 변경",
                    modifier = Modifier.size(19.dp),
                    tint = NoteGray
                )
            }

        }

        // 삭제 선택 툴바
        if (isDeleteMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 24.dp,
                        end = 24.dp,
                        bottom = 14.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${selectedNoteIds.size}개 선택",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MoaBlue
                )

                Spacer(Modifier.weight(1f))

                TextButton(
                    onClick = {
                        selectedNoteIds =
                            if (
                                selectedNoteIds.size ==
                                visibleEditableNoteIds.size
                            ) {
                                emptySet()
                            } else {
                                visibleEditableNoteIds
                            }
                    },
                    enabled = visibleEditableNoteIds.isNotEmpty()
                ) {
                    Text(
                        text = if (
                            selectedNoteIds.size ==
                            visibleEditableNoteIds.size &&
                            visibleEditableNoteIds.isNotEmpty()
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
                    onClick = {
                        showDeleteDialog = true
                    },
                    enabled = selectedNoteIds.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MoaRed,
                        disabledContainerColor =
                            Color(0xFFE5E7EB)
                    ),
                    contentPadding = PaddingValues(
                        horizontal = 14.dp
                    ),
                    modifier = Modifier.height(40.dp)
                ) {
                    Text(
                        text = "선택 삭제",
                        fontSize = 12.sp,
                        color = if (selectedNoteIds.isNotEmpty()) {
                            Color.White
                        } else {
                            NoteGray
                        }
                    )
                }
            }
        }

        if (errorMessage != null) {
            Text(
                text = errorMessage.orEmpty(),
                color = MoaRed,
                fontSize = 13.sp,
                modifier = Modifier.padding(
                    horizontal = 25.dp,
                    vertical = 8.dp
                )
            )
        }

        // Show passed tasks 체크박스 (정렬은 공통 함수에서 자동 적용)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(16.dp))
                .toggleable(
                    value = showOverdue,
                    onValueChange = { checked ->
                        showOverdue = checked
                        selectedNoteIds = emptySet()
                    }
                )
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(Modifier.weight(1f))
            Text(
                text = "Show past-due tasks",
                fontSize = 12.sp,
                color = NoteGray
            )
            Spacer(Modifier.width(6.dp))
            Checkbox(
                checked = showOverdue,
                onCheckedChange = null,
                colors = CheckboxDefaults.colors(checkedColor = MoaBlue)
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(
                start = 24.dp,
                end = 24.dp,
                top = 4.dp,
                bottom = 140.dp
            ),
            verticalArrangement = Arrangement.spacedBy(15.dp)
        ) {
            if (visibleNotes.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier.fillParentMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (notes.isEmpty()) {
                                "This folder is empty"
                            } else {
                                "No notes to display.\nTurn on 'Show past-due tasks' to view past-due notes"
                            },
                            color = NoteGray,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            lineHeight = 21.sp,
                            modifier = Modifier.padding(horizontal = 24.dp)
                        )
                    }
                }
            }

            // 날짜가 같아도 노트 하나당 카드 하나를 표시합니다.
            items(
                items = visibleNotes,
                key = { note -> note.id }
            ) { note ->
                val isOverdueNote = note.isNoteOverdue(nowKst)
                val date = note.dateAt?.date

                if (isDeleteMode) {
                    // 삭제 모드에서도 노트마다 별도 카드 및 체크박스를 제공합니다.
                    val canDelete = note.kind == NoteKind.LOCAL

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(25.dp))
                            .background(
                                if (isOverdueNote) Color(0xFFFCFCFD)
                                else Color(0xFFF9FAFD)
                            )
                            .padding(
                                horizontal = 16.dp,
                                vertical = 14.dp
                            ),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = formatFolderNoteDate(date) +
                                (if (isOverdueNote) " · 지난 기한" else ""),
                            modifier = Modifier.padding(
                                start = 4.dp,
                                bottom = 6.dp
                            ),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isOverdueNote) Color(0xFFADB3BE) else NoteText
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = canDelete) {
                                    toggleSelection(note.id)
                                }
                                .padding(
                                    horizontal = 4.dp,
                                    vertical = 5.dp
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                modifier = Modifier.alpha(if (isOverdueNote) 0.52f else 1f),
                                checked = note.id in selectedNoteIds,
                                onCheckedChange = { checked ->
                                    if (canDelete) {
                                        selectedNoteIds = if (checked) {
                                            selectedNoteIds + note.id
                                        } else {
                                            selectedNoteIds - note.id
                                        }
                                    }
                                },
                                enabled = canDelete,
                                colors = CheckboxDefaults.colors(
                                    checkedColor = MoaBlue,
                                    uncheckedColor = NoteGray
                                )
                            )

                            Spacer(Modifier.width(6.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = note.title,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isOverdueNote) Color(0xFFADB3BE)
                                        else if (canDelete) NoteText else NoteGray,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )

                                Text(
                                    text = if (canDelete) {
                                        note.body?.takeIf { it.isNotBlank() }
                                            ?: "내용 없음"
                                    } else {
                                        "학교 연동 항목 · 삭제 불가"
                                    },
                                    fontSize = 11.sp,
                                    color = if (isOverdueNote) Color(0xFFBBC0C8) else NoteGray,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                } else {
                    // 일반 화면: 날짜가 같아도 TaskCard를 개별 생성합니다.
                    TaskCard(
                        date = date,
                        faded = isOverdueNote,
                        headerTitle = if (isOverdueNote) "지난 기한" else null,
                        tasks = listOf(note.toTaskUiModel()),
                        showCount = false,
                        onTaskClick = openNote,
                        onToggleCompleted = toggleCompleted
                    )
                }
            }
        }
    }

    // -----------------------------
    // 폴더 이름 변경
    // -----------------------------
    if (showRenameDialog) {

        var isFieldFocused by remember {
            mutableStateOf(false)
        }

        val dialogShape = RoundedCornerShape(28.dp)

        val closeDialog = {
            if (!isBusy) {
                showRenameDialog = false
                dialogError = null
            }
        }

        // 기존 폴더 이름 변경 기능 유지
        val saveRename: () -> Unit = {
            val name = newFolderName.trim()

            if (name.isBlank()) {
                dialogError = "폴더 이름을 입력해 주세요."
            } else if (!isBusy) {
                scope.launch {
                    isBusy = true
                    dialogError = null

                    try {
                        when (
                            dependencies.notes.renameNoteFolder(
                                folderId,
                                name
                            )
                        ) {
                            is ApiResult.Success -> {
                                showRenameDialog = false
                                dialogError = null
                            }

                            is ApiResult.Failure -> {
                                dialogError =
                                    "이름을 변경하지 못했어요."
                            }
                        }
                    } catch (e: Exception) {
                        dialogError =
                            "이름을 변경하지 못했어요."
                    } finally {
                        isBusy = false
                    }
                }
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
                horizontalAlignment =
                    Alignment.CenterHorizontally
            ) {

                // --------------------------
                // 오른쪽 상단 닫기 버튼
                // --------------------------
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    IconButton(
                        onClick = closeDialog,
                        enabled = !isBusy,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFEFF2F7))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "닫기",
                            tint = NoteGray,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                // --------------------------
                // 폴더 아이콘
                // --------------------------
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
                        tint = NoteFolderBlue,
                        modifier = Modifier.size(32.dp)
                    )
                }

                Spacer(Modifier.height(16.dp))

                // --------------------------
                // 제목
                // --------------------------
                Text(
                    text = "Rename Folder",
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    color = NoteText
                )

                Spacer(Modifier.height(7.dp))

                Text(
                    text = "Give your folder a new name.",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = NoteGray
                )

                Spacer(Modifier.height(29.dp))

                // --------------------------
                // Folder name 라벨
                // --------------------------
                Text(
                    text = "Folder name",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 3.dp),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = NoteText
                )

                Spacer(Modifier.height(9.dp))

                // --------------------------
                // 이름 입력창
                // --------------------------
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White)
                        .border(
                            width = 1.dp,
                            color = when {
                                dialogError != null -> MoaRed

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
                            dialogError = null
                        },
                        enabled = !isBusy,
                        singleLine = true,
                        textStyle = TextStyle(
                            fontSize = 15.sp,
                            color = NoteText
                        ),
                        keyboardOptions = KeyboardOptions(
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                saveRename()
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
                                        text = "Enter folder name",
                                        fontSize = 14.sp,
                                        color = Color(0xFFA7ACB6)
                                    )
                                }

                                innerTextField()
                            }
                        }
                    )
                }

                // --------------------------
                // 오류 메시지
                // --------------------------
                if (dialogError != null) {
                    Spacer(Modifier.height(9.dp))

                    Text(
                        text = dialogError.orEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                        fontSize = 12.sp,
                        color = MoaRed
                    )
                }

                Spacer(Modifier.height(28.dp))
                MoaButton(
                    text = "Save Changes",
                    onClick = saveRename,
                    enabled = newFolderName.isNotBlank(),
                    isLoading = isBusy,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }


    // -----------------------------
    // 개별 노트 수정
    // 일반 모드에서 노트를 누르면 열림
    // -----------------------------
    val noteToEdit = editingNote

    if (noteToEdit != null) {
        AlertDialog(
            onDismissRequest = {
                if (!isBusy) editingNote = null
            },
            title = {
                Text("노트 수정")
            },
            text = {
                Column {
                    OutlinedTextField(
                        value = editTitle,
                        onValueChange = {
                            editTitle = it
                            dialogError = null
                        },
                        label = { Text("제목") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(12.dp))

                    OutlinedTextField(
                        value = editBody,
                        onValueChange = {
                            editBody = it
                        },
                        label = { Text("내용") },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(8.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                val initial =
                                    editDate ?: LocalDate.now(java.time.ZoneId.of("Asia/Seoul"))

                                DatePickerDialog(
                                    context,
                                    { _, year, month, day ->
                                        editDate = LocalDate.of(
                                            year,
                                            month + 1,
                                            day
                                        )
                                    },
                                    initial.year,
                                    initial.monthValue - 1,
                                    initial.dayOfMonth
                                ).show()
                            }
                        ) {
                            Icon(
                                imageVector =
                                    Icons.Default.DateRange,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )

                            Spacer(Modifier.width(5.dp))

                            Text(
                                text = editDate?.toString()
                                    ?: "날짜 선택",
                                fontSize = 12.sp
                            )
                        }

                        if (editDate != null) {
                            TextButton(
                                onClick = { editDate = null }
                            ) {
                                Text(
                                    text = "해제",
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }

                    if (dialogError != null) {
                        Text(
                            text = dialogError.orEmpty(),
                            fontSize = 12.sp,
                            color = MoaRed
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isBusy,
                    onClick = {
                        if (editTitle.isBlank()) {
                            dialogError =
                                "제목을 입력해 주세요."
                        } else {
                            scope.launch {
                                isBusy = true
                                dialogError = null

                                try {
                                    val patch = LocalNotePatch(
                                        title = PatchField.Set(
                                            editTitle.trim()
                                        ),
                                        body = PatchField.Set(
                                            editBody.trim()
                                                .takeIf {
                                                    it.isNotEmpty()
                                                }
                                        ),
                                        dateAt = PatchField.Set(
                                            editDate?.let {
                                                KstMoment(
                                                    date = it,
                                                    time =
                                                        noteToEdit
                                                            .dateAt?.time
                                                )
                                            }
                                        )
                                    )

                                    when (
                                        dependencies.notes
                                            .updateLocalNote(
                                                noteToEdit.id,
                                                patch
                                            )
                                    ) {
                                        is ApiResult.Success -> {
                                            editingNote = null
                                            dialogError = null
                                        }

                                        is ApiResult.Failure -> {
                                            dialogError =
                                                "수정하지 못했어요."
                                        }
                                    }
                                } catch (e: Exception) {
                                    dialogError =
                                        "수정하지 못했어요."
                                } finally {
                                    isBusy = false
                                }
                            }
                        }
                    }
                ) {
                    Text("저장", color = MoaBlue)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isBusy,
                    onClick = { editingNote = null }
                ) {
                    Text("취소")
                }
            }
        )
    }

    // -----------------------------
    // 선택한 노트 일괄 삭제 확인
    // -----------------------------
    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = {
                if (!isBusy) showDeleteDialog = false
            },
            title = {
                Text("선택한 노트 삭제")
            },
            text = {
                Text(
                    "${selectedNoteIds.size}개의 노트를 삭제할까요?\n" +
                            "삭제한 노트는 복구할 수 없어요."
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !isBusy,
                    onClick = {
                        scope.launch {
                            isBusy = true

                            // 각 노트의 삭제 결과를 확인
                            val targets =
                                selectedNoteIds.intersect(
                                    visibleEditableNoteIds
                                )

                            val failedIds =
                                mutableSetOf<String>()

                            try {
                                for (noteId in targets) {
                                    try {
                                        when (
                                            dependencies.notes
                                                .deleteLocalNote(
                                                    noteId
                                                )
                                        ) {
                                            is ApiResult.Success -> Unit

                                            is ApiResult.Failure -> {
                                                failedIds.add(noteId)
                                            }
                                        }
                                    } catch (e: Exception) {
                                        failedIds.add(noteId)
                                    }
                                }

                                selectedNoteIds = failedIds
                                showDeleteDialog = false

                                if (failedIds.isEmpty()) {
                                    isDeleteMode = false
                                    errorMessage = null
                                } else {
                                    errorMessage =
                                        "${failedIds.size}개 노트를 " +
                                                "삭제하지 못했어요."
                                }
                            } finally {
                                isBusy = false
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
                    enabled = !isBusy,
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

private fun formatFolderNoteDate(
    date: LocalDate?
): String {
    return date?.format(
        DateTimeFormatter.ofPattern(
            "EEE, MMM d",
            java.util.Locale.ENGLISH
        )
    ) ?: "No Dates"
}


