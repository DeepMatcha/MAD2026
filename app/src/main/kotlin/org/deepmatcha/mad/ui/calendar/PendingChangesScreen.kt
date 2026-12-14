package org.deepmatcha.mad.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EventRepeat
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.CalendarItem
import org.deepmatcha.mad.contract.PendingChange
import org.deepmatcha.mad.ui.theme.MoaBlue
import org.deepmatcha.mad.ui.theme.MoaRed
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ScreenBg = Color(0xFFF8F9FB)
private val Ink = Color(0xFF1B1B2F)
private val SubText = Color(0xFF59667B)
private val CardBorder = Color(0xFFE6E6EC)
private val SoftBlue = Color(0xFFEEF3FA)
private val SoftAmber = Color(0xFFFFF6E5)
private val AmberBorder = Color(0xFFF5D89A)
private val AmberInk = Color(0xFF9A5B13)

private val DateOnlyFormat = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)
private val DateTimeFormat = DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm", Locale.ENGLISH)

internal fun pendingFieldLabel(field: String): String = when (field) {
    "dueAt" -> "Due date"
    "availableAt" -> "Available from"
    "startAt" -> "Date"
    else -> field
}

internal fun formatPendingDateValue(raw: String?): String {
    if (raw.isNullOrBlank()) return "Not set"
    val trimmed = raw.trim()
    runCatching { LocalDateTime.parse(trimmed) }.getOrNull()?.let {
        return it.format(DateTimeFormat)
    }
    runCatching { LocalDate.parse(trimmed) }.getOrNull()?.let {
        return it.format(DateOnlyFormat)
    }
    return trimmed
}

internal enum class PendingChangesContent { LOADING, EMPTY, LIST }

/** A `null` list means the first snapshot has not arrived yet, which is not the same as "nothing pending". */
internal fun pendingChangesContent(changes: List<PendingChange>?): PendingChangesContent = when {
    changes == null -> PendingChangesContent.LOADING
    changes.isEmpty() -> PendingChangesContent.EMPTY
    else -> PendingChangesContent.LIST
}

internal data class PendingResolution(val changeId: String, val approve: Boolean)

internal fun pendingActionLabel(
    changeId: String,
    approve: Boolean,
    inFlight: PendingResolution?
): String = when {
    inFlight == PendingResolution(changeId, approve) -> "Saving…"
    approve -> "Apply new date"
    else -> "Keep current"
}

/**
 * Compact banner shown on Home / Weekly whenever school date changes await approval.
 */
@Composable
fun PendingChangesBanner(
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (count <= 0) return
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(SoftAmber)
            .border(1.dp, AmberBorder, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.EventRepeat,
            contentDescription = null,
            tint = AmberInk,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = if (count == 1) {
                "1 eClass date change to review"
            } else {
                "$count eClass date changes to review"
            },
            modifier = Modifier.weight(1f),
            color = AmberInk,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "Review",
            color = AmberInk,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/**
 * Compares the current and updated school dates side by side so the student can
 * approve or reject each date change from [org.deepmatcha.mad.contract.CalendarRepository].
 */
@Composable
fun PendingChangesScreen(
    onBack: () -> Unit,
    onOpenAssignment: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val app = LocalContext.current.applicationContext as MadApplication
    val dependencies = app.dependencies
    val demo by app.inDemo.collectAsState()
    val scope = rememberCoroutineScope()

    val pendingChanges by remember(dependencies) {
        dependencies.calendar.observePendingChanges()
    }.collectAsState<List<PendingChange>, List<PendingChange>?>(initial = null)

    val assignments by remember(dependencies) {
        dependencies.school.observeAssignments(includeCompleted = true, includeHidden = true)
    }.collectAsState(initial = emptyList())

    val courses by remember(dependencies) {
        dependencies.school.observeCourses()
    }.collectAsState(initial = emptyList())

    val assignmentById = remember(assignments) { assignments.associateBy { it.id } }
    val courseNameById = remember(courses) { courses.associate { it.id to it.name } }

    var inFlight by remember { mutableStateOf<PendingResolution?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var lastDueItemId by remember(dependencies) { mutableStateOf<String?>(null) }

    fun resolve(change: PendingChange, approve: Boolean) {
        if (inFlight != null) return
        inFlight = PendingResolution(change.id, approve)
        errorMessage = null
        scope.launch {
            try {
                val result = dependencies.calendar.resolvePendingChange(
                    changeId = change.id,
                    approve = approve
                )
                if (result is ApiResult.Failure) {
                    errorMessage = "Couldn't update that date change. Please try again."
                } else {
                    lastDueItemId = change.itemId.takeIf { change.field == "dueAt" }
                }
            } finally {
                inFlight = null
            }
        }
    }

    ProvideTextStyle(LocalTextStyle.current.copy(letterSpacing = 0.sp)) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(ScreenBg)
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "Back",
                        tint = Ink,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Date Changes",
                        color = Ink,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (demo) "Sample eClass data · You decide which dates to keep."
                            else "Review updated dates from eClass before applying them.",
                        color = SubText,
                        fontSize = 12.sp
                    )
                }
            }

            if (errorMessage != null) {
                Text(
                    text = errorMessage.orEmpty(),
                    color = MoaRed,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }

            val changes = pendingChanges.orEmpty()
            when (pendingChangesContent(pendingChanges)) {
                PendingChangesContent.LOADING -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(color = MoaBlue)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Checking for date changes…",
                        color = SubText,
                        fontSize = 13.sp
                    )
                }

                PendingChangesContent.EMPTY -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = MoaBlue,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    // Read the saved date from the assignment stream, not the proposed date.
                    val resolved = assignmentById[lastDueItemId]
                    if (resolved != null) {
                        val due = resolved.dueAt
                        val date = due?.let { it.date.format(DateOnlyFormat) + (it.time?.let { time -> " $time" } ?: "") }
                        Text("Deadline reviewed", fontWeight = FontWeight.Bold, color = Ink, fontSize = 22.sp)
                        Spacer(Modifier.height(10.dp))
                        Text(resolved.title, fontWeight = FontWeight.SemiBold, color = Ink, fontSize = 17.sp)
                        Text("Due date · ${date ?: "Not set"}", color = SubText, fontSize = 16.sp)
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = {
                            onBack()
                            onOpenAssignment(resolved.id)
                        }) { Text("View assignment") }
                    } else {
                        Text("All caught up", color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text("There are no pending school date changes to review.", color = SubText, fontSize = 13.sp)
                    }
                }

                PendingChangesContent.LIST -> LazyColumn(
                    modifier = Modifier.align(Alignment.CenterHorizontally).widthIn(max = 780.dp).fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
                ) {
                    items(changes, key = { it.id }) { change ->
                        val assignment = assignmentById[change.itemId]
                        val calendarItem by produceState<CalendarItem?>(null, dependencies, change.itemId, assignment?.id) {
                            value = if (assignment == null) {
                                when (val result = dependencies.calendar.getCalendarItem(change.itemId)) {
                                    is ApiResult.Success -> result.data
                                    is ApiResult.Failure -> null
                                }
                            } else {
                                null
                            }
                        }
                        val courseId = assignment?.courseId ?: calendarItem?.courseId
                        val courseName = courseNameById[courseId]

                        PendingChangeCard(
                            title = assignment?.title ?: calendarItem?.title ?: "School item",
                            subtitle = courseName,
                            fieldLabel = pendingFieldLabel(change.field),
                            oldLabel = formatPendingDateValue(change.oldValue),
                            newLabel = formatPendingDateValue(change.newValue),
                            rejectLabel = pendingActionLabel(change.id, approve = false, inFlight),
                            approveLabel = pendingActionLabel(change.id, approve = true, inFlight),
                            enabled = inFlight == null,
                            onOpenItem = assignment?.let { { onOpenAssignment(it.id) } },
                            onReject = { resolve(change, approve = false) },
                            onApprove = { resolve(change, approve = true) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingChangeCard(
    title: String,
    subtitle: String?,
    fieldLabel: String,
    oldLabel: String,
    newLabel: String,
    rejectLabel: String,
    approveLabel: String,
    enabled: Boolean,
    onOpenItem: (() -> Unit)?,
    onReject: () -> Unit,
    onApprove: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White)
            .border(1.dp, CardBorder, shape)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (onOpenItem != null) {
                        Modifier.clickable(onClick = onOpenItem)
                    } else {
                        Modifier
                    }
                ),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    color = Ink,
                    fontSize = 20.sp,
                    lineHeight = 25.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = SubText,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = fieldLabel,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(SoftBlue)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                color = MoaBlue,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        // Old vs New date comparison box
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(ScreenBg)
                .padding(horizontal = 14.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Current", color = SubText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(
                    text = oldLabel,
                    color = SubText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    textDecoration = TextDecoration.LineThrough
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = "changed to",
                tint = MoaBlue,
                modifier = Modifier.size(16.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text("New", color = MoaBlue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = newLabel,
                    color = Ink,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(ScreenBg)
                    .border(1.dp, CardBorder, RoundedCornerShape(12.dp))
                    .clickable(enabled = enabled, onClick = onReject),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = rejectLabel,
                    color = Ink,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (enabled) MoaBlue else MoaBlue.copy(alpha = 0.45f))
                    .clickable(enabled = enabled, onClick = onApprove),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = approveLabel,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
