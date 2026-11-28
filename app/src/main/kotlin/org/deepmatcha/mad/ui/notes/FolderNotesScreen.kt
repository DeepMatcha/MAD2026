package org.deepmatcha.mad.ui.notes
import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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

    val editableNoteIds = notes
        .filter { it.kind == NoteKind.LOCAL }
        .map { it.id }
        .toSet()

    // 삭제되거나 이동된 노트는 선택 상태에서 제외
    LaunchedEffect(editableNoteIds) {
        selectedNoteIds = selectedNoteIds.intersect(editableNoteIds)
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
                if (note.kind == NoteKind.LOCAL) {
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

    // 날짜별 노트 그룹
    val dates = mutableListOf<LocalDate?>()

    dates.addAll(
        notes.mapNotNull { it.dateAt?.date }
            .distinct()
            .sorted()
    )

    if (notes.any { it.dateAt == null }) {
        dates.add(null)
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

        // 폴더 이름 클릭 시 이름 변경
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

            Text(
                text = folderName,
                modifier = Modifier
                    .weight(1f)
                    .clickable {
                        newFolderName = folderName
                        dialogError = null
                        showRenameDialog = true
                    }
                    .padding(vertical = 8.dp),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF292929),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
                                editableNoteIds.size
                            ) {
                                emptySet()
                            } else {
                                editableNoteIds
                            }
                    },
                    enabled = editableNoteIds.isNotEmpty()
                ) {
                    Text(
                        text = if (
                            selectedNoteIds.size ==
                            editableNoteIds.size &&
                            editableNoteIds.isNotEmpty()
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
            if (notes.isEmpty()) {
                item {
                    Text(
                        text = "이 폴더에는 아직 노트가 없어요.",
                        color = NoteGray,
                        modifier = Modifier.padding(top = 26.dp)
                    )
                }
            }

            items(
                items = dates,
                key = { it?.toString() ?: "no-date" }
            ) { date ->
                val groupedNotes = notes.filter {
                    it.dateAt?.date == date
                }

                if (isDeleteMode) {
                    // 삭제 모드에서는 체크박스 표시
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(25.dp))
                            .background(Color(0xFFF9FAFD))
                            .padding(
                                horizontal = 16.dp,
                                vertical = 14.dp
                            ),
                        verticalArrangement =
                            Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = formatFolderNoteDate(date),
                            modifier = Modifier.padding(
                                start = 4.dp,
                                bottom = 6.dp
                            ),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = NoteText
                        )

                        groupedNotes.forEach { note ->
                            val canDelete =
                                note.kind == NoteKind.LOCAL

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable(
                                        enabled = canDelete
                                    ) {
                                        toggleSelection(note.id)
                                    }
                                    .padding(
                                        horizontal = 4.dp,
                                        vertical = 5.dp
                                    ),
                                verticalAlignment =
                                    Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked =
                                        note.id in selectedNoteIds,
                                    onCheckedChange = { checked ->
                                        if (canDelete) {
                                            selectedNoteIds =
                                                if (checked) {
                                                    selectedNoteIds +
                                                            note.id
                                                } else {
                                                    selectedNoteIds -
                                                            note.id
                                                }
                                        }
                                    },
                                    enabled = canDelete,
                                    colors =
                                        CheckboxDefaults.colors(
                                            checkedColor = MoaBlue,
                                            uncheckedColor =
                                                NoteGray
                                        )
                                )

                                Spacer(Modifier.width(6.dp))

                                Column(
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = note.title,
                                        fontSize = 14.sp,
                                        fontWeight =
                                            FontWeight.SemiBold,
                                        color = if (canDelete) {
                                            NoteText
                                        } else {
                                            NoteGray
                                        },
                                        maxLines = 2,
                                        overflow =
                                            TextOverflow.Ellipsis
                                    )

                                    Text(
                                        text = if (canDelete) {
                                            note.body
                                                ?.takeIf {
                                                    it.isNotBlank()
                                                }
                                                ?: "내용 없음"
                                        } else {
                                            "학교 연동 항목 · 삭제 불가"
                                        },
                                        fontSize = 11.sp,
                                        color = NoteGray,
                                        maxLines = 1,
                                        overflow =
                                            TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // 일반 모드는 기존 TaskCard 사용
                    TaskCard(
                        date = date,
                        tasks = groupedNotes.map {
                            it.toTaskUiModel()
                        },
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
        AlertDialog(
            onDismissRequest = {
                if (!isBusy) showRenameDialog = false
            },
            title = {
                Text("폴더 이름 변경")
            },
            text = {
                Column {
                    OutlinedTextField(
                        value = newFolderName,
                        onValueChange = {
                            newFolderName = it
                            dialogError = null
                        },
                        label = { Text("폴더 이름") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (dialogError != null) {
                        Text(
                            text = dialogError.orEmpty(),
                            color = MoaRed,
                            fontSize = 12.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isBusy,
                    onClick = {
                        val name = newFolderName.trim()

                        if (name.isBlank()) {
                            dialogError =
                                "폴더 이름을 입력해 주세요."
                        } else {
                            scope.launch {
                                isBusy = true

                                try {
                                    when (
                                        dependencies.notes
                                            .renameNoteFolder(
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
                ) {
                    Text("저장")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isBusy,
                    onClick = {
                        showRenameDialog = false
                    }
                ) {
                    Text("취소")
                }
            }
        )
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
                                    editDate ?: LocalDate.now()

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
                                    editableNoteIds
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
