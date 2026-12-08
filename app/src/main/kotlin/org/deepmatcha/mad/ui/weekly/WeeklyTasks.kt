package org.deepmatcha.mad.ui.weekly

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.contract.AppSettings
import org.deepmatcha.mad.contract.CalendarItem
import org.deepmatcha.mad.contract.CalendarItemPatch
import org.deepmatcha.mad.contract.CalendarKind
import org.deepmatcha.mad.contract.Course
import org.deepmatcha.mad.contract.Origin
import org.deepmatcha.mad.contract.PatchField
import org.deepmatcha.mad.ui.calendar.formatEventSubtitle
import org.deepmatcha.mad.ui.components.TaskCard
import org.deepmatcha.mad.ui.components.TaskUiModel
import org.deepmatcha.mad.ui.settings.filterCompletedCalendarItems
import java.time.LocalDate

/** Weekly 상단의 보기 전환 */
enum class WeeklyMode(val label: String) {
    TIMETABLE("Timetable"),
    TASKS("Tasks")
}

/** 디자인의 `.seg`: 연회색 바탕에 고른 쪽만 흰 알약 */
@Composable
fun WeeklyModeToggle(
    selected: WeeklyMode,
    onSelect: (WeeklyMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFFF3F3F5))
            .padding(3.dp)
            .selectableGroup()
    ) {
        WeeklyMode.entries.forEach { mode ->
            val on = mode == selected
            val shape = RoundedCornerShape(17.dp)

            Box(
                modifier = Modifier
                    .then(
                        if (on) Modifier.shadow(2.dp, shape) else Modifier
                    )
                    .clip(shape)
                    .background(if (on) Color.White else Color.Transparent)
                    .selectable(
                        selected = on,
                        role = Role.Tab,
                        onClick = { onSelect(mode) }
                    )
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = mode.label,
                    color = if (on) WeeklyInk else Color(0xFF9A9AA8),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium
                )
            }
        }
    }
}

/**
 * Tasks 보기: 고른 주의 마감과 일정을 요일별 카드로 보여 준다.
 * 수업은 시간표에서 보므로 넣지 않는다. 여러 날 일정은 이번 주 안의 첫날에 둔다.
 */
@Composable
fun WeeklyTaskList(
    weekStart: LocalDate,
    today: LocalDate,
    items: List<CalendarItem>,
    courses: List<Course>,
    localNoteIds: Set<String>,
    onAssignmentClick: (String) -> Unit,
    onLocalNoteClick: (String) -> Unit,
    onEventClick: (CalendarItem) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val dependencies = remember(context.applicationContext) {
        (context.applicationContext as MadApplication).dependencies
    }
    val scope = rememberCoroutineScope()

    val appSettings by remember(dependencies) {
        dependencies.settings.observeSettings()
    }.collectAsState(initial = AppSettings())

    val notes by remember(dependencies) {
        dependencies.notes.observeNotes()
    }.collectAsState(initial = emptyList())
    val folders by remember(dependencies) {
        dependencies.notes.observeNoteCourseSummaries()
    }.collectAsState(initial = emptyList())

    val folderOfNote = notes.associate { it.id to it.folderId }
    val folderNames = folders.associate { it.folderId to it.displayName }
    val courseNames = courses.associate { it.id to it.name }

    val tasks = filterCompletedCalendarItems(
        items = items.filter {
            it.kind != CalendarKind.CLASS && it.kind != CalendarKind.LECTURE
        },
        showCompleted = appSettings.showCompletedItems
    )
    val byDay = tasks.groupBy { maxOf(it.startAt.date, weekStart) }
        .toSortedMap()

    if (byDay.isEmpty()) {
        Box(modifier = modifier.padding(top = 40.dp), contentAlignment = Alignment.TopCenter) {
            Text(
                text = "No tasks this week.",
                color = Color(0xFF9297A2),
                fontSize = 14.sp
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        byDay.forEach { (date, dayItems) ->
            val sorted = dayItems.sortedBy { it.startAt.time }

            item(key = "weekly-tasks-$date") {
                TaskCard(
                    date = date,
                    highlighted = date == today,
                    faded = date < today,
                    tasks = sorted.map { item ->
                        val isNote = item.id in localNoteIds

                        TaskUiModel(
                            id = item.id,
                            title = item.title,
                            subtitle = if (isNote) {
                                folderOfNote[item.id]?.let { folderNames[it] } ?: "Notes"
                            } else {
                                courseNames[item.courseId] ?: when (item.kind) {
                                    CalendarKind.EVENT -> formatEventSubtitle(item)
                                    else -> "Assignment"
                                }
                            },
                            badge = if (item.origin == Origin.GOOGLE) "Google" else null,
                            completed = item.completed == true,
                            dueDate = item.startAt.date,
                            dueTime = item.startAt.time,
                            showDeadline = item.kind == CalendarKind.ASSIGNMENT && !isNote,
                            canComplete = item.assignmentId != null ||
                                isNote || item.origin == Origin.USER,
                            canOpen = item.assignmentId != null || isNote || item.kind == CalendarKind.EVENT
                        )
                    },
                    onTaskClick = { id ->
                        val item = sorted.firstOrNull { it.id == id } ?: return@TaskCard
                        val assignmentId = item.assignmentId

                        when {
                            assignmentId != null -> onAssignmentClick(assignmentId)
                            item.id in localNoteIds -> onLocalNoteClick(item.id)
                            item.kind == CalendarKind.EVENT -> onEventClick(item)
                        }
                    },
                    onToggleCompleted = { id, checked ->
                        val item = sorted.firstOrNull { it.id == id } ?: return@TaskCard
                        val assignmentId = item.assignmentId

                        scope.launch {
                            when {
                                assignmentId != null ->
                                    dependencies.school.setUserCompleted(assignmentId, checked)

                                item.id in localNoteIds ->
                                    dependencies.notes.setNoteCompleted(item.id, checked)

                                item.origin == Origin.USER ->
                                    dependencies.calendar.updateCalendarItem(
                                        item.id,
                                        CalendarItemPatch(completed = PatchField.Set(checked))
                                    )

                                else -> Unit
                            }
                        }
                    }
                )
            }
        }
    }
}
