package org.deepmatcha.mad.ui.home

import org.deepmatcha.mad.contract.NoteKind
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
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
import org.deepmatcha.mad.LatestNoticeBrief
import org.deepmatcha.mad.LatestNoticeState
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.NoticeSummaryOrigin
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.CalendarItemPatch
import org.deepmatcha.mad.contract.CalendarKind
import org.deepmatcha.mad.contract.CalendarRepository
import org.deepmatcha.mad.contract.DateRange
import org.deepmatcha.mad.contract.WorkSummary
import org.deepmatcha.mad.contract.Origin
import org.deepmatcha.mad.contract.PatchField
import org.deepmatcha.mad.contract.PendingChange
import org.deepmatcha.mad.ui.components.Calendar
import org.deepmatcha.mad.ui.components.TaskCard
import org.deepmatcha.mad.ui.components.TaskUiModel
import org.deepmatcha.mad.ui.theme.MoaRed
import java.time.LocalDate
import java.time.ZoneId

@Composable
private fun NoticeSummaryCard(
    state: LatestNoticeState,
    onRetry: () -> Unit,
    onSummarize: (LatestNoticeBrief?) -> Unit,
) {
    val brief = (state as? LatestNoticeState.Ready)?.brief
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.latest_notice_summary), fontWeight = FontWeight.Bold)
            if (brief != null) {
                Text(brief.title, fontWeight = FontWeight.SemiBold)
                Text(brief.line.text)
                Text(
                    stringResource(when (brief.line.origin) {
                        NoticeSummaryOrigin.ON_DEVICE -> R.string.notice_summary_device
                        NoticeSummaryOrigin.PERSONAL_SERVER -> R.string.notice_summary_server
                        NoticeSummaryOrigin.EXCERPT -> R.string.notice_summary_excerpt
                    }),
                    fontSize = 12.sp,
                )
            } else when (state) {
                LatestNoticeState.Loading -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.notice_summary_loading))
                }
                LatestNoticeState.Unavailable -> Text(stringResource(R.string.notice_summary_unavailable))
                else -> Text(stringResource(R.string.notice_summary_empty))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { onSummarize(brief) }) { Text(stringResource(R.string.quick_summarize)) }
                if (state == LatestNoticeState.Unavailable) {
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.retry_notice_summary)) }
                }
            }
        }
    }
}

@Composable
private fun PendingChangeCard(
    change: PendingChange,
    title: String?,
    calendar: CalendarRepository,
    enabled: Boolean,
    failed: Boolean,
    onResolve: (Boolean) -> Unit
) {
    val fallbackTitle by produceState<String?>(null, calendar, change.itemId, title) {
        if (title == null) {
            when (val item = calendar.getCalendarItem(change.itemId)) {
                is ApiResult.Success -> value = item.data.title
                is ApiResult.Failure -> Unit
            }
        }
    }
    val field = when (change.field) {
        "dueAt" -> "마감일"
        "availableAt" -> "제출 시작일"
        "startAt" -> "시작일"
        "endAt" -> "종료일"
        else -> "날짜"
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(title ?: fallbackTitle ?: "학교 일정", fontWeight = FontWeight.Bold)
            Text("기존 $field: ${change.oldValue?.replace('T', ' ') ?: "날짜 없음"}")
            Text("제안된 $field: ${change.newValue?.replace('T', ' ') ?: "날짜 없음"}")
            Text("거부하면 기존 날짜를 유지해요.", fontSize = 13.sp)
            if (failed) Text("변경을 처리하지 못했어요. 다시 시도해 주세요.", color = MoaRed)
            Row {
                TextButton(enabled = enabled, onClick = { onResolve(false) }) { Text("거부") }
                TextButton(enabled = enabled, onClick = { onResolve(true) }) { Text("승인") }
            }
        }
    }
}

@Composable
internal fun HomeScreen(
    isDemo: Boolean,
    onOpenAi: () -> Unit,
    onQuickSummary: (LatestNoticeBrief?) -> Unit,
    onSettingsClick: () -> Unit,
    onTaskClick: (String) -> Unit = {},
    onLocalNoteClick: (String) -> Unit = {}
) {
    val context = LocalContext.current

    val app = context.applicationContext as MadApplication
    val dependencies = remember(app) { app.dependencies }
    val latestNotice by app.latestNoticeSummary.collectAsState()
    val owner = app.noticeOwner
    val state = latestNotice
    val notice = when {
        owner == null -> LatestNoticeState.Empty
        state is LatestNoticeState.Ready && state.owner != owner -> LatestNoticeState.Loading
        else -> state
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

    // Keep calendar marks around the selected date while showing upcoming
    // items up to ten years ahead. Do not generate an unbounded timetable.
    val range = remember(selectedDate.year) {
        DateRange(
            from = LocalDate.of(selectedDate.year - 1, 1, 1),
            to = LocalDate.of(selectedDate.year + 10, 12, 31)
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

    // WorkSummary is the backend's authoritative SCHOOL ASSIGNMENT summary.
    // Notes and personal events do not count toward these four figures.
    val summaryRange = remember(selectedDate) {
        DateRange(selectedDate, selectedDate)
    }
    val workSummary by remember(dependencies, summaryRange) {
        dependencies.calendar.observeWorkSummary(summaryRange)
    }.collectAsState(initial = WorkSummary(0, 0, 0, 0))

    val pendingChanges by remember(dependencies) {
        dependencies.calendar.observePendingChanges()
    }.collectAsState(initial = emptyList())
    var reviewExpanded by rememberSaveable { mutableStateOf(false) }
    var resolvingId by remember { mutableStateOf<String?>(null) }
    var failedChangeId by remember { mutableStateOf<String?>(null) }

    // A pending school change may refer to an assignment outside the visible date range.
    val assignments by remember(dependencies) {
        dependencies.school.observeAssignments(includeCompleted = true, includeHidden = true)
    }.collectAsState(initial = emptyList())
    // Notes are observed only to identify projected local notes and their folders.
    // Home does NOT create separate CalendarItems or duplicate calendar entries.
    val notes by remember(dependencies) {
        dependencies.notes.observeNotes()
    }.collectAsState(initial = emptyList())
    val folders by remember(dependencies) {
        dependencies.notes.observeNoteCourseSummaries()
    }.collectAsState(initial = emptyList())
    val localNotesById = notes.filter { it.kind == NoteKind.LOCAL }.associateBy { it.id }
    val localNoteIds = localNotesById.keys
    val folderNames = folders.associate { it.folderId to it.displayName }
    val courseNames = courses.associate { it.id to it.name }
    val homeItems = calendarItems.filter { it.kind != CalendarKind.CLASS && !it.hidden }

    val markedDates = homeItems.map {
        it.startAt.date
    }.toSet()

    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var scrollAfterDateSelection by remember { mutableStateOf(false) }

    // The list starts at the selected date, so the first group is either that
    // day's tasks or the nearest upcoming date when the chosen day is empty.
    val displayedItems = homeItems
        .filter { it.startAt.date >= selectedDate }
        .sortedWith(compareBy({ it.startAt.date }, { it.startAt.time }))
    val dates = displayedItems.map { it.startAt.date }.distinct()
    val hasAnyTask = displayedItems.isNotEmpty()

    val pendingRowCount = if (pendingChanges.isEmpty()) 0 else 1 + if (reviewExpanded) pendingChanges.size else 0
    LaunchedEffect(selectedDate, hasAnyTask, scrollAfterDateSelection, pendingRowCount) {
        if (scrollAfterDateSelection) {
            // The pending review header and its expanded cards appear before the calendar.
            val summaryIndex = 2 + pendingRowCount
            val itemIndex = if (hasAnyTask) summaryIndex + 1 + (if (errorMessage != null) 1 else 0) else summaryIndex
            listState.animateScrollToItem(itemIndex)
            scrollAfterDateSelection = false
        }
    }

    fun resolve(changeId: String, approve: Boolean) {
        if (resolvingId != null) return
        resolvingId = changeId
        failedChangeId = null
        scope.launch {
            try {
                if (dependencies.calendar.resolvePendingChange(changeId, approve) is ApiResult.Failure) {
                    failedChangeId = changeId
                }
            } finally {
                resolvingId = null
            }
        }
    }

    LazyColumn(
        state = listState,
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
            NoticeSummaryCard(notice, app::noticeSettingsChanged, onQuickSummary)
        }

        if (pendingChanges.isNotEmpty()) {
            item(key = "pending-header") {
                TextButton(onClick = { reviewExpanded = !reviewExpanded }) {
                    val action = if (reviewExpanded) "접기" else "확인하기"
                    Text("학교 일정 변경 ${pendingChanges.size}건 $action")
                }
            }
            if (reviewExpanded) {
                items(pendingChanges, key = { "change-${it.id}" }) { change ->
                    val title = assignments.firstOrNull { it.id == change.itemId }?.title
                        ?: calendarItems.firstOrNull { it.id == change.itemId }?.title
                    PendingChangeCard(
                        change = change,
                        title = title,
                        calendar = dependencies.calendar,
                        enabled = resolvingId == null,
                        failed = failedChangeId == change.id,
                        onResolve = { approve -> resolve(change.id, approve) }
                    )
                }
            }
        }

        item {
            Calendar(
                selectedDate = selectedDate,
                markedDates = markedDates,
                expanded = isMonthExpanded,
                onDateSelected = { date ->
                    selectedEpochDay = date.toEpochDay()
                    scrollAfterDateSelection = true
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
                    scrollAfterDateSelection = true
                },
                onNext = {
                    val newDate = if (isMonthExpanded) {
                        selectedDate.plusMonths(1)
                    } else {
                        selectedDate.plusWeeks(1)
                    }
                    selectedEpochDay = newDate.toEpochDay()
                    scrollAfterDateSelection = true
                }
            )
        }

        // Explicitly labelled as SCHOOL assignments: the repository's
        // WorkSummary does not include personal notes or calendar events.
        item(key = "school-summary-$selectedDate") {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(
                    text = "${selectedDate.month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH)} ${selectedDate.dayOfMonth} · School assignments",
                    color = Color(0xFF171923),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HomeSummaryMetric("Total", workSummary.total, Modifier.weight(1f))
                    HomeSummaryMetric(
                        "Done", workSummary.completed, Modifier.weight(1f),
                        valueColor = Color(0xFF24804B),
                        cardColor = Color(0xFFEAF7EF)
                    )
                    HomeSummaryMetric(
                        "Left", workSummary.remaining, Modifier.weight(1f),
                        valueColor = Color(0xFFD64545),
                        cardColor = Color(0xFFFDECEC)
                    )
                }
            }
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

        if (!hasAnyTask) {
            item {
                Text(
                    text = "Nothing scheduled after this date.",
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
                        subtitle = if (item.id in localNoteIds) {
                            localNotesById[item.id]?.folderId?.let { folderNames[it] } ?: "Notes"
                        } else {
                            courseNames[item.courseId]
                                ?: when (item.kind) {
                                    CalendarKind.EVENT -> "Personal"
                                    CalendarKind.LECTURE -> "Lecture"
                                    else -> "Assignment"
                                }
                        },
                        completed = item.completed == true,
                        dueDate = item.startAt.date,
                        dueTime = item.startAt.time,
                        showDeadline =
                            item.kind == CalendarKind.ASSIGNMENT && item.id !in localNoteIds,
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
                                        "Couldn't update the completion status."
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

// Compact reusable summary cell. Values come from CalendarRepository.observeWorkSummary.
@Composable
private fun HomeSummaryMetric(
    label: String,
    value: Int,
    modifier: Modifier = Modifier,
    valueColor: Color = Color(0xFF4F73B5),
    cardColor: Color = Color(0xFFF0F4FB)
) {
    Column(
        modifier = modifier
            .background(cardColor, RoundedCornerShape(15.dp))
            .padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = value.toString(),
            color = valueColor,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp
        )
        Text(
            text = label,
            color = Color(0xFF6E7583),
            fontSize = 11.sp,
            maxLines = 1
        )
    }
}
