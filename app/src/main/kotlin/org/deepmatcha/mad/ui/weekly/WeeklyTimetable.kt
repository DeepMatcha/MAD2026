package org.deepmatcha.mad.ui.weekly

import androidx.compose.foundation.ScrollState
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.launch
import org.deepmatcha.mad.contract.CalendarItem
import org.deepmatcha.mad.contract.CalendarKind
import org.deepmatcha.mad.contract.ClassMode
import org.deepmatcha.mad.contract.Origin
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

// 색과 치수는 Figma 'Weekly Screen – 마감 과제 v2' 카드를 그린 값 그대로다.
internal val WeeklyInk = Color(0xFF1B1B2F)
internal val WeeklyMute = Color(0xFF9A9AA8)
internal val WeeklyLine = Color(0xFFEFEFF2)
internal val WeeklyBlue = Color(0xFF4F73B5)
internal val CancelledFace = Color(0xFFEFEFF2)
private val SaturdayColor = Color(0xFF4D76C2)
private val SundayColor = Color(0xFFC25B5B)
private val AllDayBackground = Color(0xFFFBFBFD)
private val AllDayTopLine = Color(0xFFE4E4EA)
private val AllDayLabel = Color(0xFF6B6B7B)

private val TimeColumnWidth = 26.dp
private val DayHeaderHeight = 44.dp
private val HourHeight = 44.dp
private val DeadlineBlockHeight = 52.dp

// 마감 블록 높이를 분으로 바꾼 값. 겹침을 판단할 때 쓴다
private val DeadlineBlockMinutes =
    (DeadlineBlockHeight / HourHeight * 60f).roundToInt()
private val GridTopPadding = 12.dp
private val GridBottomPadding = 10.dp
private val AllDayHeight = 80.dp
private val BlockRadius = 9.dp
private val BlockGap = 2.dp
private val FadeHeight = 26.dp

private val TimeFormat = DateTimeFormatter.ofPattern("HH:mm")
private val DayLabels = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")

/**
 * 7칸 주간 시간표 카드.
 * 요일 줄과 종일 칸은 고정이고, 가운데 시간 칸(00~24시)만 세로로 스크롤된다.
 *
 * @param recenterRequest 값이 바뀔 때마다 현재 시각 근처로 스크롤한다.
 */
@Composable
internal fun WeeklyTimetable(
    weekStart: LocalDate,
    today: LocalDate,
    now: LocalTime,
    items: List<CalendarItem>,
    courseOrder: Map<String, Int>,
    recenterRequest: Int,
    onAssignmentClick: (String) -> Unit,
    onLocalNoteClick: (String) -> Unit,
    onEventClick: (CalendarItem) -> Unit = {},
    localNoteIds: Set<String>,
    onClassClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(18.dp)
    val density = LocalDensity.current
    val scrollState = rememberScrollState()
    var viewportHeight by remember { mutableIntStateOf(0) }

    val todayIndex = (0..6).firstOrNull {
        weekStart.plusDays(it.toLong()) == today
    }

    val layout = remember(items, weekStart) {
        buildWeekLayout(items, weekStart, DeadlineBlockMinutes)
    }

    // 처음 열 때와 "오늘" 버튼을 누를 때: 이번 주면 현재 시각, 아니면 아침 8시 근처로
    val currentNow by rememberUpdatedState(now)
    val currentTodayIndex by rememberUpdatedState(todayIndex)
    val ready = viewportHeight > 0

    LaunchedEffect(recenterRequest, ready) {
        if (!ready) return@LaunchedEffect

        val focusMinute = if (currentTodayIndex != null) {
            currentNow.toSecondOfDay() / 60
        } else {
            8 * 60
        }
        val target = with(density) {
            minuteOffset(focusMinute).toPx()
        } - viewportHeight / 3f

        if (recenterRequest == 0) {
            scrollState.scrollTo(target.roundToInt().coerceAtLeast(0))
        } else {
            scrollState.animateScrollTo(target.roundToInt().coerceAtLeast(0))
        }
    }

    Column(
        modifier = modifier
            .clip(shape)
            .background(Color.White)
            .border(1.dp, WeeklyLine, shape)
            .padding(1.dp)
    ) {
        DayHeader(
            weekStart = weekStart,
            todayIndex = todayIndex
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(WeeklyLine)
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .onSizeChanged { viewportHeight = it.height }
        ) {
            TimeGrid(
                layout = layout,
                courseOrder = courseOrder,
                todayIndex = todayIndex,
                now = now,
                scrollState = scrollState,
                onAssignmentClick = onAssignmentClick,
                onLocalNoteClick = onLocalNoteClick,
                onEventClick = onEventClick,
                localNoteIds = localNoteIds,
                onClassClick = onClassClick
            )

            // 위·아래 흐림: 더 스크롤할 내용이 있다는 표시
            if (scrollState.canScrollBackward) {
                ScrollFade(
                    fromTop = true,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            }
            if (scrollState.canScrollForward) {
                ScrollFade(
                    fromTop = false,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }

            HiddenBlockHints(
                layout = layout,
                courseOrder = courseOrder,
                scrollState = scrollState,
                viewportHeight = viewportHeight
            )
        }

        AllDayRow(
            layout = layout,
            courseOrder = courseOrder,
            onAssignmentClick = onAssignmentClick,
            onLocalNoteClick = onLocalNoteClick,
            onEventClick = onEventClick,
            localNoteIds = localNoteIds
        )
    }
}

@Composable
private fun ScrollFade(
    fromTop: Boolean,
    modifier: Modifier = Modifier
) {
    val solid = Color.White.copy(alpha = 0.9f)
    val clear = Color.White.copy(alpha = 0f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(FadeHeight)
            .background(
                Brush.verticalGradient(
                    if (fromTop) listOf(solid, clear) else listOf(clear, solid)
                )
            )
    )
}

// 요일 사이 세로 선.
// 선은 각 칸의 왼쪽 1dp 를 차지한다. 블록이 칸 왼쪽에서 2.5dp 띄우고 폭이
// (칸 - 4dp) 이므로, 선과 블록 사이가 좌우 모두 1.5dp 로 같아진다.
private fun DrawScope.drawColumnLines() {
    val timeColumn = TimeColumnWidth.toPx()
    val columnWidth = (size.width - timeColumn) / 7f

    repeat(7) { index ->
        drawRect(
            color = WeeklyLine,
            topLeft = Offset(timeColumn + columnWidth * index, 0f),
            size = Size(1.dp.toPx(), size.height)
        )
    }
}

// ---------------------------------------------------------------
// 요일 줄
// ---------------------------------------------------------------

@Composable
private fun DayHeader(
    weekStart: LocalDate,
    todayIndex: Int?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(DayHeaderHeight)
            .drawBehind { drawColumnLines() }
    ) {
        Spacer(Modifier.width(TimeColumnWidth))

        repeat(7) { index ->
            val date = weekStart.plusDays(index.toLong())
            val isToday = index == todayIndex
            val dateLabel = "${date.monthValue}/${date.dayOfMonth}"

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(top = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 요일 글자는 오늘이어도 다른 요일과 같은 색
                Text(
                    text = DayLabels[index],
                    color = when (date.dayOfWeek) {
                        DayOfWeek.SATURDAY -> SaturdayColor
                        DayOfWeek.SUNDAY -> SundayColor
                        else -> WeeklyInk
                    },
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )

                // 오늘은 날짜를 파란 알약으로 표시
                if (isToday) {
                    Text(
                        text = dateLabel,
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(WeeklyBlue)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        color = Color(0xFFF5F5F5),
                        fontSize = 9.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                } else {
                    Text(
                        text = dateLabel,
                        modifier = Modifier.padding(top = 2.dp),
                        color = WeeklyMute,
                        fontSize = 9.sp,
                        lineHeight = 12.sp
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------
// 시간 칸 (스크롤 영역)
// ---------------------------------------------------------------

private fun minuteOffset(minute: Int): Dp {
    return GridTopPadding +
        HourHeight * ((minute - GridStartMinute) / 60f)
}

@Composable
private fun TimeGrid(
    layout: WeekLayout,
    courseOrder: Map<String, Int>,
    todayIndex: Int?,
    now: LocalTime,
    scrollState: ScrollState,
    onAssignmentClick: (String) -> Unit,
    onLocalNoteClick: (String) -> Unit,
    onEventClick: (CalendarItem) -> Unit,
    localNoteIds: Set<String>,
    onClassClick: (String) -> Unit
) {
    val gridHeight = GridTopPadding +
        HourHeight * GridHours +
        GridBottomPadding

    val nowMinute = now.toSecondOfDay() / 60

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(scrollState)
            .height(gridHeight)
            .drawWithContent {
                val timeColumn = TimeColumnWidth.toPx()
                val columnWidth = (size.width - timeColumn) / 7f

                // 시간 선: 세로 선과 같은 방식으로 각 시간의 위쪽 1dp 를 차지한다
                repeat(GridHours + 1) { hour ->
                    val y = (GridTopPadding + HourHeight * hour).toPx()
                    drawRect(
                        color = WeeklyLine,
                        topLeft = Offset(timeColumn, y),
                        size = Size(size.width - timeColumn, 1.dp.toPx())
                    )
                }
                drawColumnLines()

                drawContent()

                // 현재 시각: 한 주 전체에 실선, 오늘 칸에는 점과 굵은 선
                if (
                    todayIndex != null &&
                    nowMinute in GridStartMinute..GridEndMinute
                ) {
                    val y = minuteOffset(nowMinute).toPx()
                    val todayLeft = timeColumn + columnWidth * todayIndex

                    drawLine(
                        color = WeeklyBlue.copy(alpha = 0.55f),
                        start = Offset(timeColumn, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawLine(
                        color = WeeklyBlue,
                        start = Offset(todayLeft, y),
                        end = Offset(todayLeft + columnWidth, y),
                        strokeWidth = 2.dp.toPx()
                    )
                    drawCircle(
                        color = WeeklyBlue,
                        radius = 4.dp.toPx(),
                        center = Offset(todayLeft, y)
                    )
                }
            }
    ) {
        // 시간 줄 ("09" 표기)
        Box(
            modifier = Modifier
                .width(TimeColumnWidth)
                .fillMaxHeight()
        ) {
            repeat(GridHours + 1) { hour ->
                Text(
                    text = "%02d".format(GridStartMinute / 60 + hour),
                    modifier = Modifier
                        .width(21.dp)
                        .offset(
                            y = GridTopPadding + HourHeight * hour - 6.dp
                        ),
                    color = WeeklyMute,
                    fontSize = 9.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.End
                )
            }
        }

        layout.timed.forEach { blocks ->
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                val columnWidth = maxWidth

                blocks.forEach { block ->
                    // 겹치는 블록은 칸을 똑같이 나누고 사이를 2dp 띄운다
                    val slotWidth = (
                        columnWidth - 4.dp - BlockGap * (block.columns - 1)
                        ) / block.columns
                    val x = 2.5.dp + (slotWidth + BlockGap) * block.column
                    val palette = paletteFor(block.item, courseOrder)
                    val duration = HourHeight *
                        ((block.endMinute - block.startMinute) / 60f)

                    if (block.isDeadline) {
                        // 아래 선이 마감 시각 위치에 오도록 놓는다
                        Box(
                            modifier = Modifier
                                .offset(
                                    x = x,
                                    y = minuteOffset(block.endMinute) +
                                        1.dp - duration
                                )
                                .size(width = slotWidth, height = duration)
                        ) {
                            DeadlineBlock(
                                block = block,
                                palette = palette,
                                onClick = onAssignmentClick,
                                onLocalNoteClick = onLocalNoteClick,
                                localNoteIds = localNoteIds
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .offset(
                                    x = x,
                                    y = minuteOffset(block.startMinute) +
                                        2.5.dp
                                )
                                .size(
                                    width = slotWidth,
                                    height = duration - 4.dp
                                )
                        ) {
                            ClassBlock(
                                block = block,
                                palette = palette,
                                onClassClick = onClassClick,
                                onEventClick = onEventClick
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 수업·일정 블록.
 * 대면은 과목 색 면만, 온라인은 같은 색 계열 점선 테두리, 휴강은 회색 면과 취소선.
 * 직접 등록한 수업은 누르면 그 수업 시간을 고치는 화면으로 간다.
 */
@Composable
private fun ClassBlock(
    block: TimedBlock,
    palette: CoursePalette,
    onClassClick: (String) -> Unit,
    onEventClick: (CalendarItem) -> Unit
) {
    val item = block.item
    val entryId = item.timetableEntryId
    val isEvent = item.kind == CalendarKind.EVENT
    val narrow = block.columns > 1
    val cancelled = item.classMode == ClassMode.CANCELLED
    val online = item.classMode == ClassMode.ONLINE

    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(BlockRadius))
            .background(if (cancelled) CancelledFace else palette.face)
            .clickable(enabled = entryId != null || isEvent) {
                when {
                    entryId != null -> onClassClick(entryId)
                    isEvent -> onEventClick(item)
                }
            }
            .then(
                if (online) {
                    Modifier.dashedOutline(palette.text, BlockRadius)
                } else {
                    Modifier
                }
            )
            .padding(
                start = if (narrow) 3.dp else 5.dp,
                end = if (narrow) 1.dp else 2.dp,
                top = 6.dp,
                bottom = 5.dp
            ),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = item.title,
            color = if (cancelled) WeeklyMute else WeeklyInk,
            fontSize = if (narrow) 8.sp else 9.sp,
            lineHeight = if (narrow) 10.sp else 12.sp,
            fontWeight = FontWeight.SemiBold,
            textDecoration = if (cancelled) {
                TextDecoration.LineThrough
            } else {
                null
            }
        )

        // 좁은 칸의 온라인 수업은 자리가 없어 점선만 표시
        val modeLabel = when {
            cancelled -> "Cancelled"
            online && !narrow -> "Online"
            item.origin == Origin.GOOGLE -> "Google"
            else -> null
        }

        if (modeLabel != null) {
            Text(
                text = modeLabel,
                color = if (cancelled) WeeklyMute else palette.text,
                fontSize = 8.sp,
                lineHeight = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

// 온라인 수업 표시: 안쪽에 그리는 1.2dp 점선 (3 그리고 2 띄움)
internal fun Modifier.dashedOutline(
    color: Color,
    radius: Dp
): Modifier = drawBehind {
    val stroke = 1.2.dp.toPx()

    drawRoundRect(
        color = color,
        topLeft = Offset(stroke / 2, stroke / 2),
        size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius(
            (radius.toPx() - stroke / 2).coerceAtLeast(0f)
        ),
        style = Stroke(
            width = stroke,
            pathEffect = PathEffect.dashPathEffect(
                floatArrayOf(3.dp.toPx(), 2.dp.toPx())
            )
        )
    )
}

/**
 * 마감 과제 블록: 위쪽이 녹아 사라지는 모양.
 * 윗변 없이 아래·좌·우 선만 있고, 아래 선이 마감 시각 위치다.
 */
@Composable
private fun DeadlineBlock(
    block: TimedBlock,
    palette: CoursePalette,
    onClick: (String) -> Unit,
    onLocalNoteClick: (String) -> Unit,
    localNoteIds: Set<String>
) {
    val item = block.item
    val narrow = block.columns > 1
    val completed = item.completed == true
    val time = block.labelTime.format(TimeFormat)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .alpha(if (completed) 0.45f else 1f)
            .meltingOutline(palette, BlockRadius)
            .clickable(enabled = item.assignmentId != null || item.id in localNoteIds) {
                if (item.assignmentId != null) onClick(item.assignmentId!!)
                else if (item.id in localNoteIds) onLocalNoteClick(item.id)
            }
            .padding(
                start = if (narrow) 3.dp else 5.dp,
                end = if (narrow) 0.dp else 2.dp,
                bottom = 6.dp
            ),
        verticalArrangement = Arrangement.spacedBy(
            space = 1.dp,
            alignment = Alignment.Bottom
        )
    ) {
        Text(
            text = item.title,
            color = WeeklyInk,
            fontSize = if (narrow) 8.sp else 9.sp,
            lineHeight = if (narrow) 10.sp else 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textDecoration = if (completed) {
                TextDecoration.LineThrough
            } else {
                null
            }
        )

        // 넓은 칸은 "13:00 마감", 절반 칸은 시각만
        Text(
            text = if (narrow) time else "Due $time",
            color = palette.text,
            fontSize = if (narrow) 7.sp else 8.sp,
            lineHeight = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun bottomRoundedPath(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    radius: Float
): Path = Path().apply {
    val corner = CornerRadius(radius.coerceAtLeast(0f))

    addRoundRect(
        RoundRect(
            left = left,
            top = top,
            right = right,
            bottom = bottom,
            topLeftCornerRadius = CornerRadius.Zero,
            topRightCornerRadius = CornerRadius.Zero,
            bottomRightCornerRadius = corner,
            bottomLeftCornerRadius = corner
        )
    )
}

/**
 * 마감 블록의 면과 선.
 * 면은 위로 갈수록 투명해지고, 좌·우 선(1dp)도 위로 갈수록 사라진다.
 * 아래 선(2dp)이 마감 시각을 나타낸다.
 */
internal fun Modifier.meltingOutline(
    palette: CoursePalette,
    radius: Dp
): Modifier = drawBehind {
    val r = radius.toPx()
    val side = 1.dp.toPx()
    val bottom = 2.dp.toPx()

    val outer = bottomRoundedPath(0f, 0f, size.width, size.height, r)

    drawPath(
        path = outer,
        brush = Brush.verticalGradient(
            0f to palette.face.copy(alpha = 0f),
            0.65f to palette.face.copy(alpha = 0.9f),
            1f to palette.face
        )
    )

    // 윗변이 생기지 않게 안쪽 도형을 위로 넉넉히 뺀다
    val inner = bottomRoundedPath(
        left = side,
        top = -bottom,
        right = size.width - side,
        bottom = size.height - bottom,
        radius = r - side
    )

    drawPath(
        path = Path.combine(PathOperation.Difference, outer, inner),
        brush = Brush.verticalGradient(
            0f to palette.line.copy(alpha = 0f),
            0.75f to palette.line,
            1f to palette.line
        )
    )
}

// ---------------------------------------------------------------
// 화면 밖 일정 표시 ("↓ 23:59")
// ---------------------------------------------------------------

@Composable
private fun HiddenBlockHints(
    layout: WeekLayout,
    courseOrder: Map<String, Int>,
    scrollState: ScrollState,
    viewportHeight: Int
) {
    if (viewportHeight == 0) return

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val scroll = scrollState.value
    val margin = with(density) { 14.dp.toPx() }

    fun top(block: TimedBlock) = with(density) {
        minuteOffset(block.startMinute).toPx()
    }

    fun bottom(block: TimedBlock) = with(density) {
        minuteOffset(block.endMinute).toPx()
    }

    fun scrollTo(block: TimedBlock) {
        scope.launch {
            val target = top(block) - viewportHeight / 3f
            scrollState.animateScrollTo(target.toInt().coerceAtLeast(0))
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 위쪽으로 지나간 일정
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(top = 7.dp)
        ) {
            Spacer(Modifier.width(TimeColumnWidth))

            layout.timed.forEach { blocks ->
                val hidden = blocks
                    .filter { bottom(it) <= scroll + margin }
                    .maxByOrNull { bottom(it) }

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    if (hidden != null) {
                        HintPill(
                            arrow = "↑",
                            block = hidden,
                            palette = paletteFor(hidden.item, courseOrder),
                            onClick = { scrollTo(hidden) }
                        )
                    }
                }
            }
        }

        // 아래쪽에 남은 일정
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(bottom = 7.dp)
        ) {
            Spacer(Modifier.width(TimeColumnWidth))

            layout.timed.forEach { blocks ->
                val hidden = blocks
                    .filter { top(it) >= scroll + viewportHeight - margin }
                    .minByOrNull { top(it) }

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    if (hidden != null) {
                        HintPill(
                            arrow = "↓",
                            block = hidden,
                            palette = paletteFor(hidden.item, courseOrder),
                            onClick = { scrollTo(hidden) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HintPill(
    arrow: String,
    block: TimedBlock,
    palette: CoursePalette,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(100.dp)

    Text(
        text = "$arrow ${block.labelTime.format(TimeFormat)}",
        modifier = Modifier
            .shadow(elevation = 2.dp, shape = shape)
            .clip(shape)
            .background(Color.White)
            .border(1.dp, palette.line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 5.dp, vertical = 2.dp),
        color = palette.text,
        fontSize = 8.sp,
        lineHeight = 10.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        softWrap = false
    )
}

// ---------------------------------------------------------------
// 종일 칸
// ---------------------------------------------------------------

@Composable
private fun AllDayRow(
    layout: WeekLayout,
    courseOrder: Map<String, Int>,
    onAssignmentClick: (String) -> Unit,
    onLocalNoteClick: (String) -> Unit,
    onEventClick: (CalendarItem) -> Unit,
    localNoteIds: Set<String>
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(AllDayHeight)
            .background(AllDayBackground)
            .drawBehind {
                drawColumnLines()
                drawLine(
                    color = AllDayTopLine,
                    start = Offset(0f, 0f),
                    end = Offset(size.width, 0f),
                    strokeWidth = 1.dp.toPx()
                )
            }
    ) {
        Box(
            modifier = Modifier
                .width(TimeColumnWidth)
                .fillMaxHeight(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "All\nday",
                color = AllDayLabel,
                fontSize = 8.sp,
                lineHeight = 10.sp,
                textAlign = TextAlign.Center,
                fontWeight = FontWeight.Medium
            )
        }

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            val columnWidth = maxWidth / 7

            // 다 못 넣은 날을 누르면 그날의 종일 항목을 모두 펼친다
            var expandedDay by remember(layout) {
                mutableStateOf<Int?>(null)
            }

            fun open(item: CalendarItem) {
                val assignmentId = item.assignmentId

                if (assignmentId != null) {
                    onAssignmentClick(assignmentId)
                } else if (item.id in localNoteIds) {
                    onLocalNoteClick(item.id)
                } else if (item.kind == CalendarKind.EVENT) {
                    onEventClick(item)
                }
            }

            layout.allDay.forEach { block ->
                val palette = paletteFor(block.item, courseOrder)
                val span = block.endDay - block.startDay + 1
                val completed = block.item.completed == true

                if (block.isDeadline) {
                    // 시각 없는 마감: 맨 아래 줄에 마감 블록 모양으로
                    Box(
                        modifier = Modifier
                            .offset(
                                x = columnWidth * block.startDay + 2.5.dp,
                                y = 46.dp
                            )
                            .size(width = columnWidth - 4.dp, height = 28.dp)
                            .alpha(if (completed) 0.45f else 1f)
                            .meltingOutline(palette, BlockRadius)
                            .clickable(
                                enabled = layout.allDayOverflow[block.startDay] > 0 ||
                                    block.item.assignmentId != null ||
                                    block.item.id in localNoteIds
                            ) {
                                if (layout.allDayOverflow[block.startDay] > 0) {
                                    expandedDay = block.startDay
                                } else {
                                    open(block.item)
                                }
                            }
                            .padding(start = 5.dp, end = 2.dp, bottom = 6.dp),
                        contentAlignment = Alignment.BottomStart
                    ) {
                        Text(
                            text = block.item.title,
                            color = WeeklyInk,
                            fontSize = 8.sp,
                            lineHeight = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textDecoration = if (completed) {
                                TextDecoration.LineThrough
                            } else {
                                null
                            }
                        )
                    }
                } else {
                    // 여러 날 일정: 가로 막대, 날짜가 겹치면 다음 줄
                    Box(
                        modifier = Modifier
                            .offset(
                                x = columnWidth * block.startDay + 2.5.dp,
                                y = 7.dp + 19.dp * block.lane
                            )
                            .size(
                                width = columnWidth * span - 4.dp,
                                height = 16.dp
                            )
                            .clip(RoundedCornerShape(5.dp))
                            .background(palette.face)
                            .clickable(enabled = block.item.kind == CalendarKind.EVENT) {
                                open(block.item)
                            }
                            .padding(start = 6.dp, end = 4.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = block.item.title,
                            color = WeeklyInk,
                            fontSize = 9.sp,
                            lineHeight = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 자리가 모자라 못 넣은 항목 수
            layout.allDayOverflow.forEachIndexed { day, count ->
                if (count > 0) {
                    Box(
                        modifier = Modifier
                            .offset(x = columnWidth * day, y = 38.dp)
                            .width(columnWidth)
                            .padding(end = 3.dp),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Text(
                            text = "+$count",
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .clickable { expandedDay = day }
                                .background(Color.White)
                                .border(
                                    1.dp,
                                    AllDayTopLine,
                                    RoundedCornerShape(100.dp)
                                )
                                .padding(horizontal = 4.dp),
                            color = AllDayLabel,
                            fontSize = 7.sp,
                            lineHeight = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            BackHandler(enabled = expandedDay != null) { expandedDay = null }

            expandedDay?.let { day ->
                // 누른 요일 칸 위에 띄우되 카드 밖으로 나가지 않게 한다
                val x = (columnWidth * day + columnWidth / 2 - AllDayPopupWidth / 2)
                    .coerceIn(0.dp, (maxWidth - AllDayPopupWidth).coerceAtLeast(0.dp))

                Popup(
                    alignment = Alignment.BottomStart,
                    offset = with(LocalDensity.current) {
                        IntOffset(x.roundToPx(), -4.dp.roundToPx())
                    },
                    onDismissRequest = { expandedDay = null },
                    // focusable=true면 닫힌 뒤 포커스가 돌아오지 않아 ANR이 난다. 뒤로 가기는 BackHandler가 처리
                    properties = PopupProperties(focusable = false)
                ) {
                    AllDayPopup(
                        blocks = layout.allDayByDay[day],
                        courseOrder = courseOrder,
                        canOpen = { item ->
                            item.assignmentId != null ||
                                item.id in localNoteIds ||
                                item.kind == CalendarKind.EVENT
                        },
                        onItemClick = { item ->
                            expandedDay = null
                            open(item)
                        }
                    )
                }
            }
        }
    }
}

private val AllDayPopupWidth = 172.dp

/** 하루의 종일 항목 전체. 항목을 누르면 상세로 넘어간다. */
@Composable
private fun AllDayPopup(
    blocks: List<AllDayBlock>,
    courseOrder: Map<String, Int>,
    canOpen: (CalendarItem) -> Boolean,
    onItemClick: (CalendarItem) -> Unit
) {
    val shape = RoundedCornerShape(14.dp)

    Column(
        modifier = Modifier
            .width(AllDayPopupWidth)
            .heightIn(max = 232.dp)
            .shadow(elevation = 8.dp, shape = shape)
            .clip(shape)
            .background(Color.White)
            .border(1.dp, AllDayTopLine, shape)
            .verticalScroll(rememberScrollState())
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        blocks.forEach { block ->
            val item = block.item
            val palette = paletteFor(item, courseOrder)
            val completed = item.completed == true
            val rowShape = RoundedCornerShape(8.dp)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (completed) 0.45f else 1f)
                    .clip(rowShape)
                    .background(palette.face)
                    .clickable(enabled = canOpen(item)) { onItemClick(item) }
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 마감은 과목 색 세로 선, 여러 날 일정은 선 없이
                if (block.isDeadline) {
                    Box(
                        modifier = Modifier
                            .size(width = 3.dp, height = 14.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .background(palette.line)
                    )

                    Spacer(Modifier.width(6.dp))
                }

                Text(
                    text = item.title,
                    modifier = Modifier.weight(1f),
                    color = WeeklyInk,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = if (completed) {
                        TextDecoration.LineThrough
                    } else {
                        null
                    }
                )
            }
        }
    }
}
