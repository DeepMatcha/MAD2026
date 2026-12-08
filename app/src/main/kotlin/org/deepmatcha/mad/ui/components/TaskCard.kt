// 과제 카드
package org.deepmatcha.mad.ui.components
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.deepmatcha.mad.ui.theme.MoaBlue
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class TaskUiModel(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val badge: String? = null,
    val completed: Boolean = false,
    val dueDate: LocalDate? = null,
    val dueTime: LocalTime? = null,
    val showDeadline: Boolean = false,
    val canComplete: Boolean = true,
    val canOpen: Boolean = true,
    val canEdit: Boolean = false
)

@Composable
fun TaskCard(
    date: LocalDate?,
    tasks: List<TaskUiModel>,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    onTaskClick: (String) -> Unit = {},
    onToggleCompleted: (String, Boolean) -> Unit = { _, _ -> },
    onEditClick: (String) -> Unit = {},
    headerTitle: String? = null,
    headerDateText: String? = null,
    showCount: Boolean = true,
    faded: Boolean = false
) {
    val shape = RoundedCornerShape(25.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            // 지난 기한 카드는 그림자 없이, 불투명한 연한 배경 사용
            .shadow(if (faded) 0.dp else 4.dp, shape)
            .clip(shape)
            .background(if (faded) Color(0xFFFCFCFD) else Color(0xFFF9FAFD))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    when {
                        faded -> Color(0xFFFCFCFD)
                        highlighted -> Color(0xFFE8F0FF)
                        else -> Color(0xFFF9FAFD)
                    }
                )
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                if (headerTitle != null) {
                    Text(
                        text = headerTitle,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (faded) Color(0xFFA8AFB9) else Color(0xFF171923),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = headerDateText ?: date?.format(
                        DateTimeFormatter.ofPattern(
                            "EEE, MMM d",
                            Locale.ENGLISH
                        )
                    ) ?: "No Dates",
                    fontSize = 14.sp,
                    fontWeight = if (headerTitle != null) {
                        FontWeight.Medium
                    } else {
                        FontWeight.Bold
                    },
                    color = if (faded) {
                        Color(0xFFB2B7C0)
                    } else if (headerTitle != null) {
                        Color(0xFF9297A2)
                    } else {
                        Color(0xFF171923)
                    }
                )
            }

            if (showCount) {
                Text(
                    text = if (tasks.size == 1) "1 task" else "${tasks.size} tasks",
                    fontSize = 11.sp,
                    color = if (faded) Color(0xFFB9BEC6) else Color(0xFF9297A2)
                )
            }
        }


        tasks.forEach { task ->
            TaskCardRow(
                task = task,
                faded = faded,
                onTaskClick = {
                    onTaskClick(task.id)
                },
                onToggleCompleted = { checked ->
                    onToggleCompleted(task.id, checked)
                },
                onEditClick = { onEditClick(task.id) }
            )
        }

        Spacer(Modifier.height(9.dp))
    }
}

@Composable
private fun TaskCardRow(
    task: TaskUiModel,
    faded: Boolean,
    onTaskClick: () -> Unit,
    onToggleCompleted: (Boolean) -> Unit,
    onEditClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // 글자, 배지, 체크 원만 흐리게: 카드 배경/그림자에는 alpha 미적용
            .alpha(if (faded) 0.52f else 1f)
            .clickable(
                enabled = task.canOpen,
                onClick = onTaskClick
            )
            .padding(
                horizontal = 14.dp,
                vertical = 8.dp
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .toggleable(
                    value = task.completed,
                    enabled = task.canComplete,
                    role = Role.Checkbox,
                    onValueChange = onToggleCompleted
                ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(25.dp)
                    .clip(CircleShape)
                    .background(
                        if (task.completed) MoaBlue
                        else Color.Transparent
                    )
                    .then(
                        if (!task.completed) {
                            Modifier.background(
                                Color.Transparent,
                                CircleShape
                            )
                        } else {
                            Modifier
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (task.completed) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(25.dp)
                            .background(
                                Color(0xFFB4B8BE),
                                CircleShape
                            )
                            .padding(2.dp)
                            .background(
                                Color(0xFFF9FAFD),
                                CircleShape
                            )
                    )
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = task.title,
                    modifier = Modifier.weight(1f, fill = false),
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF171923),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = if (task.completed) {
                        TextDecoration.LineThrough
                    } else {
                        TextDecoration.None
                    }
                )

                if (!task.badge.isNullOrBlank()) {
                    Text(
                        text = task.badge,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFFEEF3FA))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        color = MoaBlue,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }

            if (task.subtitle.isNotBlank()) {
                Text(
                    text = task.subtitle,
                    fontSize = 11.sp,
                    color = Color(0xFF9297A2),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (task.canEdit) {
            IconButton(
                onClick = onEditClick,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = "Edit note",
                    tint = Color(0xFF9297A2),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        if (task.showDeadline && task.dueDate != null) {
            DeadlineBadge(
                dueDate = task.dueDate,
                dueTime = task.dueTime
            )
        }
    }
}
