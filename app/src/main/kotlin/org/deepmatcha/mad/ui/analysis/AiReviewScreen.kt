package org.deepmatcha.mad.ui.analysis

import android.app.DatePickerDialog
import android.app.TimePickerDialog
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import org.deepmatcha.mad.contract.ExtractedItemPatch
import org.deepmatcha.mad.contract.KstMoment
import org.deepmatcha.mad.contract.ManualReviewDecision
import org.deepmatcha.mad.contract.PatchField
import org.deepmatcha.mad.contract.ReviewAction
import org.deepmatcha.mad.contract.ReviewItem
import org.deepmatcha.mad.contract.ReviewStatus
import org.deepmatcha.mad.ui.calendar.EventAllDayToggle
import org.deepmatcha.mad.ui.calendar.EventDateField
import org.deepmatcha.mad.ui.calendar.EventTimeButton
import org.deepmatcha.mad.ui.theme.MoaBlue
import org.deepmatcha.mad.ui.theme.MoaRed
import java.time.LocalDate
import java.time.LocalTime

private val ReviewBg = Color(0xFFF8F9FB)
private val ReviewInk = Color(0xFF171923)
private val ReviewSub = Color(0xFF8A8A99)
private val ReviewBorder = Color(0xFFE6E6EC)
private val SoftBlue = Color(0xFFEEF3FA)
private val SoftAmber = Color(0xFFFFF6E5)
private val AmberBorder = Color(0xFFF5D89A)
private val AmberInk = Color(0xFF9A5B13)

/**
 * Compact banner shown on Home whenever AI analysis results await manual review.
 */
@Composable
fun AiReviewBanner(
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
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
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.AutoAwesome,
            contentDescription = null,
            tint = AmberInk,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = aiReviewBannerText(count),
            modifier = Modifier.weight(1f),
            color = AmberInk,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "Review",
            color = AmberInk,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun AiReviewScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val dependencies = remember(context.applicationContext) {
        (context.applicationContext as MadApplication).dependencies
    }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val reviews by remember(dependencies) {
        dependencies.analysis.observeManualReviews(ReviewStatus.OPEN)
    }.collectAsState(initial = emptyList())

    val resourceTitles = remember { mutableStateMapOf<String, String>() }
    var busyReviewId by remember { mutableStateOf<String?>(null) }
    var editingReview by remember { mutableStateOf<ReviewItem?>(null) }

    LaunchedEffect(reviews) {
        reviews.forEach { review ->
            if (review.resourceId !in resourceTitles) {
                when (val result = dependencies.school.getResource(review.resourceId)) {
                    is ApiResult.Success -> resourceTitles[review.resourceId] = result.data.title
                    is ApiResult.Failure -> resourceTitles[review.resourceId] = review.resourceId
                }
            }
        }
    }

    fun resolve(reviewId: String, decision: ManualReviewDecision) {
        if (busyReviewId != null) return
        scope.launch {
            busyReviewId = reviewId
            when (val result = dependencies.analysis.resolveManualReview(reviewId, decision)) {
                is ApiResult.Success -> Unit
                is ApiResult.Failure -> {
                    snackbarHostState.showSnackbar(analysisErrorMessage(result.code))
                }
            }
            busyReviewId = null
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = ReviewBg,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "Back",
                        tint = ReviewInk,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Text(
                    text = "AI Review",
                    color = ReviewInk,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            if (reviews.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = MoaBlue,
                        modifier = Modifier.size(42.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "All caught up",
                        color = ReviewInk,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "No AI results waiting for review.",
                        color = ReviewSub,
                        fontSize = 13.sp,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(reviews, key = { it.id }) { review ->
                        ReviewItemCard(
                            review = review,
                            sourceTitle = resourceTitles[review.resourceId] ?: review.resourceId,
                            busy = busyReviewId != null,
                            onApprove = {
                                resolve(
                                    review.id,
                                    ManualReviewDecision(action = ReviewAction.APPROVE),
                                )
                            },
                            onEdit = { editingReview = review },
                            onIgnore = {
                                resolve(
                                    review.id,
                                    ManualReviewDecision(action = ReviewAction.IGNORE),
                                )
                            },
                        )
                    }
                }
            }
        }
    }

    editingReview?.let { review ->
        EditReviewCandidateDialog(
            review = review,
            onDismiss = { editingReview = null },
            onSave = { patch ->
                when (
                    val result = dependencies.analysis.resolveManualReview(
                        reviewId = review.id,
                        decision = ManualReviewDecision(
                            action = ReviewAction.EDIT,
                            patch = patch,
                        ),
                    )
                ) {
                    is ApiResult.Success -> {
                        editingReview = null
                        null
                    }
                    is ApiResult.Failure -> analysisErrorMessage(result.code)
                }
            },
        )
    }
}

@Composable
private fun ReviewItemCard(
    review: ReviewItem,
    sourceTitle: String,
    busy: Boolean,
    onApprove: () -> Unit,
    onEdit: () -> Unit,
    onIgnore: () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White)
            .border(1.dp, ReviewBorder, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = reviewReasonLabel(review.reason),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(SoftAmber)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            color = AmberInk,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "Source",
                color = ReviewSub,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = sourceTitle,
                color = ReviewInk,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (review.candidates.isEmpty()) {
            Text(
                text = "No candidate items extracted.",
                color = ReviewSub,
                fontSize = 13.sp,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                review.candidates.forEach { candidate ->
                    ExtractedCandidateCard(candidate = candidate)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(ReviewBg)
                    .clickable(enabled = !busy, onClick = onIgnore),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Ignore",
                    color = ReviewSub,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(SoftBlue)
                    .clickable(enabled = !busy, onClick = onEdit),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Edit",
                    color = MoaBlue,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MoaBlue)
                    .clickable(enabled = !busy, onClick = onApprove),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Approve",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun EditReviewCandidateDialog(
    review: ReviewItem,
    onDismiss: () -> Unit,
    onSave: suspend (ExtractedItemPatch) -> String?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val firstCandidate = review.candidates.firstOrNull()

    var title by remember { mutableStateOf(firstCandidate?.title.orEmpty()) }
    var date by remember {
        mutableStateOf(firstCandidate?.dueAt?.date ?: LocalDate.now(AnalysisKstZone))
    }
    var allDay by remember {
        mutableStateOf(firstCandidate?.dueAt?.time == null)
    }
    var time by remember {
        mutableStateOf(firstCandidate?.dueAt?.time ?: LocalTime.of(23, 59))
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
            date.dayOfMonth,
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
            true,
        ).show()
    }

    Dialog(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Color.White)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Edit AI result",
                    color = ReviewInk,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !saving, onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close",
                        tint = ReviewSub,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = {
                    title = it
                    errorText = null
                },
                label = { Text("Title") },
                singleLine = true,
                enabled = !saving,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MoaBlue,
                    unfocusedBorderColor = ReviewBorder,
                    focusedLabelColor = MoaBlue,
                    unfocusedLabelColor = ReviewSub,
                    cursorColor = MoaBlue,
                ),
            )

            EventDateField(
                date = date,
                onClick = ::pickDate,
                label = "Due date",
            )

            EventAllDayToggle(
                allDay = allDay,
                onCheckedChange = { allDay = it },
                label = "All day (no specific time)",
            )

            if (!allDay) {
                EventTimeButton(
                    label = "Time",
                    time = time,
                    onClick = ::pickTime,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (errorText != null) {
                Text(
                    text = errorText.orEmpty(),
                    color = MoaRed,
                    fontSize = 12.sp,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(ReviewBg)
                        .clickable(enabled = !saving, onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Cancel",
                        color = ReviewInk,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MoaBlue)
                        .clickable(enabled = !saving) {
                            val trimmed = title.trim()
                            if (trimmed.isEmpty()) {
                                errorText = "Enter a title."
                                return@clickable
                            }
                            scope.launch {
                                saving = true
                                errorText = null
                                val patch = ExtractedItemPatch(
                                    title = PatchField.Set(trimmed),
                                    dueAt = PatchField.Set(
                                        KstMoment(
                                            date = date,
                                            time = if (allDay) null else time,
                                        )
                                    ),
                                )
                                errorText = onSave(patch)
                                saving = false
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (saving) "Saving…" else "Save",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
