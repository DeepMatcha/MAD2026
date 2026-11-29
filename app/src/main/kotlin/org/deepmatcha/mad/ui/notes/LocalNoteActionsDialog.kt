package org.deepmatcha.mad.ui.notes

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.KstMoment
import org.deepmatcha.mad.contract.LocalNotePatch
import org.deepmatcha.mad.contract.NoteItem
import org.deepmatcha.mad.contract.PatchField
import org.deepmatcha.mad.ui.theme.MoaBlue
import org.deepmatcha.mad.ui.theme.MoaRed
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun LocalNoteActionsDialog(
    note: NoteItem,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val notesRepository = remember(context.applicationContext) {
        (context.applicationContext as MadApplication).dependencies.notes
    }
    val scope = rememberCoroutineScope()

    var title by remember(note.id) { mutableStateOf(note.title) }
    var body by remember(note.id) { mutableStateOf(note.body.orEmpty()) }
    var date by remember(note.id) { mutableStateOf(note.dateAt?.date) }
    var error by remember(note.id) { mutableStateOf<String?>(null) }
    var isBusy by remember(note.id) { mutableStateOf(false) }
    var askToDelete by remember(note.id) { mutableStateOf(false) }

    if (askToDelete) {
        AlertDialog(
            onDismissRequest = { if (!isBusy) askToDelete = false },
            title = { Text("노트 삭제") },
            text = { Text("‘${note.title}’ 노트를 삭제할까요?\n삭제 후에는 복구할 수 없어요.") },
            confirmButton = {
                TextButton(
                    enabled = !isBusy,
                    onClick = {
                        scope.launch {
                            isBusy = true
                            try {
                                when (notesRepository.deleteLocalNote(note.id)) {
                                    is ApiResult.Success -> onDismiss()
                                    is ApiResult.Failure -> {
                                        error = "노트를 삭제하지 못했어요."
                                        askToDelete = false
                                    }
                                }
                            } catch (e: Exception) {
                                error = "노트를 삭제하지 못했어요."
                                askToDelete = false
                            } finally {
                                isBusy = false
                            }
                        }
                    }
                ) { Text("삭제", color = MoaRed) }
            },
            dismissButton = {
                TextButton(enabled = !isBusy, onClick = { askToDelete = false }) {
                    Text("취소")
                }
            }
        )
    } else {
        AlertDialog(
            onDismissRequest = { if (!isBusy) onDismiss() },
            title = { Text("노트 수정", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it; error = null },
                        label = { Text("제목 *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(12.dp))

                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it },
                        label = { Text("내용") },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row {
                        TextButton(onClick = {
                            val initial = date ?: LocalDate.now(ZoneId.of("Asia/Seoul"))
                            DatePickerDialog(
                                context,
                                { _, year, month, day ->
                                    date = LocalDate.of(year, month + 1, day)
                                },
                                initial.year,
                                initial.monthValue - 1,
                                initial.dayOfMonth
                            ).show()
                        }) {
                            Icon(
                                imageVector = Icons.Default.DateRange,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(date?.toString() ?: "날짜 선택", fontSize = 12.sp)
                        }

                        if (date != null) {
                            TextButton(onClick = { date = null }) {
                                Text("해제", fontSize = 12.sp)
                            }
                        }
                    }

                    if (error != null) {
                        Text(error.orEmpty(), color = MoaRed, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isBusy,
                    onClick = {
                        if (title.isBlank()) {
                            error = "제목을 입력해 주세요."
                        } else {
                            scope.launch {
                                isBusy = true
                                error = null
                                try {
                                    val patch = LocalNotePatch(
                                        title = PatchField.Set(title.trim()),
                                        body = PatchField.Set(
                                            body.trim().takeIf { it.isNotEmpty() }
                                        ),
                                        dateAt = PatchField.Set(
                                            date?.let { KstMoment(it, note.dateAt?.time) }
                                        )
                                    )
                                    when (notesRepository.updateLocalNote(note.id, patch)) {
                                        is ApiResult.Success -> onDismiss()
                                        is ApiResult.Failure -> error = "노트를 수정하지 못했어요."
                                    }
                                } catch (e: Exception) {
                                    error = "노트를 수정하지 못했어요."
                                } finally {
                                    isBusy = false
                                }
                            }
                        }
                    }
                ) { Text("저장", color = MoaBlue) }
            },
            dismissButton = {
                Row {
                    TextButton(enabled = !isBusy, onClick = { askToDelete = true }) {
                        Text("삭제", color = MoaRed)
                    }
                    TextButton(enabled = !isBusy, onClick = onDismiss) {
                        Text("취소")
                    }
                }
            }
        )
    }
}
