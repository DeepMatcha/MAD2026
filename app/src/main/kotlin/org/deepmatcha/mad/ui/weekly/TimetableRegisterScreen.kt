package org.deepmatcha.mad.ui.weekly

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.Course
import org.deepmatcha.mad.contract.MadDependencies
import org.deepmatcha.mad.contract.PatchField
import org.deepmatcha.mad.contract.TimetableEntry
import org.deepmatcha.mad.contract.TimetableEntryInput
import org.deepmatcha.mad.contract.TimetableEntryPatch
import org.deepmatcha.mad.ui.theme.MoaRed
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// 색과 치수는 Figma용 '시간표 등록' 화면 스크립트의 값 그대로다.
private val ScreenBackground = Color(0xFFFAF9FA)
private val SubText = Color(0xFF8A8A99)
private val BodyGray = Color(0xFF6B6B7B)
private val EmptyGray = Color(0xFFB0B0BC)
private val InputLine = Color(0xFFE6E6EC)
private val TrackGray = Color(0xFFE9E9EE)
private val SoftBlue = Color(0xFFEEF2FA)
private val GhostLine = Color(0xFFD5D5DE)
private val PreviewFace = Color(0xFFF3F1FB)
private val OnBlue = Color(0xFFF5F5F5)

private val KstZone = ZoneId.of("Asia/Seoul")
private val TimeFormat = DateTimeFormatter.ofPattern("HH:mm")
private val DayShort = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

private fun DayOfWeek.short() = DayShort[value - 1]

private fun TimetableEntry.slotLabel(): String {
    return "${dayOfWeek.short()} " +
        "${startTime.format(TimeFormat)}–${endTime.format(TimeFormat)}"
}

/**
 * 시간표 등록.
 * 과목 목록에서 과목마다 수업 요일과 시간을 넣고, 등록한 시간을 누르면 고치거나 지운다.
 *
 * @param initialEntryId 주어지면 그 수업의 수정 화면으로 바로 열고, 닫을 때 [onDone]을 부른다.
 */
@Composable
fun TimetableRegisterScreen(
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    initialEntryId: String? = null
) {
    val context = LocalContext.current
    val dependencies = remember(context.applicationContext) {
        (context.applicationContext as MadApplication).dependencies
    }

    val courses by remember(dependencies) {
        dependencies.school.observeCourses()
    }.collectAsState(initial = emptyList())

    val entries by remember(dependencies) {
        dependencies.timetable.observeTimetableEntries()
    }.collectAsState(initial = emptyList())

    val courseOrder = remember(courses, entries) {
        buildColorOrder(courses, entries)
    }

    // 입력 화면 상태: 열려 있는지, 그리고 무엇을 넣거나 고치는지
    var editorOpen by rememberSaveable {
        mutableStateOf(initialEntryId != null)
    }
    var editorEntryId by rememberSaveable { mutableStateOf(initialEntryId) }
    var editorCourseId by rememberSaveable { mutableStateOf<String?>(null) }
    var editorTitle by rememberSaveable { mutableStateOf("") }
    var lookupOpen by rememberSaveable { mutableStateOf(false) }
    var lookupCourseId by rememberSaveable { mutableStateOf<String?>(null) }
    var lookupTitle by rememberSaveable { mutableStateOf("") }
    var importMessage by rememberSaveable { mutableStateOf<String?>(null) }

    fun openEditor(entryId: String?, courseId: String?, title: String) {
        editorEntryId = entryId
        editorCourseId = courseId
        editorTitle = title
        editorOpen = true
    }

    fun closeEditor() {
        // 시간표에서 수업을 눌러 바로 들어온 경우에는 시간표로 돌아간다
        if (initialEntryId != null) onDone() else editorOpen = false
    }

    BackHandler(enabled = editorOpen) { closeEditor() }

    ProvideTextStyle(
        LocalTextStyle.current.copy(letterSpacing = 0.sp)
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(ScreenBackground)
        ) {
            if (editorOpen) {
                val entryId = editorEntryId
                val entry = entries.firstOrNull { it.id == entryId }

                // 고칠 수업은 목록을 다 읽은 뒤에 화면을 그린다
                if (entryId == null || entry != null) {
                    ClassTimeEditor(
                        dependencies = dependencies,
                        courses = courses,
                        courseOrder = courseOrder,
                        entry = entry,
                        initialCourseId = editorCourseId,
                        initialTitle = editorTitle,
                        onClose = { closeEditor() }
                    )
                }
            } else {
                CourseList(
                    courses = courses,
                    courseOrder = courseOrder,
                    entries = entries,
                        importMessage = importMessage,
                    onBack = onDone,
                    onAdd = { courseId, title ->
                        openEditor(null, courseId, title)
                    },
                    onEdit = { entry ->
                        openEditor(entry.id, entry.courseId, entry.title)
                        },
                        onLookup = { courseId, title ->
                            lookupCourseId = courseId
                            lookupTitle = title
                            lookupOpen = true
                    }
                )
            }
        }
    }

    if (lookupOpen) {
        CauTimetableDialog(
            timetable = dependencies.timetable,
            courseId = lookupCourseId,
            courseName = lookupTitle,
            onClose = { lookupOpen = false },
            onImported = { count ->
                importMessage = if (count == 0) "This section is already on your timetable."
                else "Added ${count} class meetings to your timetable."
                lookupOpen = false
            },
        )
    }
}

// ---------------------------------------------------------------
// 공통 조각
// ---------------------------------------------------------------

@Composable
private fun ScreenHeader(
    title: String,
    onBack: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 16.dp, top = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "Back",
                tint = WeeklyInk,
                modifier = Modifier.size(26.dp)
            )
        }

        Text(
            text = title,
            color = WeeklyInk,
            fontSize = 22.sp,
            lineHeight = 30.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

// 화면 아래의 큰 버튼 (높이 56dp, 알약 모양)
@Composable
private fun PrimaryButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(1000.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(shape)
            .background(
                if (enabled) WeeklyBlue else WeeklyBlue.copy(alpha = 0.4f)
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = OnBlue,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun ColorDot(color: Color) {
    Box(
        modifier = Modifier
            .size(10.dp)
            .clip(CircleShape)
            .background(color)
    )
}

// ---------------------------------------------------------------
// 화면 1: 과목 목록
// ---------------------------------------------------------------

// 과목 없이 직접 등록한 수업은 이름이 같은 것끼리 한 줄로 묶는다
private data class ClassRow(
    val key: String,
    val courseId: String?,
    val title: String,
    val entries: List<TimetableEntry>
)

@Composable
private fun CourseList(
    courses: List<Course>,
    courseOrder: Map<String, Int>,
    entries: List<TimetableEntry>,
    importMessage: String?,
    onBack: () -> Unit,
    onAdd: (courseId: String?, title: String) -> Unit,
    onEdit: (TimetableEntry) -> Unit,
    onLookup: (courseId: String?, title: String) -> Unit,
) {
    val slotOrder = compareBy<TimetableEntry> { it.dayOfWeek }
        .thenBy { it.startTime }

    val courseRows = courses.map { course ->
        ClassRow(
            key = "course-${course.id}",
            courseId = course.id,
            title = course.name,
            entries = entries
                .filter { it.courseId == course.id }
                .sortedWith(slotOrder)
        )
    }

    val customRows = entries
        .filter { entry -> courses.none { it.id == entry.courseId } }
        .groupBy { it.title }
        .map { (title, list) ->
            ClassRow(
                key = "custom-$title",
                courseId = null,
                title = title,
                entries = list.sortedWith(slotOrder)
            )
        }

    val registered = courseRows.count { it.entries.isNotEmpty() }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = "Set Up Timetable", onBack = onBack)

        Text(
            text = "Search this term’s CAU timetable or add class times manually.",
            modifier = Modifier.padding(
                start = 24.dp,
                end = 24.dp,
                top = 10.dp
            ),
            color = SubText,
            fontSize = 13.sp,
            lineHeight = 19.sp
        )
        TextButton(onClick = { onLookup(null, "") }, modifier = Modifier.padding(horizontal = 16.dp)) {
            Text("Search CAU timetable")
        }
        importMessage?.let {
            Text(it, modifier = Modifier.padding(horizontal = 24.dp), color = BodyGray, fontSize = 13.sp)
        }

        // 등록한 과목 수
        Column(
            modifier = Modifier.padding(
                start = 24.dp,
                end = 24.dp,
                top = 14.dp,
                bottom = 18.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = registered.toString(),
                    color = WeeklyBlue,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "/ ${courseRows.size} courses set up",
                    color = BodyGray,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(TrackGray)
            ) {
                val fraction = if (courseRows.isEmpty()) {
                    0f
                } else {
                    registered.toFloat() / courseRows.size
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(WeeklyBlue)
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                bottom = 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 키를 주지 않는다. 과목이 뒤늦게 채워질 때 목록이 아래로 밀려 보이지 않게
            items(items = courseRows + customRows) { row ->
                ClassRowCard(
                    row = row,
                    palette = classPalette(row.courseId, row.title, courseOrder),
                    onAdd = { onAdd(row.courseId, row.title) },
                    onEdit = onEdit,
                    onLookup = row.courseId?.let { id -> { onLookup(id, row.title) } },
                )
            }

            item {
                AddCustomRow(onClick = { onAdd(null, "") })
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 20.dp)
        ) {
            PrimaryButton(text = "Done", enabled = true, onClick = onBack)
        }
    }
}

@Composable
private fun ClassRowCard(
    row: ClassRow,
    palette: CoursePalette,
    onAdd: () -> Unit,
    onEdit: (TimetableEntry) -> Unit,
    onLookup: (() -> Unit)?,
) {
    val shape = RoundedCornerShape(18.dp)
    val hasTimes = row.entries.isNotEmpty()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 66.dp)
            .clip(shape)
            .background(Color.White)
            .border(1.dp, WeeklyLine, shape)
            .padding(start = 16.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ColorDot(palette.line)

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = row.title,
                color = WeeklyInk,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (hasTimes) {
                // 등록한 시간. 누르면 고치거나 지울 수 있다
                row.entries.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pair.forEach { entry ->
                            Text(
                                text = entry.slotLabel(),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(palette.face)
                                    .clickable { onEdit(entry) }
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                color = WeeklyInk,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = "No class times",
                    color = EmptyGray,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            if (onLookup != null) {
                TextButton(onClick = onLookup) { Text("Search by course name") }
            }
        }

        // 아직 시간이 없는 과목은 버튼을 진하게 해서 눈에 띄게 한다
        Text(
            text = "+ Add time",
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(if (hasTimes) SoftBlue else WeeklyBlue)
                .clickable(onClick = onAdd)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            color = if (hasTimes) WeeklyBlue else OnBlue,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun AddCustomRow(onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(shape)
            .drawBehind {
                val stroke = 1.dp.toPx()
                drawRoundRect(
                    color = GhostLine,
                    cornerRadius = CornerRadius(18.dp.toPx()),
                    style = Stroke(
                        width = stroke,
                        pathEffect = PathEffect.dashPathEffect(
                            floatArrayOf(4.dp.toPx(), 4.dp.toPx())
                        )
                    )
                )
            }
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.Add,
            contentDescription = null,
            tint = SubText,
            modifier = Modifier.size(16.dp)
        )

        Text(
            text = "Add a class not on the list",
            color = BodyGray,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

// ---------------------------------------------------------------
// 화면 2: 수업 시간 추가 · 수정
// ---------------------------------------------------------------

private data class TimeSlot(
    val day: DayOfWeek,
    val start: LocalTime,
    val end: LocalTime
)

@Composable
private fun ClassTimeEditor(
    dependencies: MadDependencies,
    courses: List<Course>,
    courseOrder: Map<String, Int>,
    entry: TimetableEntry?,
    initialCourseId: String?,
    initialTitle: String,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isEdit = entry != null

    var courseId by remember { mutableStateOf(entry?.courseId ?: initialCourseId) }
    var customTitle by remember { mutableStateOf(entry?.title ?: initialTitle) }
    var titleEdited by remember { mutableStateOf(false) }
    var location by remember { mutableStateOf(entry?.location.orEmpty()) }
    var validFrom by remember { mutableStateOf(entry?.validFrom) }
    var validUntil by remember { mutableStateOf(entry?.validUntil) }

    val slots = remember {
        mutableStateListOf(
            if (entry != null) {
                TimeSlot(entry.dayOfWeek, entry.startTime, entry.endTime)
            } else {
                TimeSlot(
                    day = LocalDate.now(KstZone).dayOfWeek,
                    start = LocalTime.of(9, 0),
                    end = LocalTime.of(10, 30)
                )
            }
        )
    }

    var courseMenuOpen by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val course = courses.firstOrNull { it.id == courseId }
    val title = customTitle.trim()
    val palette = classPalette(courseId, title, courseOrder)

    fun pickTime(initial: LocalTime, onPicked: (LocalTime) -> Unit) {
        if (saving) return
        TimePickerDialog(
            context,
            { _, hour, minute -> onPicked(LocalTime.of(hour, minute)) },
            initial.hour,
            initial.minute,
            true
        ).show()
    }

    fun pickDate(initial: LocalDate?, onPicked: (LocalDate) -> Unit) {
        if (saving) return
        val seed = initial ?: LocalDate.now(KstZone)

        DatePickerDialog(
            context,
            { _, year, month, day ->
                onPicked(LocalDate.of(year, month + 1, day))
            },
            seed.year,
            seed.monthValue - 1,
            seed.dayOfMonth
        ).show()
    }

    fun save() {
        if (saving) return
        val normalizedLocation = location.trim().ifEmpty { null }
        val startDate = validFrom
        val endDate = validUntil
        val selectedCourseId = courseId
        when {
            title.isBlank() -> {
                errorMessage = "Enter a class name."
                return
            }

            slots.any { it.end <= it.start } -> {
                errorMessage = "The end time must be later than the start time."
                return
            }

            startDate != null && endDate != null && endDate < startDate -> {
                errorMessage = "The end date must be on or after the start date."
                return
            }
        }

        saving = true
        errorMessage = null
        val submittedSlots = slots.toList()
        scope.launch {
            try {
                if (entry != null) {
                    val slot = submittedSlots.first()
                    val result = dependencies.timetable.updateTimetableEntry(
                        entry.id,
                        TimetableEntryPatch(
                            courseId = if (selectedCourseId == entry.courseId) PatchField.Unset else PatchField.Set(selectedCourseId),
                            title = if (!titleEdited || customTitle == entry.title) PatchField.Unset else PatchField.Set(title),
                            dayOfWeek = PatchField.Set(slot.day),
                            startTime = PatchField.Set(slot.start),
                            endTime = PatchField.Set(slot.end),
                            location = PatchField.Set(normalizedLocation),
                            validFrom = PatchField.Set(startDate),
                            validUntil = PatchField.Set(endDate)
                        )
                    )
                    if (result is ApiResult.Failure) {
                        errorMessage = "Couldn't save. Please try again."
                    } else {
                        onClose()
                    }
                } else {
                    val remaining = submittedSlots.filter { slot ->
                        dependencies.timetable.createTimetableEntry(
                            TimetableEntryInput(
                                courseId = selectedCourseId,
                                title = title,
                                dayOfWeek = slot.day,
                                startTime = slot.start,
                                endTime = slot.end,
                                location = normalizedLocation,
                                validFrom = startDate,
                                validUntil = endDate
                            )
                        ) is ApiResult.Failure
                    }
                    when (remaining.size) {
                        0 -> onClose()
                        submittedSlots.size -> errorMessage = "Couldn't save. Please try again."
                        else -> {
                            slots.clear()
                            slots.addAll(remaining)
                            errorMessage = "${submittedSlots.size - remaining.size} saved. Retry the remaining class times."
                        }
                    }
                }
            } finally {
                saving = false
            }
        }
    }

    fun delete() {
        if (saving) return
        val target = entry ?: return

        saving = true
        scope.launch {
            try {
                val result = dependencies.timetable.deleteTimetableEntry(target.id)
                if (result is ApiResult.Failure) {
                    errorMessage = "Couldn't delete. Please try again."
                } else {
                    onClose()
                }
            } finally {
                saving = false
            }
        }
    }

    BackHandler(enabled = saving) {}
    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = if (isEdit) "Edit Class Time" else "Add Class Time",
            onBack = { if (!saving) onClose() }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // 과목
            FieldGroup(label = "Course") {
                Box {
                    InputBox(onClick = { if (!saving) courseMenuOpen = true }) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ColorDot(palette.line)
                            Text(
                                text = course?.name ?: if (courseId == null) "Class not on the list" else "Linked course",
                                color = WeeklyInk,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowDown,
                            contentDescription = "Choose course",
                            tint = WeeklyInk,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = courseMenuOpen,
                        onDismissRequest = { courseMenuOpen = false },
                        containerColor = Color.White
                    ) {
                        courses.forEach { option ->
                            DropdownMenuItem(
                                text = { MenuText(option.name) },
                                leadingIcon = {
                                    ColorDot(
                                        classPalette(
                                            option.id,
                                            option.name,
                                            courseOrder
                                        ).line
                                    )
                                },
                                onClick = {
                                    courseId = option.id
                                    if (!isEdit && !titleEdited) customTitle = option.name
                                    courseMenuOpen = false
                                }
                            )
                        }

                        DropdownMenuItem(
                            text = { MenuText("Class not on the list") },
                            onClick = {
                                courseId = null
                                courseMenuOpen = false
                            }
                        )
                    }
                }
            }

            FieldGroup(label = "Class name") {
                InputBox(onClick = null) {
                    BasicTextField(
                        value = customTitle,
                        enabled = !saving,
                        onValueChange = {
                            titleEdited = true
                            customTitle = it
                            errorMessage = null
                        },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        textStyle = TextStyle(
                            color = WeeklyInk,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        decorationBox = { inner ->
                            Box {
                                if (customTitle.isEmpty()) {
                                    Text(
                                        text = "e.g. Team project meeting",
                                        color = EmptyGray,
                                        fontSize = 15.sp
                                    )
                                }
                                inner()
                            }
                        }
                    )
                }
            }

            // 요일과 시간. 새로 넣을 때는 여러 개를 한 번에 추가할 수 있다
            slots.forEachIndexed { index, slot ->
                if (slots.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Time ${index + 1}",
                            modifier = Modifier.weight(1f),
                            color = WeeklyInk,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Remove",
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = !saving) { slots.removeAt(index) }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            color = MoaRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                FieldGroup(label = "Day") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        DayOfWeek.entries.forEach { day ->
                            DayChip(
                                label = day.short(),
                                selected = slot.day == day,
                                onClick = { if (!saving) slots[index] = slot.copy(day = day) }
                            )
                        }
                    }
                }

                FieldGroup(label = "Time") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TimeBox(
                            label = "Start",
                            time = slot.start,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                pickTime(slot.start) {
                                    slots[index] = slot.copy(start = it)
                                    errorMessage = null
                                }
                            }
                        )
                        TimeBox(
                            label = "End",
                            time = slot.end,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                pickTime(slot.end) {
                                    slots[index] = slot.copy(end = it)
                                    errorMessage = null
                                }
                            }
                        )
                    }
                }
            }

            // 강의실 (선택)
            FieldGroup(label = "Room / Location (optional)") {
                InputBox(onClick = null) {
                    BasicTextField(
                        value = location,
                        enabled = !saving,
                        onValueChange = {
                            location = it
                            errorMessage = null
                        },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        textStyle = TextStyle(
                            color = WeeklyInk,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        decorationBox = { inner ->
                            Box {
                                if (location.isEmpty()) {
                                    Text(
                                        text = "e.g. Bldg 310, Room 405",
                                        color = EmptyGray,
                                        fontSize = 15.sp
                                    )
                                }
                                inner()
                            }
                        }
                    )
                    if (location.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable(enabled = !saving) { location = "" },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Clear location",
                                tint = SubText,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // 반복: 매주 반복하고, 원하면 시작일과 종료일을 정한다
            FieldGroup(label = "Repeat weekly") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RepeatDateBox(
                        label = "Starts",
                        date = validFrom,
                        emptyText = "Immediately",
                        modifier = Modifier.weight(1f),
                        onPick = {
                            pickDate(validFrom) { picked ->
                                validFrom = picked
                                errorMessage = null
                            }
                        },
                        onClear = {
                            validFrom = null
                            errorMessage = null
                        }
                    )
                    RepeatDateBox(
                        label = "Ends",
                        date = validUntil,
                        emptyText = "No end date",
                        modifier = Modifier.weight(1f),
                        onPick = {
                            pickDate(validUntil ?: validFrom) { picked ->
                                validUntil = picked
                                errorMessage = null
                            }
                        },
                        onClear = {
                            validUntil = null
                            errorMessage = null
                        }
                    )
                }
            }

            if (!isEdit) {
                Text(
                    text = "+ Add another day/time",
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !saving) { slots.add(slots.last()) }
                        .padding(vertical = 4.dp),
                    color = WeeklyBlue,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            // 미리보기
            val trimmedLocation = location.trim()
            val rangeNote = formatRepeatRange(validFrom, validUntil)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(PreviewFace)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Preview",
                    color = SubText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )

                slots.forEach { slot ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ColorDot(palette.line)
                        Text(
                            text = buildString {
                                append("Every ${slot.day.short()} ")
                                append("${slot.start.format(TimeFormat)}–${slot.end.format(TimeFormat)}")
                                if (trimmedLocation.isNotEmpty()) {
                                    append(" · $trimmedLocation")
                                }
                            },
                            color = WeeklyInk,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (rangeNote != null) {
                    Text(
                        text = rangeNote,
                        color = BodyGray,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            if (errorMessage != null) {
                Text(
                    text = errorMessage.orEmpty(),
                    color = MoaRed,
                    fontSize = 13.sp
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PrimaryButton(
                text = "Save",
                enabled = !saving,
                onClick = { save() }
            )

            if (isEdit) {
                Text(
                    text = "Delete this class time",
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !saving) { delete() }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    color = MoaRed,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun MenuText(text: String) {
    Text(
        text = text,
        color = WeeklyInk,
        fontSize = 14.sp
    )
}

@Composable
private fun FieldGroup(
    label: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            color = SubText,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
        content()
    }
}

// 흰 입력 상자 (높이 54dp, 모서리 16dp)
@Composable
private fun InputBox(
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    val shape = RoundedCornerShape(16.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(shape)
            .background(Color.White)
            .border(1.dp, InputLine, shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        content = content
    )
}

@Composable
private fun TimeBox(
    label: String,
    time: LocalTime,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    InputBox(onClick = onClick, modifier = modifier) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            color = SubText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = time.format(TimeFormat),
            color = WeeklyInk,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

// 요일 동그라미 (46dp)
@Composable
private fun DayChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .background(if (selected) WeeklyBlue else Color.White)
            .border(
                1.dp,
                if (selected) WeeklyBlue else InputLine,
                CircleShape
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) OnBlue else WeeklyInk,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

private fun LocalDate.shortLabel(): String {
    val monthName = month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH)
    return "$monthName $dayOfMonth, $year"
}

private fun formatRepeatRange(validFrom: LocalDate?, validUntil: LocalDate?): String? = when {
    validFrom != null && validUntil != null ->
        "${validFrom.shortLabel()} – ${validUntil.shortLabel()}"
    validFrom != null ->
        "From ${validFrom.shortLabel()}"
    validUntil != null ->
        "Until ${validUntil.shortLabel()}"
    else -> null
}

@Composable
private fun RepeatDateBox(
    label: String,
    date: LocalDate?,
    emptyText: String,
    onPick: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .height(54.dp)
            .clip(shape)
            .background(Color.White)
            .border(1.dp, InputLine, shape)
            .clickable(onClick = onPick)
            .padding(start = 14.dp, end = if (date != null) 6.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                color = SubText,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = date?.shortLabel() ?: emptyText,
                color = if (date != null) WeeklyInk else EmptyGray,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (date != null) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClear),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Clear $label date",
                    tint = SubText,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
