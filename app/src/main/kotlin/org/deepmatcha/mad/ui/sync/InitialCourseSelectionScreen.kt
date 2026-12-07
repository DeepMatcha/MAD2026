package org.deepmatcha.mad.ui.sync

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.deepmatcha.mad.contract.Course
import org.deepmatcha.mad.contract.MadDependencies
import org.deepmatcha.mad.contract.Provider
import org.deepmatcha.mad.ui.theme.MoaBlue

private val OnboardingBg = Color(0xFFF8F9FB)
private val OnboardingInk = Color(0xFF171923)
private val OnboardingSub = Color(0xFF8A8A99)
private val OnboardingBorder = Color(0xFFE6E6EC)

/**
 * First-run course selection screen shown once when the user has courses available.
 */
@Composable
fun InitialCourseSelectionScreen(
    courses: List<Course>,
    dependencies: MadDependencies,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedIds by remember {
        mutableStateOf(courses.filter { it.syncEnabled }.map { it.id }.toSet())
    }
    var saving by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(OnboardingBg)
            .navigationBarsPadding()
            .padding(horizontal = 22.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Choose courses to sync",
                color = OnboardingInk,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Pick the courses you want to track. You can change this anytime in Settings.",
                color = OnboardingSub,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${selectedIds.size} of ${courses.size} selected",
                color = OnboardingSub,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    enabled = !saving && selectedIds.size < courses.size,
                    onClick = { selectedIds = courses.map { it.id }.toSet() }
                ) {
                    Text("Select all", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                TextButton(
                    enabled = !saving && selectedIds.isNotEmpty(),
                    onClick = { selectedIds = emptySet() }
                ) {
                    Text("Clear", fontSize = 13.sp, color = OnboardingSub)
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(courses, key = { it.id }) { course ->
                val checked = course.id in selectedIds
                val shape = RoundedCornerShape(16.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(Color.White)
                        .border(
                            width = 1.dp,
                            color = if (checked) MoaBlue.copy(alpha = 0.4f) else OnboardingBorder,
                            shape = shape
                        )
                        .clickable(enabled = !saving) {
                            selectedIds = if (checked) {
                                selectedIds - course.id
                            } else {
                                selectedIds + course.id
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Checkbox(
                        checked = checked,
                        enabled = !saving,
                        onCheckedChange = { isChecked ->
                            selectedIds = if (isChecked) {
                                selectedIds + course.id
                            } else {
                                selectedIds - course.id
                            }
                        },
                        colors = CheckboxDefaults.colors(checkedColor = MoaBlue)
                    )
                    Text(
                        text = course.name,
                        modifier = Modifier.weight(1f),
                        color = OnboardingInk,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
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
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White)
                    .border(1.dp, OnboardingBorder, RoundedCornerShape(14.dp))
                    .clickable(enabled = !saving) {
                        markInitialCourseSelectionDone(context)
                        onDone()
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Skip",
                    color = OnboardingInk,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            val canContinue = selectedIds.isNotEmpty() && !saving
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (canContinue) MoaBlue else MoaBlue.copy(alpha = 0.35f))
                    .clickable(enabled = canContinue) {
                        scope.launch {
                            saving = true
                            val updates = changedCourseSyncIds(courses, selectedIds)
                            for ((courseId, enabled) in updates) {
                                dependencies.school.setCourseSyncEnabled(courseId, enabled)
                            }
                            dependencies.sync.startSync(provider = Provider.SCHOOL)
                            markInitialCourseSelectionDone(context)
                            saving = false
                            onDone()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (saving) "Saving…" else "Continue",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
