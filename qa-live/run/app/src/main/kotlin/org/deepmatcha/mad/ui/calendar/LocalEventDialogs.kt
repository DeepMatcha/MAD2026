package org.deepmatcha.mad.ui.calendar

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.CalendarItem
import org.deepmatcha.mad.contract.CalendarItemPatch
import org.deepmatcha.mad.contract.CalendarKind
import org.deepmatcha.mad.contract.KstMoment
import org.deepmatcha.mad.contract.LocalEventInput
import org.deepmatcha.mad.contract.MadDependencies
import org.deepmatcha.mad.contract.Origin
import org.deepmatcha.mad.contract.PatchField
import org.deepmatcha.mad.ui.theme.MoaBlue
import org.deepmatcha.mad.ui.theme.MoaRed
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val DialogInk = Color(0xFF1B1B2F)
private val DialogSub = Color(0xFF8A8A99)
private val DialogLine = Color(0xFFE6E6EC)
private val DialogBg = Color(0xFFF8F9FB)
private val SoftBlueBg = Color(0xFFEEF3FA)

private val EventDateFormat = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.ENGLISH)
private val EventTimeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
private val DefaultEventEndTime = LocalTime.of(15, 0)

private fun CalendarItem.originBadge(): String = when (origin) {
    Origin.USER -> "Personal"
    Origin.GOOGLE -> "Google Calendar"
    Origin.SCHOOL -> "School"
}

internal fun formatEventSubtitle(item: CalendarItem): String {
    val label = item.originBadge()
    val startTime = item.startAt.time ?: return label
    val endTime = item.endAt?.time
    val range = if (endTime != null) {
        "${startTime.format(EventTimeFormat)}–${endTime.format(EventTimeFormat)}"
    } else {
        startTime.format(EventTimeFormat)
    }
    return "$label · $range"
}

internal fun validateLocalEventInput(
    title: String,
    start: KstMoment,
    end: KstMoment?
): String? {
    if (title.isBlank()) return "Enter an event title."
    val startTime = start.time
    val endTime = end?.time
    return if (start.date == end?.date && startTime != null && endTime != null && endTime <= startTime) {
        "End time must be later than start time."
    } else {
        null
    }
}

internal fun localEventEnd(
    start: KstMoment,
    endTime: LocalTime?,
    existing: CalendarItem?
): KstMoment? {
    val previousEnd = existing?.endAt
    if (existing == null || previousEnd == null) {
        return endTime?.let { KstMoment(start.date, it) }
    }
    val days = ChronoUnit.DAYS.between(existing.startAt.date, previousEnd.date)
    val sameTimeMode = (start.time == null) == (existing.startAt.time == null)
    return if (days != 0L || endTime != null || sameTimeMode) {
        KstMoment(start.date.plusDays(days), endTime)
    } else {
        null
    }
}

private fun CalendarItem.timeSummary(): String {
    val startDate = startAt.date.format(EventDateFormat)
    val startTime = startAt.time
    val end = endAt
    val endTime = end?.time
    if (end != null && end.date != startAt.date) {
        val endDate = end.date.format(EventDateFormat)
        val startLabel = startTime?.let { "$startDate · ${it.format(EventTimeFormat)}" } ?: startDate
        val endLabel = endTime?.let { "$endDate · ${it.format(EventTimeFormat)}" } ?: endDate
        val range = "$startLabel – $endLabel"
        return if (startTime == null) "$range · All day" else range
    }
    return when {
        startTime == null -> "$startDate · All day"
        endTime != null -> "$startDate · ${startTime.format(EventTimeFormat)}–${endTime.format(EventTimeFormat)}"
        else -> "$startDate · ${startTime.format(EventTimeFormat)}"
    }
}

/**
 * Detail sheet/dialog for one-off personal events and imported (e.g. Google Calendar) events.
 * Personal events can be toggled, edited, or deleted; imported events are read-only.
 */
@Composable
fun CalendarEventDetailDialog(
    item: CalendarItem,
    dependencies: MadDependencies,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDeleted: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val isEditable = item.origin == Origin.USER && item.kind == CalendarKind.EVENT
    var completed by remember(item.id, item.completed) { mutableStateOf(item.completed == true) }
    var confirmingDelete by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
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
                    text = item.originBadge(),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(SoftBlueBg)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    color = MoaBlue,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !busy, onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close",
                        tint = DialogSub,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Text(
                text = item.title,
                color = DialogInk,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Schedule,
                        contentDescription = null,
                        tint = DialogSub,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = item.timeSummary(),
                        color = DialogInk,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                if (!item.location.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Place,
                            contentDescription = null,
                            tint = DialogSub,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = item.location.orEmpty(),
                            color = DialogInk,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            if (!item.description.isNullOrBlank()) {
                Text(
                    text = item.description.orEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(DialogBg)
                        .padding(12.dp),
                    color = DialogInk,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            }

            if (isEditable) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(DialogBg)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Mark as completed",
                        color = DialogInk,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Switch(
                        checked = completed,
                        enabled = !busy,
                        onCheckedChange = { next ->
                            busy = true
                            errorMessage = null
                            scope.launch {
                                try {
                                    val result = dependencies.calendar.updateCalendarItem(
                                        item.id,
                                        CalendarItemPatch(completed = PatchField.Set(next))
                                    )
                                    when (result) {
                                        is ApiResult.Success -> completed = next
                                        is ApiResult.Failure -> errorMessage = "Couldn't update status."
                                    }
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = MoaBlue
                        )
                    )
                }
            }

            if (errorMessage != null) {
                Text(
                    text = errorMessage.orEmpty(),
                    color = MoaRed,
                    fontSize = 12.sp
                )
            }

            if (isEditable) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFFFF4F4))
                            .clickable(enabled = !busy) { confirmingDelete = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Delete",
                            color = MoaRed,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MoaBlue)
                            .clickable(enabled = !busy, onClick = onEdit),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Edit",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { if (!busy) confirmingDelete = false },
            title = { Text("Delete event?") },
            text = { Text("This removes \"${item.title}\" from your schedule.") },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        errorMessage = null
                        scope.launch {
                            try {
                                val result = dependencies.calendar.deleteLocalEvent(item.id)
                                confirmingDelete = false
                                when (result) {
                                    is ApiResult.Success -> onDeleted()
                                    is ApiResult.Failure -> errorMessage = "Couldn't delete event."
                                }
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) {
                    Text("Delete", color = MoaRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { confirmingDelete = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

/**
 * Create or edit a one-off personal event ([CalendarKind.EVENT]).
 */
@Composable
fun LocalEventEditorDialog(
    initialDate: LocalDate,
    existingItem: CalendarItem?,
    dependencies: MadDependencies,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isEdit = existingItem != null

    var title by remember { mutableStateOf(existingItem?.title.orEmpty()) }
    var date by remember { mutableStateOf(existingItem?.startAt?.date ?: initialDate) }
    var allDay by remember { mutableStateOf(existingItem?.let { it.startAt.time == null } ?: false) }
    var startTime by remember { mutableStateOf(existingItem?.startAt?.time ?: LocalTime.of(14, 0)) }
    var endTime by remember {
        mutableStateOf(if (existingItem?.startAt?.time == null) DefaultEventEndTime else existingItem.endAt?.time)
    }
    var location by remember { mutableStateOf(existingItem?.location.orEmpty()) }
    var description by remember { mutableStateOf(existingItem?.description.orEmpty()) }
    var saving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun pickDate() {
        DatePickerDialog(
            context,
            { _, year, month, day ->
                date = LocalDate.of(year, month + 1, day)
                errorMessage = null
            },
            date.year,
            date.monthValue - 1,
            date.dayOfMonth
        ).show()
    }

    fun pickTime(initial: LocalTime, onPicked: (LocalTime) -> Unit) {
        TimePickerDialog(
            context,
            { _, hour, minute ->
                onPicked(LocalTime.of(hour, minute))
                errorMessage = null
            },
            initial.hour,
            initial.minute,
            true
        ).show()
    }

    fun save() {
        if (saving) return
        val startAt = KstMoment(date = date, time = if (allDay) null else startTime)
        val endAt = localEventEnd(startAt, if (allDay) null else endTime, existingItem)
        val validationError = validateLocalEventInput(title, startAt, endAt)
        if (validationError != null) {
            errorMessage = validationError
            return
        }

        val trimmedTitle = title.trim()
        val normalizedDesc = description.trim().ifEmpty { null }
        val normalizedLocation = location.trim().ifEmpty { null }

        saving = true
        errorMessage = null
        scope.launch {
            try {
                val result = if (existingItem != null) {
                    dependencies.calendar.updateCalendarItem(
                        existingItem.id,
                        CalendarItemPatch(
                            title = PatchField.Set(trimmedTitle),
                            description = PatchField.Set(normalizedDesc),
                            startAt = if (startAt == existingItem.startAt) PatchField.Unset else PatchField.Set(startAt),
                            endAt = if (endAt == existingItem.endAt) PatchField.Unset else PatchField.Set(endAt)
                        )
                    )
                } else {
                    dependencies.calendar.createLocalEvent(
                        LocalEventInput(
                            title = trimmedTitle,
                            description = normalizedDesc,
                            kind = CalendarKind.EVENT,
                            startAt = startAt,
                            endAt = endAt,
                            courseId = null,
                            classMode = null,
                            location = normalizedLocation
                        )
                    )
                }
                when (result) {
                    is ApiResult.Success -> onSaved()
                    is ApiResult.Failure -> errorMessage = "Couldn't save event. Please try again."
                }
            } finally {
                saving = false
            }
        }
    }

    Dialog(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Color.White)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (isEdit) "Edit Event" else "New Event",
                    color = DialogInk,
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
                        tint = DialogSub,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            EventField(label = "Title") {
                EventTextField(
                    value = title,
                    onValueChange = {
                        title = it
                        errorMessage = null
                    },
                    placeholder = "e.g. Study group meeting",
                    enabled = !saving
                )
            }

            EventField(label = "Date") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(DialogBg)
                        .border(1.dp, DialogLine, RoundedCornerShape(14.dp))
                        .clickable(enabled = !saving, onClick = ::pickDate)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CalendarToday,
                        contentDescription = null,
                        tint = MoaBlue,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = date.format(EventDateFormat),
                        color = DialogInk,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "All day",
                    color = DialogInk,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                Switch(
                    checked = allDay,
                    enabled = !saving,
                    onCheckedChange = { allDay = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = MoaBlue
                    )
                )
            }

            if (!allDay) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EventTimeButton(
                        label = "Start",
                        time = startTime,
                        enabled = !saving,
                        modifier = Modifier.weight(1f),
                        onClick = { pickTime(startTime) { startTime = it } }
                    )
                    EventTimeButton(
                        label = "End",
                        time = endTime,
                        enabled = !saving,
                        modifier = Modifier.weight(1f),
                        onClick = { pickTime(endTime ?: DefaultEventEndTime) { endTime = it } }
                    )
                }
            }

            // Location is supported on creation by LocalEventInput (CalendarItemPatch has no location field).
            if (!isEdit) {
                EventField(label = "Location (optional)") {
                    EventTextField(
                        value = location,
                        onValueChange = { location = it },
                        placeholder = "e.g. Library 3F",
                        enabled = !saving
                    )
                }
            }

            EventField(label = "Notes (optional)") {
                EventTextField(
                    value = description,
                    onValueChange = { description = it },
                    placeholder = "Add details…",
                    enabled = !saving,
                    singleLine = false
                )
            }

            if (errorMessage != null) {
                Text(
                    text = errorMessage.orEmpty(),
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
                        .background(DialogBg)
                        .clickable(enabled = !saving, onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Cancel",
                        color = DialogInk,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (!saving) MoaBlue else MoaBlue.copy(alpha = 0.45f))
                        .clickable(enabled = !saving, onClick = ::save),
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

@Composable
private fun EventField(
    label: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            color = DialogSub,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
        content()
    }
}

@Composable
private fun EventTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    enabled: Boolean,
    singleLine: Boolean = true
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = if (singleLine) 48.dp else 76.dp)
            .clip(shape)
            .background(DialogBg)
            .border(1.dp, DialogLine, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            singleLine = singleLine,
            textStyle = TextStyle(
                color = DialogInk,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            ),
            decorationBox = { inner ->
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        color = Color(0xFFB0B0BC),
                        fontSize = 14.sp
                    )
                }
                inner()
            }
        )
    }
}

@Composable
private fun EventTimeButton(
    label: String,
    time: LocalTime?,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(shape)
            .background(DialogBg)
            .border(1.dp, DialogLine, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = DialogSub, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Text(
            text = time?.format(EventTimeFormat) ?: "Not set",
            color = DialogInk,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
