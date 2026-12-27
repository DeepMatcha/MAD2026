package org.deepmatcha.mad.ui.notes

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.KstMoment
import org.deepmatcha.mad.contract.LocalNotePatch
import org.deepmatcha.mad.contract.NoteItem
import org.deepmatcha.mad.contract.NoteKind
import org.deepmatcha.mad.contract.PatchField
import org.deepmatcha.mad.ui.components.Button as MoaButton
import org.deepmatcha.mad.ui.components.MoaDeleteConfirmDialog
import org.deepmatcha.mad.ui.theme.MoaBlue
import org.deepmatcha.mad.ui.theme.MoaRed
import java.time.LocalDate
import java.time.ZoneId

/** Only local notes can be edited/deleted. School data is read-only. */
@Composable
fun LocalNoteActionsDialog(
    note: NoteItem,
    onDismiss: () -> Unit
) {
    if (note.kind != NoteKind.LOCAL) return

    val context = LocalContext.current
    val notesRepository = remember(context.applicationContext) {
        (context.applicationContext as MadApplication).dependencies.notes
    }
    val scope = rememberCoroutineScope()
    var title by remember(note.id) { mutableStateOf(note.title) }
    var body by remember(note.id) { mutableStateOf(note.body.orEmpty()) }
    var date by remember(note.id) { mutableStateOf(note.dateAt?.date) }
    var error by remember(note.id) { mutableStateOf<String?>(null) }
    var busy by remember(note.id) { mutableStateOf(false) }
    var askToDelete by remember(note.id) { mutableStateOf(false) }

    val dismiss = { if (!busy) onDismiss() }
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MoaBlue,
        unfocusedBorderColor = Color(0xFFD7DFEA),
        focusedLabelColor = MoaBlue,
        unfocusedLabelColor = Color(0xFF9297A2),
        cursorColor = MoaBlue,
        focusedContainerColor = Color.White,
        unfocusedContainerColor = Color.White
    )

    if (askToDelete) {
        MoaDeleteConfirmDialog(
            title = "Delete Note?",
            message = "Delete ‘${note.title}’?\nThis action cannot be undone.",
            busy = busy,
            error = error,
            onDismiss = { if (!busy) { askToDelete = false; error = null } },
            onConfirm = {
                scope.launch {
                    busy = true
                    error = null
                    try {
                        when (notesRepository.deleteLocalNote(note.id)) {
                            is ApiResult.Success -> onDismiss()
                            is ApiResult.Failure -> error = "Couldn't delete the note."
                        }
                    } catch (_: Exception) {
                        error = "Couldn't delete the note."
                    } finally { busy = false }
                }
            }
        )
    } else {
        Dialog(onDismissRequest = dismiss) {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(max = 640.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(Color(0xFFF9FAFD))
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    IconButton(
                        onClick = dismiss,
                        enabled = !busy,
                        modifier = Modifier.size(34.dp).clip(CircleShape)
                            .background(Color(0xFFEFF2F7))
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close",
                            modifier = Modifier.size(18.dp), tint = Color(0xFF9297A2))
                    }
                }
                Box(
                    modifier = Modifier.size(62.dp).clip(CircleShape)
                        .background(Color(0xFFE8EEFA)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = null,
                        tint = MoaBlue, modifier = Modifier.size(29.dp))
                }
                Spacer(Modifier.height(16.dp))
                Text("Edit Note", fontSize = 23.sp,
                    fontWeight = FontWeight.Bold, color = Color(0xFF171923))
                Spacer(Modifier.height(6.dp))
                Text("Update your note details.", fontSize = 12.sp,
                    color = Color(0xFF9297A2))
                Spacer(Modifier.height(22.dp))
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it; error = null },
                    label = { Text("Title") },
                    enabled = !busy,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Content") },
                    enabled = !busy,
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors
                )
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            val initial = date ?: LocalDate.now(ZoneId.of("Asia/Seoul"))
                            DatePickerDialog(
                                context,
                                { _, year, month, day -> date = LocalDate.of(year, month + 1, day) },
                                initial.year, initial.monthValue - 1, initial.dayOfMonth
                            ).show()
                        }
                    ) {
                        Icon(Icons.Default.DateRange, contentDescription = null,
                            modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(date?.toString() ?: "Add deadline", fontSize = 12.sp)
                    }
                    Spacer(Modifier.weight(1f))
                    if (date != null) {
                        TextButton(enabled = !busy, onClick = { date = null }) {
                            Text("Clear", fontSize = 12.sp, color = Color(0xFF9297A2))
                        }
                    }
                }
                if (error != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(error.orEmpty(), color = MoaRed, fontSize = 12.sp)
                }
                Spacer(Modifier.height(16.dp))
                MoaButton(
                    text = "Save Changes",
                    enabled = !busy && title.isNotBlank(),
                    isLoading = busy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        if (title.isBlank()) {
                            error = "Please enter a title."
                        } else {
                            scope.launch {
                                busy = true
                                error = null
                                try {
                                    val patch = LocalNotePatch(
                                        title = PatchField.Set(title.trim()),
                                        body = PatchField.Set(body.trim().takeIf { it.isNotEmpty() }),
                                        dateAt = PatchField.Set(
                                            date?.let { KstMoment(it, note.dateAt?.time) }
                                        )
                                    )
                                    when (notesRepository.updateLocalNote(note.id, patch)) {
                                        is ApiResult.Success -> onDismiss()
                                        is ApiResult.Failure -> error = "Couldn't save changes."
                                    }
                                } catch (_: Exception) {
                                    error = "Couldn't save changes."
                                } finally { busy = false }
                            }
                        }
                    }
                )
                Spacer(Modifier.height(3.dp))
                TextButton(enabled = !busy, onClick = { askToDelete = true; error = null }) {
                    Text("Delete Note", color = MoaRed, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
