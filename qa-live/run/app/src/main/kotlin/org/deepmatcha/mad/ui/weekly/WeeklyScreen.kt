package org.deepmatcha.mad.ui.weekly

import org.deepmatcha.mad.contract.NoteKind
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.contract.CalendarItem
import org.deepmatcha.mad.contract.CalendarKind
import org.deepmatcha.mad.contract.DateRange
import org.deepmatcha.mad.ui.calendar.PendingChangesBanner
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private val KstZone = ZoneId.of("Asia/Seoul")
private val MonthDay = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)

private val ScreenBackground = Color(0xFFFAF9FA)
private val HeaderButtonFace = Color(0xFFF3F3F5)
private val LegendText = Color(0xFF8A8A99)

/** 필터에서 고르는 일정 종류 */
private enum class WeeklyFilter(val label: String) {
    CLASS("Class"),
    DEADLINE("Deadline"),
    EVENT("Event")
}

private fun CalendarItem.filterCategory(): WeeklyFilter = when (kind) {
    CalendarKind.ASSIGNMENT -> WeeklyFilter.DEADLINE
    CalendarKind.CLASS, CalendarKind.LECTURE -> WeeklyFilter.CLASS
    CalendarKind.EVENT -> WeeklyFilter.EVENT
}

/** Weekly 탭: 수업과 마감을 한 주 단위로 보여 주는 시간표 화면 */
@Composable
fun WeeklyScreen(
    onAssignmentClick: (String) -> Unit,
    onLocalNoteClick: (String) -> Unit = {},
    onEventClick: (CalendarItem) -> Unit = {},
    onAddEventClick: (LocalDate) -> Unit = {},
    onPendingChangesClick: () -> Unit = {},
    onRegisterClick: () -> Unit,
    onClassClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val dependencies = remember(context.applicationContext) {
        (context.applicationContext as MadApplication).dependencies
    }

    // 현재 시각 선과 "오늘" 표시를 위해 주기적으로 갱신
    val now by produceState(LocalDateTime.now(KstZone)) {
        while (true) {
            delay(30_000)
            value = LocalDateTime.now(KstZone)
        }
    }
    val today = now.toLocalDate()
    val thisWeekStart = today.with(
        TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)
    )

    var weekStartEpochDay by rememberSaveable {
        mutableLongStateOf(thisWeekStart.toEpochDay())
    }
    val weekStart = LocalDate.ofEpochDay(weekStartEpochDay)
    val weekEnd = weekStart.plusDays(6)

    val courses by remember(dependencies) {
        dependencies.school.observeCourses()
    }.collectAsState(initial = emptyList())

    // 완료 항목 표시 여부는 앱 설정을 따른다
    val items by remember(dependencies, weekStart) {
        dependencies.calendar.observeCalendar(
            range = DateRange(from = weekStart, to = weekEnd)
        )
    }.collectAsState(initial = emptyList())

    val notes by remember(dependencies) {
        dependencies.notes.observeNotes()
    }.collectAsState(initial = emptyList())
    val localNoteIds = notes.filter { it.kind == NoteKind.LOCAL }.map { it.id }.toSet()

    val pendingChanges by remember(dependencies) {
        dependencies.calendar.observePendingChanges()
    }.collectAsState(initial = emptyList())

    // 직접 등록한 수업까지 색이 겹치지 않게 하려면 시간표 항목도 알아야 한다
    val timetableEntries by remember(dependencies) {
        dependencies.timetable.observeTimetableEntries()
    }.collectAsState(initial = emptyList())

    val courseOrder = remember(courses, timetableEntries) {
        buildColorOrder(courses, timetableEntries)
    }

    // 화면에 보여 줄 일정 종류. 처음에는 전부 보여 준다
    var shownKinds by rememberSaveable {
        mutableStateOf(WeeklyFilter.entries.map { it.name })
    }
    var filterMenuOpen by remember { mutableStateOf(false) }
    var addMenuOpen by remember { mutableStateOf(false) }
    val filterActive = shownKinds.size < WeeklyFilter.entries.size

    val shownItems = remember(items, shownKinds) {
        items.filter { it.filterCategory().name in shownKinds }
    }

    // Timetable / Tasks 보기 전환
    var mode by rememberSaveable { mutableStateOf(WeeklyMode.TIMETABLE) }

    // 제목을 누르면 열리는 월 달력 (먼 주로 바로 이동)
    var weekPickerOpen by remember { mutableStateOf(false) }

    // 값이 바뀌면 시간표가 현재 시각 근처로 스크롤한다
    var recenterRequest by remember { mutableIntStateOf(0) }

    // 좁은 칸에 작은 글자를 넣기 때문에 기본 자간을 없앤다
    ProvideTextStyle(
        LocalTextStyle.current.copy(letterSpacing = 0.sp)
    ) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(ScreenBackground)
                // 떠 있는 BottomBar에 가리지 않게
                .padding(bottom = 108.dp)
        ) {
            // 제목과 오른쪽 버튼
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 16.dp, top = 28.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 제목: 누르면 월 달력이 열리고, 고른 주로 이동한다
                Box {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { weekPickerOpen = !weekPickerOpen },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Weekly",
                            color = WeeklyInk,
                            fontSize = 28.sp,
                            lineHeight = 36.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Spacer(Modifier.width(6.dp))

                        Icon(
                            imageVector = if (weekPickerOpen) {
                                Icons.Filled.KeyboardArrowUp
                            } else {
                                Icons.Filled.KeyboardArrowDown
                            },
                            contentDescription = "Pick a week from the calendar",
                            tint = WeeklyInk,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    if (weekPickerOpen) {
                        val below = with(LocalDensity.current) {
                            IntOffset(x = 0, y = 44.dp.roundToPx())
                        }

                        Popup(
                            alignment = Alignment.TopStart,
                            offset = below,
                            onDismissRequest = { weekPickerOpen = false },
                            properties = PopupProperties(focusable = true)
                        ) {
                            // 팝업은 화면의 글자 설정을 물려받지 않아 다시 지정한다
                            ProvideTextStyle(
                                LocalTextStyle.current.copy(
                                    letterSpacing = 0.sp
                                )
                            ) {
                                WeekPicker(
                                    selectedWeekStart = weekStart,
                                    today = today,
                                    onWeekSelected = { picked ->
                                        weekStartEpochDay = picked.toEpochDay()
                                        weekPickerOpen = false
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.weight(1f))

                // 시간표 등록
                Box {
                    HeaderButton(
                        icon = Icons.Filled.Add,
                        description = "Add schedule item",
                        active = addMenuOpen,
                        onClick = { addMenuOpen = true }
                    )

                    DropdownMenu(
                        expanded = addMenuOpen,
                        onDismissRequest = { addMenuOpen = false },
                        containerColor = Color.White
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Add event",
                                    color = WeeklyInk,
                                    fontSize = 14.sp
                                )
                            },
                            onClick = {
                                addMenuOpen = false
                                val defaultDate = if (today in weekStart..weekEnd) today else weekStart
                                onAddEventClick(defaultDate)
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Set up timetable",
                                    color = WeeklyInk,
                                    fontSize = 14.sp
                                )
                            },
                            onClick = {
                                addMenuOpen = false
                                onRegisterClick()
                            }
                        )
                    }
                }

                Spacer(Modifier.width(10.dp))

                // 오늘이 있는 주로 이동
                HeaderButton(
                    icon = Icons.Outlined.Today,
                    description = "Go to today",
                    active = false,
                    onClick = {
                        weekStartEpochDay = thisWeekStart.toEpochDay()
                        recenterRequest++
                    }
                )

                Spacer(Modifier.width(10.dp))

                // 일정 종류 필터
                Box {
                    HeaderButton(
                        icon = Icons.Outlined.Tune,
                        description = "Filter by type",
                        active = filterActive,
                        onClick = { filterMenuOpen = true }
                    )

                    DropdownMenu(
                        expanded = filterMenuOpen,
                        onDismissRequest = { filterMenuOpen = false },
                        containerColor = Color.White
                    ) {
                        WeeklyFilter.entries.forEach { filter ->
                            val checked = filter.name in shownKinds

                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = filter.label,
                                        color = WeeklyInk,
                                        fontSize = 14.sp
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (checked) {
                                            Icons.Filled.CheckBox
                                        } else {
                                            Icons.Filled.CheckBoxOutlineBlank
                                        },
                                        contentDescription = null,
                                        tint = if (checked) {
                                            WeeklyBlue
                                        } else {
                                            WeeklyMute
                                        }
                                    )
                                },
                                onClick = {
                                    shownKinds = if (checked) {
                                        shownKinds - filter.name
                                    } else {
                                        shownKinds + filter.name
                                    }
                                }
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = 14.dp,
                        bottom = 18.dp
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                WeeklyModeToggle(
                    selected = mode,
                    onSelect = { mode = it }
                )

                WeekNavigator(
                    label = "${weekStart.format(MonthDay)} – " +
                        weekEnd.format(MonthDay),
                    onPrevious = {
                        weekStartEpochDay =
                            weekStart.minusWeeks(1).toEpochDay()
                    },
                    onNext = {
                        weekStartEpochDay =
                            weekStart.plusWeeks(1).toEpochDay()
                    }
                )
            }

            if (pendingChanges.isNotEmpty()) {
                PendingChangesBanner(
                    count = pendingChanges.size,
                    onClick = onPendingChangesClick,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                )
            }

            if (mode == WeeklyMode.TASKS) {
                WeeklyTaskList(
                    weekStart = weekStart,
                    today = today,
                    items = shownItems,
                    courses = courses,
                    localNoteIds = localNoteIds,
                    onAssignmentClick = onAssignmentClick,
                    onLocalNoteClick = onLocalNoteClick,
                    onEventClick = onEventClick,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                )
                return@Column
            }

            WeeklyTimetable(
                weekStart = weekStart,
                today = today,
                now = now.toLocalTime(),
                items = shownItems,
                courseOrder = courseOrder,
                recenterRequest = recenterRequest,
                onAssignmentClick = onAssignmentClick,
                onLocalNoteClick = onLocalNoteClick,
                onEventClick = onEventClick,
                localNoteIds = localNoteIds,
                onClassClick = onClassClick,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            )

            WeeklyLegend()
        }
    }
}

// 제목 오른쪽의 네모 버튼 (36dp, 모서리 10dp). 필터가 걸려 있으면 파랗게 표시한다
@Composable
private fun HeaderButton(
    icon: ImageVector,
    description: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (active) {
                    WeeklyBlue.copy(alpha = 0.16f)
                } else {
                    HeaderButtonFace
                }
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (active) WeeklyBlue else WeeklyInk,
            modifier = Modifier.size(18.dp)
        )
    }
}

// "‹ Oct 27 – Nov 2 ›"
@Composable
private fun WeekNavigator(
    label: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit
) {
    val shape = RoundedCornerShape(20.dp)

    Row(
        modifier = Modifier
            .clip(shape)
            .background(Color.White)
            .border(1.dp, WeeklyLine, shape)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WeekArrow(
            icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            description = "Previous week",
            onClick = onPrevious
        )

        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 4.dp),
            color = WeeklyInk,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )

        WeekArrow(
            icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            description = "Next week",
            onClick = onNext
        )
    }
}

@Composable
private fun WeekArrow(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = WeeklyInk,
            modifier = Modifier.size(16.dp)
        )
    }
}

// 범례: 수업 / 온라인 / 휴강 / 마감
@Composable
private fun WeeklyLegend() {
    val sample = CoursePalettes.first()
    val swatchShape = RoundedCornerShape(4.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 16.dp, top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LegendItem(label = "Class") {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(swatchShape)
                    .background(sample.face)
            )
        }

        LegendItem(label = "Online") {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(swatchShape)
                    .background(sample.face)
                    .dashedOutline(sample.text, 4.dp)
            )
        }

        LegendItem(label = "Cancelled") {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(swatchShape)
                    .background(CancelledFace),
                contentAlignment = Alignment.Center
            ) {
                // 취소선
                Box(
                    modifier = Modifier
                        .width(10.dp)
                        .height(1.3.dp)
                        .background(WeeklyMute)
                )
            }
        }

        LegendItem(label = "Due (bottom line = due time)") {
            Box(
                modifier = Modifier
                    .width(14.dp)
                    .height(16.dp)
                    .meltingOutline(sample, 5.dp)
            )
        }
    }
}

@Composable
private fun LegendItem(
    label: String,
    swatch: @Composable () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        swatch()

        Text(
            text = label,
            color = LegendText,
            fontSize = 10.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}
