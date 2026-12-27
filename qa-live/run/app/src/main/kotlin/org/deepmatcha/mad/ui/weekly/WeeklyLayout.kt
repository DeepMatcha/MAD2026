package org.deepmatcha.mad.ui.weekly

import androidx.compose.ui.graphics.Color
import org.deepmatcha.mad.contract.CalendarItem
import org.deepmatcha.mad.contract.CalendarKind
import org.deepmatcha.mad.contract.Course
import org.deepmatcha.mad.contract.TimetableEntry
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

// 시간표가 보여 주는 시간 범위 (00시 ~ 24시)
internal const val GridStartMinute = 0
internal const val GridEndMinute = 24 * 60
internal const val GridHours = (GridEndMinute - GridStartMinute) / 60

private const val MinBlockMinutes = 30

// 종일 칸 위쪽에 쌓을 수 있는 여러 날 막대의 줄 수.
// 그 아래 한 줄은 시각 없는 마감 자리다.
internal const val AllDayBarLanes = 2

/** 과목 색: 면 / 선 / 진한 글자 */
internal data class CoursePalette(
    val face: Color,
    val line: Color,
    val text: Color
)

// 과목 색.
// 앞의 여덟 가지는 색조가 서로 뚜렷이 달라 한 화면에서 잘 구별된다.
// Violet·Peach·Mint·Pink·Blue 는 Figma 의 과목 색이고, Lemon·Rose·Lime 은 같은 밝기와
// 채도로 맞춰 더한 색이다. 뒤의 Lavender·Slate 도 Figma 색이지만 Violet·Blue 와
// 비슷해서, 수업이 여덟 개를 넘을 때에만 쓴다.
internal val CoursePalettes = listOf(
    CoursePalette(Color(0xFFE7E4FA), Color(0xFFA69BE6), Color(0xFF6A5BC9)), // Violet
    CoursePalette(Color(0xFFFCF1E8), Color(0xFFEDB98A), Color(0xFFC27A3A)), // Peach
    CoursePalette(Color(0xFFE9F6EE), Color(0xFF8FCFA6), Color(0xFF3F9461)), // Mint
    CoursePalette(Color(0xFFFAECEC), Color(0xFFE8A5A5), Color(0xFFC25B5B)), // Pink
    CoursePalette(Color(0xFFE8EFFB), Color(0xFF9DB8EA), Color(0xFF4D76C2)), // Blue
    CoursePalette(Color(0xFFFBF6DC), Color(0xFFE3CF6E), Color(0xFF9A7F1C)), // Lemon
    CoursePalette(Color(0xFFFBE9F4), Color(0xFFE59CCB), Color(0xFFB8478F)), // Rose
    CoursePalette(Color(0xFFF0F6DE), Color(0xFFB5CF73), Color(0xFF6F8A26)), // Lime
    CoursePalette(Color(0xFFECEBFA), Color(0xFFA9A4E8), Color(0xFF6C63C7)), // Lavender
    CoursePalette(Color(0xFFEEF1FA), Color(0xFFA8B4DC), Color(0xFF5E6FA8))  // Slate
)

// 과목과 연결되지 않은 일정(개인 일정, Google 일정 등).
// 회색은 휴강과 헷갈려서, 과목 색에 없는 청록을 쓴다.
internal val EventPalette = CoursePalette(
    face = Color(0xFFE2F4F4),
    line = Color(0xFF86CBCD),
    text = Color(0xFF2C8A8F)
)

private fun customColorKey(title: String) = "custom:$title"

/**
 * 수업마다 색 순번을 정한다. 계약에 과목 색 필드가 없어서 화면에서 배정한다.
 *
 * 과목은 목록 순서대로 번호를 받고, 과목 없이 직접 등록한 수업은 그 뒤를 이어
 * 등록한 순서대로 받는다. 번호가 겹치지 않으므로 수업 수가 색 수를 넘기 전에는
 * 같은 색이 두 번 나오지 않는다. 같은 이름의 수업은 요일이 달라도 같은 색이다.
 *
 * @return 과목은 과목 ID, 직접 등록한 수업은 이름으로 만든 키 → 색 순번
 */
internal fun buildColorOrder(
    courses: List<Course>,
    entries: List<TimetableEntry>
): Map<String, Int> {
    val order = LinkedHashMap<String, Int>()

    courses.forEach { course ->
        order.getOrPut(course.id) { order.size }
    }
    entries
        .filter { it.courseId == null || it.courseId !in order }
        .forEach { entry ->
            order.getOrPut(customColorKey(entry.title)) { order.size }
        }

    return order
}

internal fun paletteFor(
    item: CalendarItem,
    colorOrder: Map<String, Int>
): CoursePalette {
    return when {
        item.courseId in colorOrder || item.kind == CalendarKind.CLASS ->
            classPalette(item.courseId, item.title, colorOrder)

        else -> EventPalette
    }
}

/**
 * 수업의 색. 아직 저장하지 않은 새 수업은 다음에 받을 순번의 색을 미리 보여 준다.
 */
internal fun classPalette(
    courseId: String?,
    title: String,
    colorOrder: Map<String, Int>
): CoursePalette {
    val index = courseId?.let { colorOrder[it] }
        ?: colorOrder[customColorKey(title)]
        ?: colorOrder.size

    return CoursePalettes[index % CoursePalettes.size]
}

/** 시간 칸에 그리는 블록 하나 */
internal data class TimedBlock(
    val item: CalendarItem,
    val isDeadline: Boolean,
    val startMinute: Int,
    val endMinute: Int,
    // 블록에 적는 시각: 마감은 마감 시각, 그 외는 시작 시각
    val labelTime: LocalTime,
    // 겹치는 블록끼리 칸을 나눌 때의 위치와 전체 칸 수
    val column: Int = 0,
    val columns: Int = 1
)

/** 종일 칸에 그리는 막대 하나 */
internal data class AllDayBlock(
    val item: CalendarItem,
    val isDeadline: Boolean,
    val startDay: Int,
    val endDay: Int,
    val lane: Int = 0
)

internal data class WeekLayout(
    // 요일별(월=0 … 일=6) 시간 블록
    val timed: List<List<TimedBlock>>,
    val allDay: List<AllDayBlock>,
    // 종일 칸에 다 못 넣은 항목 수 (요일별)
    val allDayOverflow: List<Int>,
    // 요일별 종일 항목 전체. 다 못 넣은 날을 눌러 펼칠 때 쓴다
    val allDayByDay: List<List<AllDayBlock>>
)

/**
 * @param deadlineMinutes 마감 블록 높이를 분으로 바꾼 값. 겹침을 판단할 때 쓴다.
 */
internal fun buildWeekLayout(
    items: List<CalendarItem>,
    weekStart: LocalDate,
    deadlineMinutes: Int
): WeekLayout {
    val timedByDay = List(7) { mutableListOf<TimedBlock>() }
    val allDayCandidates = mutableListOf<AllDayBlock>()

    for (item in items) {
        if (item.hidden) continue

        val startDay = ChronoUnit.DAYS
            .between(weekStart, item.startAt.date)
            .toInt()
        val endDate = item.endAt?.date ?: item.startAt.date
        val endDay = ChronoUnit.DAYS
            .between(weekStart, endDate)
            .toInt()
        val time = item.startAt.time
        val isDeadline = item.kind == CalendarKind.ASSIGNMENT

        when {
            // 시각이 있는 마감: 마감 시각에 아래 선이 오는 블록
            isDeadline && time != null -> {
                if (startDay !in 0..6) continue
                val due = time.toSecondOfDay() / 60
                timedByDay[startDay] += timedBlock(
                    item = item,
                    isDeadline = true,
                    start = due - deadlineMinutes,
                    end = due,
                    labelTime = time
                )
            }

            // 시각 없는 마감은 임의 시각을 만들지 않고 종일 칸에 둔다
            isDeadline -> {
                if (startDay !in 0..6) continue
                allDayCandidates += AllDayBlock(
                    item = item,
                    isDeadline = true,
                    startDay = startDay,
                    endDay = startDay
                )
            }

            // 시각 없는 일정, 여러 날에 걸친 일정
            time == null || endDay > startDay -> {
                if (endDay < 0 || startDay > 6) continue
                allDayCandidates += AllDayBlock(
                    item = item,
                    isDeadline = false,
                    startDay = startDay.coerceAtLeast(0),
                    endDay = endDay.coerceAtMost(6)
                )
            }

            else -> {
                if (startDay !in 0..6) continue
                val start = time.toSecondOfDay() / 60
                val end = item.endAt?.time
                    ?.let { it.toSecondOfDay() / 60 }
                    ?.takeIf { it > start }
                    ?: (start + 60)
                timedByDay[startDay] += timedBlock(
                    item = item,
                    isDeadline = false,
                    start = start,
                    end = end,
                    labelTime = time
                )
            }
        }
    }

    val (allDay, overflow) = assignLanes(allDayCandidates)

    return WeekLayout(
        timed = timedByDay.map { assignColumns(it) },
        allDay = allDay,
        allDayOverflow = overflow,
        allDayByDay = groupAllDayByDay(allDayCandidates)
    )
}

// 하루 범위 밖으로 나가는 블록은 가장자리에 붙여서 보이게 한다
private fun timedBlock(
    item: CalendarItem,
    isDeadline: Boolean,
    start: Int,
    end: Int,
    labelTime: LocalTime
): TimedBlock {
    val clampedStart = start.coerceIn(
        GridStartMinute,
        GridEndMinute - MinBlockMinutes
    )
    val clampedEnd = end.coerceIn(
        clampedStart + MinBlockMinutes,
        GridEndMinute
    )

    return TimedBlock(
        item = item,
        isDeadline = isDeadline,
        startMinute = clampedStart,
        endMinute = clampedEnd,
        labelTime = labelTime
    )
}

private fun TimedBlock.overlaps(other: TimedBlock): Boolean {
    return startMinute < other.endMinute &&
        other.startMinute < endMinute
}

/**
 * 시간이 겹치는 블록끼리 칸을 똑같이 나눈다.
 * 수업을 왼쪽, 마감을 오른쪽에 둔다.
 */
private fun assignColumns(blocks: List<TimedBlock>): List<TimedBlock> {
    val result = mutableListOf<TimedBlock>()
    val group = mutableListOf<TimedBlock>()
    var groupEnd = 0

    fun flush() {
        if (group.isEmpty()) return

        val columns = mutableListOf<MutableList<TimedBlock>>()
        val placed = group
            .sortedWith(
                compareBy<TimedBlock> { it.isDeadline }
                    .thenBy { it.startMinute }
                    .thenBy { it.endMinute }
            )
            .map { block ->
                var index = columns.indexOfFirst { column ->
                    column.none { it.overlaps(block) }
                }
                if (index == -1) {
                    columns += mutableListOf<TimedBlock>()
                    index = columns.lastIndex
                }
                columns[index] += block
                block to index
            }

        placed.forEach { (block, index) ->
            result += block.copy(
                column = index,
                columns = columns.size
            )
        }
        group.clear()
    }

    val sorted = blocks.sortedWith(
        compareBy<TimedBlock> { it.startMinute }.thenBy { it.endMinute }
    )

    for (block in sorted) {
        if (group.isNotEmpty() && block.startMinute >= groupEnd) {
            flush()
        }
        groupEnd = if (group.isEmpty()) {
            block.endMinute
        } else {
            maxOf(groupEnd, block.endMinute)
        }
        group += block
    }
    flush()

    return result
}

/**
 * 요일별 종일 항목 전체. 마감을 먼저(끝나지 않은 것부터), 여러 날 일정을 그 뒤에 둔다.
 * 여러 날 일정은 걸쳐 있는 모든 요일에 들어간다.
 */
private fun groupAllDayByDay(
    candidates: List<AllDayBlock>
): List<List<AllDayBlock>> = List(7) { day ->
    candidates
        .filter { day in it.startDay..it.endDay }
        .sortedWith(
            compareByDescending<AllDayBlock> { it.isDeadline }
                .thenBy { it.item.completed == true }
        )
}

/**
 * 종일 칸 배치.
 * 여러 날 일정은 위쪽 두 줄에 쌓고, 시각 없는 마감은 맨 아래 줄에 하루 하나씩 둔다.
 * 자리가 모자라 못 넣은 항목은 요일별 개수로 돌려준다.
 */
private fun assignLanes(
    candidates: List<AllDayBlock>
): Pair<List<AllDayBlock>, List<Int>> {
    val occupied = Array(AllDayBarLanes) { BooleanArray(7) }
    val overflow = IntArray(7)
    val placed = mutableListOf<AllDayBlock>()

    val bars = candidates
        .filterNot { it.isDeadline }
        .sortedWith(
            compareBy<AllDayBlock> { it.startDay }
                .thenByDescending { it.endDay - it.startDay }
        )

    for (bar in bars) {
        val days = bar.startDay..bar.endDay
        val lane = (0 until AllDayBarLanes).firstOrNull { lane ->
            days.none { occupied[lane][it] }
        }

        if (lane == null) {
            days.forEach { overflow[it]++ }
        } else {
            days.forEach { occupied[lane][it] = true }
            placed += bar.copy(lane = lane)
        }
    }

    // 같은 날 마감이 여럿이면 끝나지 않은 것을 먼저 보여 준다
    candidates
        .filter { it.isDeadline }
        .groupBy { it.startDay }
        .forEach { (day, deadlines) ->
            val ordered = deadlines.sortedBy { it.item.completed == true }
            placed += ordered.first()
            overflow[day] += ordered.size - 1
        }

    return placed to overflow.toList()
}
