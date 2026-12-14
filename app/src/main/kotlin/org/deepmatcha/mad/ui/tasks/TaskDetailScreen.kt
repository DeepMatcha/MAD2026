
package org.deepmatcha.mad.ui.tasks

import org.deepmatcha.mad.backend.ai.visibleSchoolText
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.R
import org.deepmatcha.mad.SummaryActivity
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.Assignment
import org.deepmatcha.mad.contract.KstMoment
import org.deepmatcha.mad.ui.components.Button
import org.deepmatcha.mad.ui.components.DeadlineBadge
import org.deepmatcha.mad.ui.theme.MoaBlue
import org.deepmatcha.mad.ui.theme.MoaRed
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DetailBackground = Color(0xFFF3F5F6)
private val DetailSheetColor = Color(0xFFFAFAFC)
private val DetailText = Color(0xFF171923)
private val DetailGray = Color(0xFF59667B)

@Composable
fun TaskDetailScreen(
    assignmentId: String,
    onBackClick: () -> Unit,
    onCompleted: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val dependencies = remember(context) {
        (context.applicationContext as MadApplication).dependencies
    }

    var assignment by remember(assignmentId) {
        mutableStateOf<Assignment?>(null)
    }

    var courseName by remember(assignmentId) {
        mutableStateOf("Course")
    }

    var isLoading by remember(assignmentId) {
        mutableStateOf(true)
    }

    var isSaving by remember(assignmentId) {
        mutableStateOf(false)
    }

    var errorMessage by remember(assignmentId) {
        mutableStateOf<String?>(null)
    }

    val scope = rememberCoroutineScope()

    // 과제 및 과목 정보 불러오기
    LaunchedEffect(assignmentId, dependencies) {
        isLoading = true
        errorMessage = null

        when (
            val result = dependencies.school.getAssignment(assignmentId)
        ) {
            is ApiResult.Success -> {
                assignment = result.data

                when (
                    val courseResult = dependencies.school.getCourse(
                        result.data.courseId
                    )
                ) {
                    is ApiResult.Success -> {
                        courseName = courseResult.data.name
                    }

                    is ApiResult.Failure -> {
                        courseName = "No course info"
                    }
                }
            }

            is ApiResult.Failure -> {
                errorMessage = "Couldn't load the assignment."
            }
        }

        isLoading = false
    }

    val currentAssignment = assignment

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DetailBackground)
    ) {

        // 상단 뒤로 가기 / 과목명 / 마감 배지
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 18.dp,
                    end = 24.dp,
                    top = 18.dp,
                    bottom = 20.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onBackClick) {
                Icon(
                    imageVector = Icons.Default.ArrowBack,
                    contentDescription = "Back",
                    tint = DetailText,
                    modifier = Modifier.size(29.dp)
                )
            }

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = courseName,
                    modifier = Modifier
                        .widthIn(max = 220.dp)
                        .shadow(
                            elevation = 5.dp,
                            shape = RoundedCornerShape(100.dp)
                        )
                        .clip(RoundedCornerShape(100.dp))
                        .background(MoaBlue.copy(alpha = 0.88f))
                        .padding(
                            horizontal = 15.dp,
                            vertical = 10.dp
                        ),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            currentAssignment?.dueAt?.let { due ->
                DeadlineBadge(
                    dueDate = due.date,
                    dueTime = due.time
                )
            }
        }

        when {
            isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = MoaBlue)
                }
            }

            currentAssignment == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = errorMessage
                            ?: "Assignment not found.",
                        color = DetailGray
                    )
                }
            }

            else -> {

                // 상단 과제 제목
                Text(
                    text = currentAssignment.title,
                    modifier = Modifier.padding(
                        horizontal = 29.dp
                    ),
                    color = DetailText,
                    fontSize = 26.sp,
                    lineHeight = 34.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(Modifier.height(12.dp))

                // 제출 마감 날짜
                Text(
                    text = formatDueDate(
                        currentAssignment.dueAt
                    ),
                    modifier = Modifier.padding(
                        horizontal = 29.dp
                    ),
                    color = Color(0xFF315994),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Spacer(Modifier.height(32.dp))

                // 날짜 아래에서 시작하는 큰 Bottom Sheet
                val sheetShape = RoundedCornerShape(
                    topStart = 32.dp,
                    topEnd = 32.dp
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .shadow(
                            elevation = 12.dp,
                            shape = sheetShape,
                            clip = false
                        )
                        .clip(sheetShape)
                        .background(DetailSheetColor)
                ) {

                    // 과제 설명과 제출 정보
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(
                                rememberScrollState()
                            )
                            .padding(
                                start = 34.dp,
                                end = 34.dp,
                                top = 38.dp,
                                bottom = 24.dp
                            )
                    ) {

                        Text(
                            text = currentAssignment.description?.let(::visibleSchoolText)
                                ?.takeIf { it.isNotBlank() }
                                ?: "No description provided.",
                            color = DetailText,
                            fontSize = 15.sp,
                            lineHeight = 24.sp
                        )

                        TextButton(onClick = {
                            context.startActivity(SummaryActivity.intent(context, currentAssignment.id))
                        }) {
                            Text(stringResource(R.string.summary_title))
                        }

                        Spacer(Modifier.height(48.dp))

                        TaskInfoRow(
                            title = "Submission format",
                            value = currentAssignment.submissionFormat
                        )

                        Spacer(Modifier.height(32.dp))

                        TaskInfoRow(
                            title = "Submission method",
                            value = currentAssignment.submissionMethod
                        )

                        Spacer(Modifier.height(32.dp))

                        TaskInfoRow(
                            title = "Grading criteria",
                            value = currentAssignment.gradingCriteria
                        )
                    }

                    // 패널 하단에 고정되는 완료 버튼
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(
                                horizontal = 34.dp,
                                vertical = 22.dp
                            ),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {

                        if (errorMessage != null) {
                            Text(
                                text = errorMessage.orEmpty(),
                                color = MoaRed,
                                fontSize = 13.sp
                            )
                        }

                        // 기존 공통 Button 컴포넌트 사용
                        Button(
                            text = when {
                                currentAssignment.schoolCompleted ->
                                    "Submitted"

                                currentAssignment.userCompleted ->
                                    "Mark as not done"

                                else -> "Mark as done"
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !currentAssignment.schoolCompleted,
                            isLoading = isSaving,
                            onClick = {
                                if (!isSaving) {
                                    isSaving = true
                                    scope.launch {
                                        errorMessage = null

                                        try {
                                            val result = dependencies.school
                                                .setUserCompleted(
                                                    assignmentId,
                                                    !currentAssignment.userCompleted
                                                )

                                            when (result) {
                                                is ApiResult.Success -> {
                                                    assignment = result.data
                                                    if (result.data.userCompleted) onCompleted()
                                                }

                                                is ApiResult.Failure -> {
                                                    errorMessage =
                                                        "Couldn't update the completion status."
                                                }
                                            }
                                        } catch (e: Exception) {
                                            errorMessage =
                                                "Couldn't update the completion status."
                                        } finally {
                                            isSaving = false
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
}

// 제출 정보 한 줄
@Composable
private fun TaskInfoRow(
    title: String,
    value: String?
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {

        Icon(
            imageVector = Icons.Outlined.ContentPaste,
            contentDescription = null,
            tint = DetailText,
            modifier = Modifier.size(30.dp)
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                color = DetailText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = value?.takeIf { it.isNotBlank() }
                    ?: "Not specified.",
                color = DetailGray,
                fontSize = 14.sp,
                lineHeight = 21.sp
            )
        }
    }
}

// 마감 날짜 포맷
private fun formatDueDate(
    dueAt: KstMoment?
): String {
    if (dueAt == null) {
        return "No due date specified."
    }

    val date = dueAt.date.format(
        DateTimeFormatter.ofPattern(
            "EEE, MMM d, yyyy",
            Locale.ENGLISH
        )
    )

    val time = dueAt.time?.format(DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH))
    return if (time != null) "Due $date at $time KST" else "Due $date · Time TBD"
}
