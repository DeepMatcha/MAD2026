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
        title = { Text("중앙대 강의시간표 검색") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(80); clearResults() },
                    label = { Text("교과목명") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !busy,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CauCampus.entries.forEach { option ->
                        FilterChip(
                            selected = campus == option,
                            onClick = { campus = option; clearResults() },
                            label = { Text(if (option == CauCampus.SEOUL) "서울" else "다빈치") },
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
                                    "현재 진행 중인 학부 정규학기를 확인할 수 없습니다."
                                } else "강의시간표를 불러오지 못했습니다. 다시 검색해 주세요."
                            }
                            busy = false
                        }
                    },
                    enabled = name.isNotBlank() && !busy,
                ) { Text("과목 검색") }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                message?.let { Text(it) }
                matches?.let { result ->
                    val term = result.term
                    Text("${term.year}학년도 ${term.semester}학기 · ${term.start} ~ ${term.end}")
                    if (result.lectures.isEmpty()) Text("해당 학기에 일치하는 강좌가 없습니다.")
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
                                        Text("시간을 확인할 수 없어 직접 등록해야 합니다.", style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (!sameCourse) {
                                        Text("연결된 과목명 또는 분반과 다릅니다.", style = MaterialTheme.typography.bodySmall)
                                    }
                                    lecture.meetings.forEach { meeting ->
                                        val day = "월화수목금토일"[meeting.day.value - 1]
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
                                message = "등록하지 못했습니다. 현재 학기의 강좌를 다시 확인해 주세요."
                                busy = false
                            }
                        }
                    }
                },
                enabled = selected != null && !busy,
            ) { Text("선택한 분반 등록") }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("닫기") } },
    )
}

