package org.deepmatcha.mad.ui.home

import org.deepmatcha.mad.contract.NoteKind
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.deepmatcha.mad.LatestNoticeBrief
import org.deepmatcha.mad.LatestNoticeState
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.NoticeSummaryOrigin
import org.deepmatcha.mad.SummaryProvider
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.AppSettings
import org.deepmatcha.mad.contract.CalendarItem
import org.deepmatcha.mad.contract.CalendarItemPatch
import org.deepmatcha.mad.contract.CalendarKind
import org.deepmatcha.mad.contract.DateRange
import org.deepmatcha.mad.contract.WorkSummary
import org.deepmatcha.mad.contract.Origin
import org.deepmatcha.mad.contract.PatchField
import org.deepmatcha.mad.ui.calendar.PendingChangesBanner
import org.deepmatcha.mad.ui.calendar.formatEventSubtitle
import org.deepmatcha.mad.ui.components.Calendar
import org.deepmatcha.mad.ui.components.TaskCard
import org.deepmatcha.mad.ui.components.TaskUiModel
import org.deepmatcha.mad.ui.settings.filterCompletedCalendarItems
import org.deepmatcha.mad.ui.theme.MoaBlue
import org.deepmatcha.mad.ui.theme.MoaRed
import java.time.LocalDate
import java.time.ZoneId

@Composable
internal fun HomeScreen(
    isDemo: Boolean,
    onQuickSummary: (LatestNoticeBrief?) -> Unit,
    onSettingsClick: () -> Unit,
    onAccountClick: () -> Unit,
    modifier: Modifier = Modifier,
    onTaskClick: (String) -> Unit = {},
    onLocalNoteClick: (String) -> Unit = {},
    onEventClick: (CalendarItem) -> Unit = {},
    onAddEventClick: (LocalDate) -> Unit = {},
    onPendingChangesClick: () -> Unit = {},
) {
    val context = LocalContext.current
    val width = LocalWindowInfo.current.containerSize.width
    val wide = with(LocalDensity.current) { width.toDp() >= 680.dp }
    val sidePadding = if (wide) 22.dp else 16.dp

    val app = context.applicationContext as MadApplication
    val dependencies = remember(app) { app.dependencies }
    val latestNotice by app.latestNoticeSummary.collectAsState()
    val usage by app.aiUsage.collectAsState()
    val owner = app.noticeOwner
    val state = latestNotice
    val notice = when {
        owner == null -> LatestNoticeState.Empty
        state is LatestNoticeState.Generating && (state.owner != owner || state.provider != usage.activeProvider) ->
            LatestNoticeState.Loading
        state is LatestNoticeState.Ready && (state.owner != owner || when (state.brief.line.origin) {
            NoticeSummaryOrigin.ON_DEVICE -> usage.activeProvider != SummaryProvider.DEVICE
            NoticeSummaryOrigin.PERSONAL_SERVER -> usage.activeProvider != SummaryProvider.SERVER
            NoticeSummaryOrigin.EXCERPT -> false
        }) -> LatestNoticeState.Loading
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
    }.collectAsState(initial = null)

    // WorkSummary is the backend's authoritative SCHOOL ASSIGNMENT summary.
    // Notes and personal events do not count toward these four figures.
    val summaryRange = remember(selectedDate) {
        DateRange(selectedDate, selectedDate)
    }
    val workSummary by remember(dependencies, summaryRange) {
        dependencies.calendar.observeWorkSummary(summaryRange)
    }.collectAsState(initial = WorkSummary(0, 0, 0, 0))

    val appSettings by remember(dependencies) {
        dependencies.settings.observeSettings()
    }.collectAsState(initial = AppSettings())

    val loadedChanges by remember(dependencies) {
        dependencies.calendar.observePendingChanges()
    }.collectAsState(initial = null)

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
    val homeItems = filterCompletedCalendarItems(
        items = calendarItems.orEmpty().filter { it.kind != CalendarKind.CLASS && !it.hidden },
        showCompleted = appSettings.showCompletedItems,
    )
    val pendingChanges = loadedChanges.orEmpty()

    val markedDates = homeItems.map {
        it.startAt.date
    }.toSet()

    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var scrollAfterDateSelection by remember { mutableStateOf(false) }

    // An empty first layout would clamp the restored scroll position on return from detail.
    if ((calendarItems == null || loadedChanges == null) &&
        (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0)
    ) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    // The list starts at the selected date, so the first group is either that
    // day's tasks or the nearest upcoming date when the chosen day is empty.
    val displayedItems = homeItems
        .filter { it.startAt.date >= selectedDate }
        .sortedWith(compareBy({ it.startAt.date }, { it.startAt.time }))
    val dates = displayedItems.map { it.startAt.date }.distinct()
    val hasAnyTask = displayedItems.isNotEmpty()

    LaunchedEffect(selectedDate, hasAnyTask, scrollAfterDateSelection, pendingChanges.size) {
        if (scrollAfterDateSelection) {
            // Header (0), optional pending banner, Calendar, School task summary, optional error.
            // Scroll directly to the first applicable date section.
            val pendingOffset = if (pendingChanges.isNotEmpty()) 1 else 0
            val itemIndex = if (hasAnyTask) {
                3 + pendingOffset + (if (errorMessage != null) 1 else 0)
            } else {
                2 + pendingOffset
            }
            listState.animateScrollToItem(itemIndex)
            scrollAfterDateSelection = false
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFFF8F9FB)),
        contentPadding = PaddingValues(
            start = sidePadding,
            end = sidePadding,
            top = 12.dp,
            bottom = 16.dp
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = if (wide) 4.dp else 0.dp),
                    verticalArrangement = Arrangement.spacedBy(if (wide) 5.dp else 0.dp)
                ) {
                    Text(
                        text = if (isDemo) "Hi, Serena!" else "My schedule",
                        color = Color(0xFF171923),
                        fontSize = if (wide) 24.sp else 21.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (wide) {
                        Text(
                            text = "Here's your day at a glance",
                            color = Color(0xFF65738B),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        AccountButton(isDemo, onAccountClick, compact = true)
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (wide) AccountButton(isDemo, onAccountClick)
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFEEF3FA))
                            .clickable { onAddEventClick(selectedDate) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "Add personal event",
                            tint = MoaBlue,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    // Keep AI tools reachable without taking space from the calendar.
                    IconButton(
                        onClick = { onQuickSummary(null) },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFFE8F0FF))
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = "Open AI summary",
                            tint = Color(0xFF4F73B5),
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    IconButton(
                        onClick = onSettingsClick,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFFEEF3FA))
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = "Open settings",
                            tint = Color(0xFF4F73B5),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            NoticeSummaryCard(notice, courseNames, app::noticeSettingsChanged, onQuickSummary)
        }

        if (pendingChanges.isNotEmpty()) {
            item(key = "pending-changes-banner") {
                PendingChangesBanner(
                    count = pendingChanges.size,
                    onClick = onPendingChangesClick
                )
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
                    HomeSummaryMetric(
                        "Total", workSummary.total, Modifier.weight(1f),
                        valueColor = Color(0xFF171923),
                        cardColor = Color(0xFFF3F4F7)
                    )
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
                    HomeSummaryMetric(
                        "Upcoming", workSummary.upcoming, Modifier.weight(1f),
                        valueColor = Color(0xFF4F73B5),
                        cardColor = Color(0xFFF0F4FB)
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
                                    CalendarKind.EVENT -> formatEventSubtitle(item)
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
                        canOpen = item.assignmentId != null ||
                                item.id in localNoteIds ||
                                item.kind == CalendarKind.EVENT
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
                                        item.kind == CalendarKind.EVENT -> onEventClick(item)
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

@Composable
private fun AccountButton(isDemo: Boolean, onClick: () -> Unit, compact: Boolean = false) {
    TextButton(
        onClick = onClick,
        contentPadding = if (compact) PaddingValues(0.dp) else ButtonDefaults.TextButtonContentPadding,
    ) {
        Text(if (isDemo) "Demo account" else "School account")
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
            .padding(horizontal = 6.dp, vertical = 9.dp),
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
