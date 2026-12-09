package org.deepmatcha.mad.ui.weekly

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.deepmatcha.mad.backend.school.CauCampus
import org.deepmatcha.mad.backend.school.CauCourseName
import org.deepmatcha.mad.backend.school.CauLecture
import org.deepmatcha.mad.backend.school.CauTimetable
import org.deepmatcha.mad.backend.school.CauTimetableMatches
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.TimetableRepository

@Composable
internal fun CauTimetableDialog(
    timetable: TimetableRepository,
    courseId: String?,
    courseName: String,
    onClose: () -> Unit,
    onImported: (Int) -> Unit,
) {
    val client = remember { CauTimetable() }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val linkedCourse = remember(courseName) { CauCourseName(courseName) }
    var name by rememberSaveable { mutableStateOf(linkedCourse.title.take(80)) }
    var campus by rememberSaveable { mutableStateOf(CauCampus.SEOUL) }
    var matches by remember { mutableStateOf<CauTimetableMatches?>(null) }
    var selected by remember { mutableStateOf<CauLecture?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun clearResults() {
        matches = null
        selected = null
        message = null
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Search CAU timetable") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(80); clearResults() },
                    label = { Text("Course name") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !busy,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CauCampus.entries.forEach { option ->
                        FilterChip(
                            selected = campus == option,
                            onClick = { campus = option; clearResults() },
                            label = { Text(if (option == CauCampus.SEOUL) "Seoul" else "Da Vinci") },
                            enabled = !busy,
                        )
                    }
                }
                TextButton(
                    onClick = {
                        focus.clearFocus()
                        clearResults()
                        busy = true
                        scope.launch {
                            when (val result = client.search(name, campus)) {
                                is ApiResult.Success -> matches = result.data
                                is ApiResult.Failure -> message = if (result.detail == "cau_term_inactive") {
                                    "Could not identify the current undergraduate semester."
                                } else "Could not load the timetable. Search again."
                            }
                            busy = false
                        }
                    },
                    enabled = name.isNotBlank() && !busy,
                ) { Text("Search courses") }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                message?.let { Text(it) }
                matches?.let { result ->
                    val term = result.term
                    Text("Semester ${term.semester}, ${term.year} · ${term.start} to ${term.end}")
                    if (result.lectures.isEmpty()) Text("No matching courses this semester.")
                    LazyColumn(Modifier.heightIn(max = 255.dp)) {
                        items(result.lectures) { lecture ->
                            val sameCourse = courseId == null || linkedCourse.matches(lecture)
                            val selectable = !busy && lecture.meetings.isNotEmpty() && sameCourse
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable(enabled = selectable) { selected = lecture }
                                    .padding(vertical = 6.dp),
                            ) {
                                RadioButton(selected = selected == lecture, onClick = null, enabled = selectable)
                                Column(Modifier.padding(start = 10.dp)) {
                                    Text("${lecture.title} · ${lecture.courseCode}-${lecture.section}")
                                    if (lecture.department.isNotBlank()) {
                                        Text(lecture.department, style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (lecture.meetings.isEmpty()) {
                                        Text("Class times are unavailable. Add them manually.", style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (!sameCourse) {
                                        Text("This course or section does not match the linked course.", style = MaterialTheme.typography.bodySmall)
                                    }
                                    lecture.meetings.forEach { meeting ->
                                        val day = meeting.day.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH)
                                        val display = "$day ${meeting.start}–${meeting.end}"
                                        Text(listOfNotNull(display, meeting.room).joinToString(" · "),
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val lecture = selected ?: return@TextButton
                    busy = true
                    message = null
                    scope.launch {
                        when (val result = client.addToTimetable(timetable, lecture, courseId)) {
                            is ApiResult.Success -> onImported(result.data)
                            is ApiResult.Failure -> {
                                message = "Could not add this section. Check the current semester and try again."
                                busy = false
                            }
                        }
                    }
                },
                enabled = selected != null && !busy,
            ) { Text("Add selected section") }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("Close") } },
    )
}
