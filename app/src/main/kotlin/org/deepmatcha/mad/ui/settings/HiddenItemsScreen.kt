package org.deepmatcha.mad.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.ui.theme.MoaBlue

private val HiddenBg = Color(0xFFF8F9FB)
private val HiddenInk = Color(0xFF171923)
private val HiddenSub = Color(0xFF8A8A99)
private val HiddenBorder = Color(0xFFE6E6EC)
private val SoftBlue = Color(0xFFEEF3FA)

@Composable
fun HiddenItemsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val dependencies = remember(context.applicationContext) {
        (context.applicationContext as MadApplication).dependencies
    }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val courses by remember(dependencies) {
        dependencies.school.observeCourses()
    }.collectAsState(initial = emptyList())

    val assignments by remember(dependencies) {
        dependencies.school.observeAssignments(includeHidden = true)
    }.collectAsState(initial = emptyList())

    val notes by remember(dependencies) {
        dependencies.notes.observeNotes(includeHidden = true)
    }.collectAsState(initial = emptyList())

    val courseNameById = remember(courses) {
        courses.associate { it.id to it.name }
    }
    val hiddenAssignments = remember(assignments) {
        filterHiddenAssignments(assignments)
    }
    val hiddenNotices = remember(notes) {
        filterHiddenNotices(notes)
    }

    var restoringId by remember { mutableStateOf<String?>(null) }

    fun restoreItem(targetId: String) {
        if (restoringId != null) return
        scope.launch {
            restoringId = targetId
            val result = dependencies.school.setSchoolItemHidden(targetId, false)
            restoringId = null
            if (result is ApiResult.Failure) {
                snackbarHostState.showSnackbar("Couldn't restore this item.")
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = HiddenBg,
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
                        tint = HiddenInk,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Text(
                    text = "Hidden items",
                    color = HiddenInk,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            if (hiddenAssignments.isEmpty() && hiddenNotices.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No hidden items",
                        color = HiddenSub,
                        fontSize = 14.sp,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (hiddenAssignments.isNotEmpty()) {
                        item(key = "hidden-assignments-header") {
                            Text(
                                text = "Assignments",
                                color = HiddenSub,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = 6.dp, top = 2.dp),
                            )
                        }
                        items(hiddenAssignments, key = { "assignment-${it.id}" }) { assignment ->
                            HiddenItemRow(
                                title = assignment.title,
                                courseName = courseNameById[assignment.courseId],
                                restoring = restoringId == assignment.id,
                                enabled = restoringId == null,
                                onRestore = { restoreItem(assignment.id) },
                            )
                        }
                    }

                    if (hiddenNotices.isNotEmpty()) {
                        item(key = "hidden-notices-header") {
                            Text(
                                text = "Notices",
                                color = HiddenSub,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = 6.dp, top = 6.dp),
                            )
                        }
                        items(hiddenNotices, key = { "notice-${it.id}" }) { notice ->
                            val targetId = hiddenNoticeTargetId(notice)
                            HiddenItemRow(
                                title = notice.title,
                                courseName = notice.courseId?.let { courseNameById[it] },
                                restoring = restoringId == targetId,
                                enabled = restoringId == null,
                                onRestore = { restoreItem(targetId) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HiddenItemRow(
    title: String,
    courseName: String?,
    restoring: Boolean,
    enabled: Boolean,
    onRestore: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White)
            .border(1.dp, HiddenBorder, shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = title,
                color = HiddenInk,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!courseName.isNullOrBlank()) {
                Text(
                    text = courseName,
                    color = HiddenSub,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(SoftBlue)
                .clickable(enabled = enabled, onClick = onRestore)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (restoring) "Restoring…" else "Restore",
                color = MoaBlue,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
