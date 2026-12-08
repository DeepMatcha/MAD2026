package org.deepmatcha.mad.ui.tasks

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.Assignment
import org.deepmatcha.mad.contract.CalendarItemPatch
import org.deepmatcha.mad.contract.KstMoment
import org.deepmatcha.mad.contract.PatchField
import org.deepmatcha.mad.ui.analysis.ResourceAnalysisSection
import org.deepmatcha.mad.ui.calendar.EventAllDayToggle
import org.deepmatcha.mad.ui.google.GoogleExportAction
import org.deepmatcha.mad.ui.calendar.EventDateField
import org.deepmatcha.mad.ui.calendar.EventTimeButton
import org.deepmatcha.mad.ui.components.Button
import org.deepmatcha.mad.ui.components.DeadlineBadge
import org.deepmatcha.mad.ui.components.NoAppForLinkMessage
import org.deepmatcha.mad.ui.components.openExternalUrl
import org.deepmatcha.mad.ui.theme.MoaBlue
import org.deepmatcha.mad.ui.theme.MoaRed
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DetailBackground = Color(0xFFF3F5F6)
private val DetailSheetColor = Color(0xFFFAFAFC)
private val DetailText = Color(0xFF171923)
private val DetailGray = Color(0xFF9297A2)
private val SoftBlue = Color(0xFFEEF3FA)

@Composable
fun TaskDetailScreen(
    assignmentId: String,
    onBackClick: () -> Unit,
    onOpenAiReview: () -> Unit = {},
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

    var isHiding by remember(assignmentId) {
        mutableStateOf(false)
    }

    var menuExpanded by remember(assignmentId) {
        mutableStateOf(false)
    }

    var showEditDueDateDialog by remember(assignmentId) {
        mutableStateOf(false)
    }

    var errorMessage by remember(assignmentId) {
        mutableStateOf<String?>(null)
    }

    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    suspend fun reloadAssignment() {
        when (val result = dependencies.school.getAssignment(assignmentId)) {
            is ApiResult.Success -> {
                assignment = result.data
                when (val courseResult = dependencies.school.getCourse(result.data.courseId)) {
                    is ApiResult.Success -> courseName = courseResult.data.name
                    is ApiResult.Failure -> courseName = "No course info"
                }
            }
            is ApiResult.Failure -> {
                errorMessage = "Couldn't load the assignment."
            }
        }
    }

    // 과제 및 과목 정보 불러오기
    LaunchedEffect(assignmentId, dependencies) {
        isLoading = true
        errorMessage = null
        reloadAssignment()
        isLoading = false
    }

    fun hideAssignment() {
        if (isHiding) return
        scope.launch {
            isHiding = true
            when (dependencies.school.setSchoolItemHidden(assignmentId, true)) {
                is ApiResult.Success -> onBackClick()
                is ApiResult.Failure -> {
                    snackbarHostState.showSnackbar("Couldn't hide this assignment.")
                }
            }
            isHiding = false
        }
    }

    val currentAssignment = assignment

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = DetailBackground,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // 상단 뒤로 가기 / 과목명 / 마감 배지 / 메뉴
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 18.dp,
                        end = 14.dp,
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
                            .widthIn(max = 200.dp)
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

                if (currentAssignment != null) {
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            enabled = !isHiding
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "More options",
                                tint = DetailText
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            containerColor = Color.White
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Edit due date",
                                        color = DetailText,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    showEditDueDateDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Hide",
                                        color = DetailText,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                },
                                enabled = !isHiding,
                                onClick = {
                                    menuExpanded = false
                                    hideAssignment()
                                }
                            )
                        }
                    }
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
                        modifier = Modifier.padding(horizontal = 29.dp),
                        color = DetailText,
                        fontSize = 26.sp,
                        lineHeight = 34.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(Modifier.height(12.dp))

                    // 제출 마감 날짜 + Edit due date 액션
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 29.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = formatDueDate(currentAssignment.dueAt),
                            modifier = Modifier.weight(1f),
                            color = DetailGray,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )

                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(SoftBlue)
                                .clickable { showEditDueDateDialog = true }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = null,
                                tint = MoaBlue,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Edit due date",
                                color = MoaBlue,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    // 이용 가능 시각 (availableAt != null 일 때만 표시)
                    val availabilityLabel = remember(currentAssignment.availableAt) {
                        formatAssignmentAvailability(currentAssignment.availableAt)
                    }
                    if (availabilityLabel != null) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.padding(horizontal = 29.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Schedule,
                                contentDescription = null,
                                tint = DetailGray,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = availabilityLabel,
                                color = DetailGray,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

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
                                .verticalScroll(rememberScrollState())
                                .padding(
                                    start = 34.dp,
                                    end = 34.dp,
                                    top = 38.dp,
                                    bottom = 24.dp
                                )
                        ) {
                            Text(
                                text = currentAssignment.description
                                    ?.takeIf { it.isNotBlank() }
                                    ?: "No description provided.",
                                color = DetailText,
                                fontSize = 15.sp,
                                lineHeight = 24.sp
                            )

                            Spacer(Modifier.height(72.dp))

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

                            Spacer(Modifier.height(28.dp))

                            ResourceAnalysisSection(
                                resourceId = assignmentId,
                                dependencies = dependencies,
                                onOpenReviews = onOpenAiReview,
                            )

                            Spacer(Modifier.height(16.dp))

                            GoogleExportAction(
                                itemId = assignmentId,
                                dependencies = dependencies,
                            )
                        }

                        // 패널 하단에 고정되는 액션 버튼들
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

                            val eclassUrl = currentAssignment.source?.url
                                ?.trim()
                                ?.takeIf { it.isNotEmpty() }

                            if (eclassUrl != null) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 46.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(SoftBlue)
                                        .clickable {
                                            if (!openExternalUrl(context, eclassUrl)) {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(NoAppForLinkMessage)
                                                }
                                            }
                                        }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                        contentDescription = null,
                                        tint = MoaBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "Open in eClass",
                                        color = MoaBlue,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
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
                                        scope.launch {
                                            isSaving = true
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

    if (showEditDueDateDialog && currentAssignment != null) {
        EditAssignmentDueDateDialog(
            initialDueAt = currentAssignment.dueAt,
            onDismiss = { showEditDueDateDialog = false },
            onSave = { newDueAt ->
                when (
                    dependencies.calendar.updateCalendarItem(
                        itemId = assignmentId,
                        patch = CalendarItemPatch(
                            startAt = PatchField.Set(newDueAt)
                        )
                    )
                ) {
                    is ApiResult.Success -> {
                        reloadAssignment()
                        showEditDueDateDialog = false
                        null
                    }
                    is ApiResult.Failure -> "Couldn't update the due date."
                }
            }
        )
    }
}

@Composable
private fun EditAssignmentDueDateDialog(
    initialDueAt: KstMoment?,
    onDismiss: () -> Unit,
    onSave: suspend (KstMoment) -> String?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var date by remember {
        mutableStateOf(initialDueAt?.date ?: LocalDate.now(TaskKstZone))
    }
    var allDay by remember {
        mutableStateOf(initialDueAt?.time == null)
    }
    var time by remember {
        mutableStateOf(initialDueAt?.time ?: LocalTime.of(23, 59))
    }
    var saving by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    fun pickDate() {
        DatePickerDialog(
            context,
            { _, year, month, day ->
                date = LocalDate.of(year, month + 1, day)
                errorText = null
            },
            date.year,
            date.monthValue - 1,
            date.dayOfMonth
        ).show()
    }

    fun pickTime() {
        TimePickerDialog(
            context,
            { _, hour, minute ->
                time = LocalTime.of(hour, minute)
                errorText = null
            },
            time.hour,
            time.minute,
            true
        ).show()
    }

    Dialog(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Color.White)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Edit due date",
                    color = DetailText,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !saving, onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close",
                        tint = DetailGray,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            EventDateField(
                date = date,
                onClick = ::pickDate,
                label = "Due date"
            )

            EventAllDayToggle(
                allDay = allDay,
                onCheckedChange = { allDay = it },
                label = "All day (no specific time)"
            )

            if (!allDay) {
                EventTimeButton(
                    label = "Time",
                    time = time,
                    onClick = ::pickTime,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (errorText != null) {
                Text(
                    text = errorText.orEmpty(),
                    color = MoaRed,
                    fontSize = 12.sp
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFFF6F7FB))
                        .clickable(enabled = !saving, onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Cancel",
                        color = DetailText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MoaBlue)
                        .clickable(enabled = !saving) {
                            scope.launch {
                                saving = true
                                errorText = null
                                val moment = KstMoment(
                                    date = date,
                                    time = if (allDay) null else time
                                )
                                errorText = onSave(moment)
                                saving = false
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (saving) "Saving…" else "Save",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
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

    val time = dueAt.time?.format(
        DateTimeFormatter.ofPattern("HH:mm")
    ) ?: "Time TBD"

    return "$date $time"
}
