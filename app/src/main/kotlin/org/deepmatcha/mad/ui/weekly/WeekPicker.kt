package org.deepmatcha.mad.ui.weekly

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

private val PickerDayLabels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private val SaturdayColor = Color(0xFF4D76C2)
private val SundayColor = Color(0xFFC25B5B)

/**
 * 월 달력에서 주를 고르는 패널.
 * 시간표와 같이 월요일부터 시작하고, 한 줄(한 주)을 통째로 누른다.
 *
 * @param selectedWeekStart 지금 시간표가 보여 주는 주의 월요일
 */
@Composable
internal fun WeekPicker(
    selectedWeekStart: LocalDate,
    today: LocalDate,
    onWeekSelected: (LocalDate) -> Unit,
    modifier: Modifier = Modifier
) {
    // 처음에는 보고 있는 주가 속한 달을 연다
    var visibleMonth by remember {
        mutableStateOf(selectedWeekStart.plusDays(3).withDayOfMonth(1))
    }

    val firstWeekStart = visibleMonth.with(
        TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)
    )
    val lastDay = visibleMonth.plusMonths(1).minusDays(1)
    val weeks = generateSequence(firstWeekStart) { it.plusWeeks(1) }
        .takeWhile { !it.isAfter(lastDay) }
        .toList()

    val shape = RoundedCornerShape(18.dp)

    Column(
        modifier = modifier
            .width(300.dp)
            .shadow(elevation = 10.dp, shape = shape)
            .clip(shape)
            .background(Color.White)
            .border(1.dp, WeeklyLine, shape)
            .padding(horizontal = 10.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${visibleMonth.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)} ${visibleMonth.year}",
                modifier = Modifier.weight(1f),
                color = WeeklyInk,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )

            MonthArrow(
                icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                description = "Previous month",
                onClick = { visibleMonth = visibleMonth.minusMonths(1) }
            )
            MonthArrow(
                icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                description = "Next month",
                onClick = { visibleMonth = visibleMonth.plusMonths(1) }
            )
        }

        Spacer(Modifier.height(6.dp))

        Row(modifier = Modifier.fillMaxWidth()) {
            PickerDayLabels.forEachIndexed { index, label ->
                Text(
                    text = label,
                    modifier = Modifier.weight(1f),
                    color = when (index) {
                        5 -> SaturdayColor
                        6 -> SundayColor
                        else -> WeeklyMute
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(Modifier.height(4.dp))

        weeks.forEach { weekStart ->
            val selected = weekStart == selectedWeekStart

            // 한 주를 통째로 누른다. 보고 있는 주는 옅은 파란 띠로 표시
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 1.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .background(
                        if (selected) {
                            WeeklyBlue.copy(alpha = 0.12f)
                        } else {
                            Color.Transparent
                        }
                    )
                    .clickable { onWeekSelected(weekStart) },
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(7) { offset ->
                    val date = weekStart.plusDays(offset.toLong())
                    val inMonth = date.month == visibleMonth.month
                    val isToday = date == today

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isToday) WeeklyBlue else Color.Transparent
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = date.dayOfMonth.toString(),
                                color = when {
                                    isToday -> Color.White
                                    inMonth -> WeeklyInk
                                    else -> WeeklyMute.copy(alpha = 0.6f)
                                },
                                fontSize = 13.sp,
                                fontWeight = if (isToday || selected) {
                                    FontWeight.SemiBold
                                } else {
                                    FontWeight.Normal
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthArrow(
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
            modifier = Modifier.size(18.dp)
        )
    }
}
