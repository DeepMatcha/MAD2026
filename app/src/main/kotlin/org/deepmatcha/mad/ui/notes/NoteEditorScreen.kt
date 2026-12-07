package org.deepmatcha.mad.ui.notes

import android.app.TimePickerDialog
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.KstMoment
import org.deepmatcha.mad.contract.LocalNoteInput
import org.deepmatcha.mad.contract.NoteCourseSummary
import org.deepmatcha.mad.contract.NoteItem
import org.deepmatcha.mad.ui.components.Button
import org.deepmatcha.mad.ui.theme.MoaBlue
import org.deepmatcha.mad.ui.theme.MoaRed
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private val EditorText = Color(0xFF171923)
private val EditorGray = Color(0xFF9297A2)
private val EditorSurface = Color(0xFFF8F9FB)
private val FolderBlue = Color(0xFF26BED8)
private val TodayGray = Color(0xFFDDE0E5)
private val KstZone = ZoneId.of("Asia/Seoul")

@Composable
fun NoteEditorScreen(
    initialFolderId: String? = null,
    onBackClick: () -> Unit,
    onSaved: (NoteItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val dependencies = remember(context.applicationContext) {
        (context.applicationContext as MadApplication).dependencies
    }

    val folders by remember(dependencies) {
        dependencies.notes.observeNoteCourseSummaries()
    }.collectAsState(initial = emptyList())

    val today = remember { LocalDate.now(KstZone) }

    var title by rememberSaveable {
        mutableStateOf("")
    }

    var body by rememberSaveable {
        mutableStateOf("")
    }

    var selectedFolderId by rememberSaveable {
        mutableStateOf(initialFolderId)
    }

    var folderWasChanged by rememberSaveable {
        mutableStateOf(false)
    }

    var selectedDateEpochDay by rememberSaveable {
        mutableStateOf<Long?>(null)
    }

    var selectedTimeMinutes by rememberSaveable {
        mutableStateOf<Int?>(null)
    }

    var visibleMonthEpochDay by rememberSaveable {
        mutableLongStateOf(
            today.withDayOfMonth(1).toEpochDay()
        )
    }

    var isFolderExpanded by rememberSaveable {
        mutableStateOf(false)
    }

    var isDateExpanded by rememberSaveable {
        mutableStateOf(false)
    }

    var isSaving by remember {
        mutableStateOf(false)
    }

    var errorMessage by remember {
        mutableStateOf<String?>(null)
    }

    val scope = rememberCoroutineScope()

    // 전체 Notes에서 추가할 때는 첫 번째 과목을 기본 선택
    LaunchedEffect(folders, initialFolderId) {
        if (
            !folderWasChanged &&
            selectedFolderId == null &&
            initialFolderId == null
        ) {
            selectedFolderId = folders.firstOrNull()?.folderId
        }
    }

    val selectedFolder = folders.firstOrNull {
        it.folderId == selectedFolderId
    }

    val selectedDate = selectedDateEpochDay?.let {
        LocalDate.ofEpochDay(it)
    }

    val selectedTime = resolveEffectiveNoteTime(
        date = selectedDate,
        time = selectedTimeMinutes?.let { LocalTime.of(it / 60, it % 60) }
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.White)
    ) {
        // Title
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 15.dp,
                    end = 28.dp,
                    top = 25.dp,
                    bottom = 16.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBackClick) {
                Icon(
                    imageVector = Icons.Default.ArrowBack,
                    contentDescription = "Back",
                    tint = EditorText,
                    modifier = Modifier.size(27.dp)
                )
            }

            BasicTextField(
                value = title,
                onValueChange = { title = it },
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 3.dp),
                singleLine = true,
                textStyle = TextStyle(
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold,
                    color = EditorText
                ),
                decorationBox = { innerTextField ->
                    Box {
                        if (title.isEmpty()) {
                            Text(
                                text = "Title",
                                fontSize = 25.sp,
                                fontWeight = FontWeight.Bold,
                                color = EditorText
                            )
                        }
                        innerTextField()
                    }
                }
            )
        }

        // 펼침 메뉴와 본문 영역
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp)
        ) {

            // -------------------------
            // 과목 폴더 선택
            // -------------------------
            EditorFieldCard {
                Column(
                    modifier = Modifier.animateContentSize()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                isFolderExpanded = !isFolderExpanded
                                if (isFolderExpanded) {
                                    isDateExpanded = false
                                }
                            }
                            .padding(
                                horizontal = 16.dp,
                                vertical = 15.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Folder,
                            contentDescription = null,
                            tint = FolderBlue,
                            modifier = Modifier.size(27.dp)
                        )

                        Spacer(Modifier.width(11.dp))

                        Text(
                            text = selectedFolder?.displayName
                                ?: "Unsorted",
                            modifier = Modifier.weight(1f),
                            color = EditorGray,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Icon(
                            imageVector = if (isFolderExpanded) {
                                Icons.Default.KeyboardArrowUp
                            } else {
                                Icons.Default.KeyboardArrowDown
                            },
                            contentDescription = "Choose folder",
                            tint = EditorText
                        )
                    }

                    if (isFolderExpanded) {
                        Column(
                            modifier = Modifier
                                .heightIn(max = 210.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            FolderOption(
                                label = "Unsorted",
                                selected = selectedFolderId == null,
                                onClick = {
                                    selectedFolderId = null
                                    folderWasChanged = true
                                    isFolderExpanded = false
                                }
                            )

                            folders.forEach { folder ->
                                FolderOption(
                                    label = folder.displayName,
                                    selected =
                                        folder.folderId == selectedFolderId,
                                    onClick = {
                                        selectedFolderId = folder.folderId
                                        folderWasChanged = true
                                        isFolderExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(15.dp))

            // -------------------------
            // 날짜 선택
            // -------------------------
            EditorFieldCard {
                Column(
                    modifier = Modifier.animateContentSize()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                isDateExpanded = !isDateExpanded
                                if (isDateExpanded) {
                                    isFolderExpanded = false
                                }
                            }
                            .padding(
                                horizontal = 16.dp,
                                vertical = 15.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.DateRange,
                            contentDescription = null,
                            tint = Color(0xFF777777),
                            modifier = Modifier.size(25.dp)
                        )

                        Spacer(Modifier.width(12.dp))

                        Text(
                            text = formatNoteEditorDateTime(selectedDate, selectedTime),
                            modifier = Modifier.weight(1f),
                            color = EditorGray,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )

                        Icon(
                            imageVector = if (isDateExpanded) {
                                Icons.Default.KeyboardArrowUp
                            } else {
                                Icons.Default.KeyboardArrowDown
                            },
                            contentDescription = "Choose date",
                            tint = EditorText
                        )
                    }

                    if (isDateExpanded) {

                        // 날짜를 선택했을 때만 선택 해제 옵션 표시

                        if (selectedDate != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = 16.dp,
                                        vertical = 8.dp
                                    ),
                                horizontalArrangement = Arrangement.End
                            ) {
                                Row(
                                    modifier = Modifier
                                        .heightIn(min = 44.dp)
                                        .clip(RoundedCornerShape(100.dp))
                                        .background(MoaBlue.copy(alpha = 0.10f))
                                        .border(
                                            width = 1.dp,
                                            color = MoaBlue.copy(alpha = 0.30f),
                                            shape = RoundedCornerShape(100.dp)
                                        )
                                        .clickable {
                                            selectedDateEpochDay = null
                                            selectedTimeMinutes = null
                                            isDateExpanded = false
                                        }
                                        .padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "×",
                                        color = MoaBlue,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Medium
                                    )

                                    Text(
                                        text = "Clear date",
                                        color = MoaBlue,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }


                        NoteInlineCalendar(
                            visibleMonth = LocalDate.ofEpochDay(
                                visibleMonthEpochDay
                            ),
                            selectedDate = selectedDate,
                            onPreviousMonth = {
                                visibleMonthEpochDay =
                                    LocalDate.ofEpochDay(
                                        visibleMonthEpochDay
                                    )
                                        .minusMonths(1)
                                        .toEpochDay()
                            },
                            onNextMonth = {
                                visibleMonthEpochDay =
                                    LocalDate.ofEpochDay(
                                        visibleMonthEpochDay
                                    )
                                        .plusMonths(1)
                                        .toEpochDay()
                            },
                            onDateSelected = { date ->
                                selectedDateEpochDay = date.toEpochDay()
                                isDateExpanded = false
                            }
                        )
                    }
                }
            }

            if (selectedDate != null) {
                Spacer(Modifier.height(12.dp))

                EditorFieldCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val initial = selectedTime ?: LocalTime.of(14, 0)
                                TimePickerDialog(
                                    context,
                                    { _, hour, minute ->
                                        selectedTimeMinutes = hour * 60 + minute
                                    },
                                    initial.hour,
                                    initial.minute,
                                    true
                                ).show()
                            }
                            .padding(
                                horizontal = 16.dp,
                                vertical = 14.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = null,
                            tint = if (selectedTime != null) MoaBlue else Color(0xFF777777),
                            modifier = Modifier.size(23.dp)
                        )

                        Spacer(Modifier.width(12.dp))

                        Text(
                            text = selectedTime?.format(NoteTimeFormat) ?: "Add time",
                            modifier = Modifier.weight(1f),
                            color = if (selectedTime != null) EditorText else EditorGray,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )

                        if (selectedTime != null) {
                            Text(
                                text = "Clear",
                                color = EditorGray,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { selectedTimeMinutes = null }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(22.dp))

            // -------------------------
            // 메모 본문
            // -------------------------
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(255.dp)
                    .shadow(
                        elevation = 2.dp,
                        shape = RoundedCornerShape(14.dp)
                    )
                    .clip(RoundedCornerShape(14.dp))
                    .background(EditorSurface)
                    .padding(20.dp)
            ) {
                BasicTextField(
                    value = body,
                    onValueChange = { body = it },
                    modifier = Modifier.fillMaxSize(),
                    textStyle = TextStyle(
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                        color = EditorText
                    ),
                    decorationBox = { innerTextField ->
                        Box {
                            if (body.isEmpty()) {
                                Text(
                                    text = "Write your note here",
                                    fontSize = 13.sp,
                                    color = Color(0xFFB5B5B5)
                                )
                            }
                            innerTextField()
                        }
                    }
                )
            }

            Spacer(Modifier.height(20.dp))
        }

        // 오류 메시지
        if (errorMessage != null) {
            Text(
                text = errorMessage.orEmpty(),
                color = MoaRed,
                fontSize = 13.sp,
                modifier = Modifier.padding(
                    horizontal = 30.dp,
                    vertical = 8.dp
                )
            )
        }

        // 기존 공통 Glass Button
        Button(
            text = "Save",
            onClick = {
                when {
                    title.isBlank() -> {
                        errorMessage = "Enter a title."
                    }

                    selectedFolderId != null &&
                            selectedFolder == null -> {
                        errorMessage = "Loading folders…"
                    }

                    !isSaving -> {
                        scope.launch {
                            isSaving = true
                            errorMessage = null

                            try {
                                val input = LocalNoteInput(
                                    title = title.trim(),
                                    body = body.trim()
                                        .takeIf { it.isNotEmpty() },
                                    courseId = selectedFolder?.courseId,
                                    folderId = selectedFolder?.folderId,
                                    dateAt = selectedDate?.let {
                                        KstMoment(
                                            date = it,
                                            time = selectedTime
                                        )
                                    }
                                )

                                when (
                                    val result =
                                        dependencies.notes.createLocalNote(
                                            input
                                        )
                                ) {
                                    is ApiResult.Success -> {
                                        onSaved(result.data)
                                    }

                                    is ApiResult.Failure -> {
                                        errorMessage =
                                            "Couldn't save the note."
                                    }
                                }
                            } catch (e: Exception) {
                                errorMessage =
                                    "Couldn't save the note."
                            } finally {
                                isSaving = false
                            }
                        }
                    }
                }
            },
            isLoading = isSaving,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp)
        )

        // Floating BottomBar가 Save 버튼을 가리지 않게
        Spacer(Modifier.height(118.dp))
    }
}

// 공통 입력 박스
@Composable
private fun EditorFieldCard(
    content: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(3.dp, shape)
            .clip(shape)
            .background(Color.White)
    ) {
        content()
    }
}

// 폴더 드롭다운 항목
@Composable
private fun FolderOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(
                if (selected) Color(0xFFF5F7FC)
                else Color.White
            )
            .padding(
                horizontal = 17.dp,
                vertical = 12.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Folder,
            contentDescription = null,
            tint = FolderBlue,
            modifier = Modifier.size(25.dp)
        )

        Spacer(Modifier.width(13.dp))

        Text(
            text = label,
            color = if (selected) EditorText else EditorGray,
            fontSize = 14.sp,
            fontWeight = if (selected) {
                FontWeight.SemiBold
            } else {
                FontWeight.Medium
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// 펼쳐지는 날짜 달력
@Composable
private fun NoteInlineCalendar(
    visibleMonth: LocalDate,
    selectedDate: LocalDate?,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onDateSelected: (LocalDate) -> Unit
) {
    val firstDay = visibleMonth.withDayOfMonth(1)
    val lastDay = firstDay.plusMonths(1).minusDays(1)

    val gridStart = firstDay.with(
        TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY)
    )

    val dayCount = ChronoUnit.DAYS
        .between(gridStart, lastDay)
        .toInt() + 1

    val weekCount = (dayCount + 6) / 7

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = 14.dp,
                end = 14.dp,
                bottom = 15.dp
            )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = firstDay.format(
                    DateTimeFormatter.ofPattern(
                        "MMMM yyyy",
                        Locale.ENGLISH
                    )
                ),
                modifier = Modifier.weight(1f),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = EditorText
            )

            IconButton(
                onClick = onPreviousMonth,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowLeft,
                    contentDescription = "Previous month"
                )
            }

            IconButton(
                onClick = onNextMonth,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowRight,
                    contentDescription = "Next month"
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(Modifier.fillMaxWidth()) {
            listOf(
                "Su", "Mo", "Tu", "We",
                "Th", "Fr", "Sa"
            ).forEach { day ->
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = day,
                        color = EditorGray,
                        fontSize = 11.sp
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        repeat(weekCount) { week ->
            Row(
                modifier = Modifier.fillMaxWidth()
            ) {
                repeat(7) { day ->
                    val date = gridStart.plusDays(
                        (week * 7 + day).toLong()
                    )

                    val inCurrentMonth =
                        date.month == firstDay.month &&
                                date.year == firstDay.year

                    NoteDateCell(
                        date = if (inCurrentMonth) date else null,
                        selectedDate = selectedDate,
                        onDateSelected = onDateSelected,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun NoteDateCell(
    date: LocalDate?,
    selectedDate: LocalDate?,
    onDateSelected: (LocalDate) -> Unit,
    modifier: Modifier = Modifier
) {
    val selected = date != null && date == selectedDate
    val isToday = date != null &&
            date == LocalDate.now(KstZone)

    val backgroundColor = when {
        selected -> MoaBlue
        isToday -> TodayGray
        else -> Color.Transparent
    }

    Box(
        modifier = modifier.height(43.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(backgroundColor)
                .clickable(enabled = date != null) {
                    if (date != null) {
                        onDateSelected(date)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (date != null) {
                Text(
                    text = date.dayOfMonth.toString(),
                    color = if (selected) {
                        Color.White
                    } else {
                        EditorText
                    },
                    fontSize = 13.sp,
                    fontWeight = if (selected) {
                        FontWeight.SemiBold
                    } else {
                        FontWeight.Normal
                    }
                )
            }
        }
    }
}
