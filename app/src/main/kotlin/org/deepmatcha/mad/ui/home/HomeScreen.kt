package org.deepmatcha.mad.ui.home

import org.deepmatcha.mad.contract.NoteKind
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import org.deepmatcha.mad.R
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.CalendarItemPatch
import org.deepmatcha.mad.contract.CalendarKind
import org.deepmatcha.mad.contract.DateRange
import org.deepmatcha.mad.contract.Origin
import org.deepmatcha.mad.contract.PatchField
import org.deepmatcha.mad.ui.components.Calendar
import org.deepmatcha.mad.ui.components.TaskCard
import org.deepmatcha.mad.ui.components.TaskUiModel
import org.deepmatcha.mad.ui.theme.MoaRed
import java.time.LocalDate
import java.time.ZoneId
import org.deepmatcha.mad.contract.CalendarItem
@Composable
fun HomeScreen(
    isDemo: Boolean,
    onOpenAi: () -> Unit,
    onSettingsClick: () -> Unit,
    onTaskClick: (String) -> Unit = {},
    onLocalNoteClick: (String) -> Unit = {}
) {
    val context = LocalContext.current

    val dependencies = remember {
        (context.applicationContext as MadApplication).dependencies
    }

    val today = remember {
        LocalDate.now(ZoneId.of("Asia/Seoul"))
    }

    var selectedEpochDay by rememberSaveable {
        mutableLongStateOf(today.toEpochDay())
    }

    var isMonthExpanded by rememberSaveable {
        mutableStateOf(false)
    }

    var errorMessage by remember {
        mutableStateOf<String?>(null)
    }

    val selectedDate = LocalDate.ofEpochDay(
        selectedEpochDay
    )

    val range = remember(selectedDate) {
        val first = selectedDate.withDayOfMonth(1)

        DateRange(
            from = first.minusDays(14),
            to = first.plusMonths(1).plusDays(14)
        )
    }

    val courses by remember(dependencies) {
        dependencies.school.observeCourses()
    }.collectAsState(initial = emptyList())

    val calendarItems by remember(dependencies, range) {
        dependencies.calendar.observeCalendar(
            range = range,
            includeCompleted = true
        )
    }.collectAsState(initial = emptyList())

    // Fetch all assignments and local notes without restricting them to the
    // selected month. The calendar flow still provides nearby personal events.
    val assignments by remember(dependencies) {
        dependencies.school.observeAssignments(includeCompleted = true)
    }.collectAsState(initial = emptyList())
    val notes by remember(dependencies) {
        dependencies.notes.observeNotes()
    }.collectAsState(initial = emptyList())
    val localNoteIds = notes.filter { it.kind == NoteKind.LOCAL }.map { it.id }.toSet()

    val courseNames = courses.associate { it.id to it.name }

    val allSchoolTasks = assignments.mapNotNull { assignment ->
        assignment.dueAt?.let { due ->
            CalendarItem(
                id = assignment.id,
                origin = Origin.SCHOOL,
                kind = CalendarKind.ASSIGNMENT,
                title = assignment.title,
                description = assignment.description,
                startAt = due,
                endAt = null,
                courseId = assignment.courseId,
                assignmentId = assignment.id,
                classMode = null,
                location = null,
                timetableEntryId = null,
                completed = assignment.completed,
                hidden = assignment.hidden,
                source = assignment.source,
            )
        }
    }
    val allLocalNotes = notes.filter { it.kind == NoteKind.LOCAL }
        .mapNotNull { note ->
            note.dateAt?.let { due ->
                CalendarItem(
                    id = note.id, origin = Origin.USER,
                    kind = CalendarKind.ASSIGNMENT, title = note.title,
                    description = note.body, startAt = due, endAt = null,
                    courseId = note.courseId, assignmentId = null,
                    classMode = null, location = null, timetableEntryId = null,
                    completed = note.completed, hidden = note.hidden, source = null,
                )
            }
        }
    val homeItems = (calendarItems + allSchoolTasks + allLocalNotes)
        .distinctBy { it.id }
        .filter { it.kind != CalendarKind.CLASS && !it.hidden }

    val markedDates = homeItems.map {
        it.startAt.date
    }.toSet()

    val scope = rememberCoroutineScope()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF8F9FB)),
        contentPadding = PaddingValues(
            start = 22.dp,
            end = 22.dp,
            top = 40.dp,
            bottom = 130.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {

                Column(
                    modifier = Modifier.padding(
                        top = 20.dp,
                        bottom = 20.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = if (isDemo) "Hi, Serena!" else "나의 일정",
                        color = Color(0xFF171923),
                        fontSize = 27.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        text = "Here's your day at a glance",
                        color = Color(0xFF9297A2),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onSettingsClick) {
                    Text(if (isDemo) "데모 계정" else "학교 계정")
                }
                TextButton(onClick = onOpenAi) { Text(stringResource(R.string.summary_title)) }
            }
        }

        item {
            Calendar(
                selectedDate = selectedDate,
                markedDates = markedDates,
                expanded = isMonthExpanded,
                onDateSelected = { date ->
                    selectedEpochDay = date.toEpochDay()
                },
                onExpandedChange = {
                    isMonthExpanded = !isMonthExpanded
                },
                onPrevious = {
                    val newDate = if (isMonthExpanded) {
                        selectedDate.minusMonths(1)
                    } else {
                        selectedDate.minusWeeks(1)
                    }
                    selectedEpochDay = newDate.toEpochDay()
                },
                onNext = {
                    val newDate = if (isMonthExpanded) {
                        selectedDate.plusMonths(1)
                    } else {
                        selectedDate.plusWeeks(1)
                    }
                    selectedEpochDay = newDate.toEpochDay()
                }
            )
        }

        if (errorMessage != null) {
            item {
                Text(
                    text = errorMessage.orEmpty(),
                    color = MoaRed,
                    fontSize = 13.sp
                )
            }
        }

        // Every future due date, plus any unfinished past-due tasks.
        val displayedItems = homeItems.filter { item ->
            item.startAt.date >= selectedDate ||
                (item.kind == CalendarKind.ASSIGNMENT && item.completed != true)
        }
        val dates = displayedItems.map { it.startAt.date }.distinct().sorted()
        val hasAnyTask = displayedItems.isNotEmpty()

        if (!hasAnyTask) {
            item {
                Text(
                    text = "선택한 날짜에 예정된 할 일이 없어요.",
                    color = Color(0xFF9297A2),
                    fontSize = 14.sp,
                    modifier = Modifier.padding(top = 28.dp)
                )
            }
        }

        dates.forEach { date ->
            val originalItems = displayedItems.filter {
                it.startAt.date == date
            }

            if (originalItems.isNotEmpty()) {
                val tasks = originalItems.map { item ->
                    TaskUiModel(
                        id = item.id,
                        title = item.title,
                        subtitle = courseNames[item.courseId]
                            ?: when (item.kind) {
                                CalendarKind.EVENT -> "개인 일정"
                                CalendarKind.LECTURE -> "강의"
                                else -> "과제"
                            },
                        completed = item.completed == true,
                        dueDate = item.startAt.date,
                        dueTime = item.startAt.time,
                        showDeadline =
                            item.kind == CalendarKind.ASSIGNMENT,
                        canComplete =
                            item.assignmentId != null ||
                                    item.origin == Origin.USER,
                        canOpen = item.assignmentId != null || item.id in localNoteIds
                    )
                }

                item(key = "tasks-$date") {
                    TaskCard(
                        date = date,
                        tasks = tasks,
                        highlighted = date == selectedDate,
                        onTaskClick = { itemId ->
                            originalItems
                                .firstOrNull { it.id == itemId }
                                ?.let { item ->
                                    when {
                                        item.assignmentId != null -> onTaskClick(item.assignmentId!!)
                                        item.id in localNoteIds -> onLocalNoteClick(item.id)
                                    }
                                }
                        },
                        onToggleCompleted = { itemId, checked ->
                            val original = originalItems.firstOrNull {
                                it.id == itemId
                            }

                            if (original != null) {
                                scope.launch {
                                    val failed = when {
                                        original.assignmentId != null -> {
                                            dependencies.school
                                                .setUserCompleted(
                                                    original.assignmentId!!,
                                                    checked
                                                ) is ApiResult.Failure
                                        }

                                        original.id in localNoteIds -> {
                                            dependencies.notes.setNoteCompleted(
                                                original.id, checked
                                            ) is ApiResult.Failure
                                        }

                                        original.origin == Origin.USER -> {
                                            dependencies.calendar
                                                .updateCalendarItem(
                                                    original.id,
                                                    CalendarItemPatch(
                                                        completed =
                                                            PatchField.Set(checked)
                                                    )
                                                ) is ApiResult.Failure
                                        }

                                        else -> false
                                    }

                                    errorMessage = if (failed) {
                                        "완료 상태를 변경하지 못했어요."
                                    } else {
                                        null
                                    }
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}
