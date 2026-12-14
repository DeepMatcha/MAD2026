package org.deepmatcha.mad.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.deepmatcha.mad.LatestNoticeBrief
import org.deepmatcha.mad.LatestNoticeState
import org.deepmatcha.mad.NoticeSummaryOrigin
import org.deepmatcha.mad.R
import org.deepmatcha.mad.SummaryProvider
import org.deepmatcha.mad.ui.theme.MoaText

private val LabelBlue = Color(0xFF315994)
private val Secondary = Color(0xFF56647B)

@Composable
internal fun NoticeSummaryCard(
    state: LatestNoticeState,
    courseNames: Map<String, String>,
    onRetry: () -> Unit,
    onSummarize: (LatestNoticeBrief?) -> Unit,
) {
    val ready = state as? LatestNoticeState.Ready
    val brief = ready?.brief
    val working = state as? LatestNoticeState.Generating
    val course = courseNames[brief?.courseId ?: working?.courseId]?.takeIf { it.isNotBlank() }
    val title = brief?.title ?: working?.title
    var showOriginal by remember(ready) { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color(0xFFDFE7F3)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(Modifier.padding(16.dp)) {
            val heading = @Composable {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.Campaign, null, Modifier.size(20.dp), tint = LabelBlue)
                        Text(stringResource(R.string.latest_notice_summary), fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold, color = LabelBlue)
                    }
                    if (!title.isNullOrBlank()) Text(title, fontSize = 19.sp, lineHeight = 24.sp,
                        fontWeight = FontWeight.Bold, color = MoaText, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (course != null) Text(course, fontSize = 13.sp, color = Secondary)
                }
            }
            val actions = @Composable {
                if (working != null) {
                    // Hold the row while the model runs so the review button below stays in place.
                    Spacer(Modifier.height(48.dp))
                } else if (state != LatestNoticeState.Loading) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!brief?.body.isNullOrBlank()) {
                            TextButton(onClick = { showOriginal = true }) {
                                Text(stringResource(R.string.notice_original), color = LabelBlue)
                            }
                        }
                        if (state == LatestNoticeState.Unavailable || brief?.line?.cacheable == false) {
                            TextButton(onClick = onRetry) { Text(stringResource(R.string.notice_retry)) }
                        } else {
                            TextButton(onClick = { onSummarize(brief) }) {
                                Text(stringResource(R.string.quick_summarize), color = Secondary)
                            }
                        }
                    }
                }
            }
            if (maxWidth >= 680.dp && title != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(0.35f)) {
                        heading()
                        actions()
                    }
                    Box(Modifier.weight(0.65f)) { NoticeResult(state) }
                }
            } else {
                Column {
                    heading()
                    Spacer(Modifier.height(10.dp))
                    NoticeResult(state)
                    actions()
                }
            }
        }
    }
    if (showOriginal && ready != null) {
        AnnouncementDialog(ready, course, onClose = { showOriginal = false })
    }
}

@Composable
private fun NoticeResult(state: LatestNoticeState) {
    val brief = (state as? LatestNoticeState.Ready)?.brief
    val working = state as? LatestNoticeState.Generating
    val origin = brief?.line?.origin ?: when (working?.provider) {
        SummaryProvider.DEVICE -> NoticeSummaryOrigin.ON_DEVICE
        SummaryProvider.SERVER -> NoticeSummaryOrigin.PERSONAL_SERVER
        null -> null
    }
    val generated = origin != null && origin != NoticeSummaryOrigin.EXCERPT
    val label = when (origin) {
        NoticeSummaryOrigin.ON_DEVICE -> R.string.notice_summary_device
        NoticeSummaryOrigin.PERSONAL_SERVER -> R.string.notice_summary_server
        NoticeSummaryOrigin.EXCERPT -> R.string.notice_summary_excerpt
        null -> null
    }
    Column(
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
            .background(if (generated) Color(0xFFECF3FF) else Color(0xFFF4F6FA), RoundedCornerShape(15.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (label != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(if (generated) Icons.Outlined.AutoAwesome else Icons.Outlined.Description, null,
                    Modifier.size(18.dp), tint = if (generated) LabelBlue else Secondary)
                val status = if (brief?.fromCache == true) stringResource(R.string.notice_cached, stringResource(label))
                    else stringResource(label)
                Text(status, color = if (generated) LabelBlue else Secondary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }
        when (state) {
            is LatestNoticeState.Ready -> Text(state.brief.line.text, color = MoaText, fontSize = 16.sp, lineHeight = 23.sp)
            LatestNoticeState.Loading, is LatestNoticeState.Generating -> {
                Text(stringResource(if (working != null) R.string.notice_summary_loading else R.string.notice_checking))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            LatestNoticeState.Unavailable -> Text(stringResource(R.string.notice_summary_unavailable))
            LatestNoticeState.Empty -> Text(stringResource(R.string.notice_summary_empty))
        }
    }
}

@Composable
private fun AnnouncementDialog(ready: LatestNoticeState.Ready, course: String?, onClose: () -> Unit) {
    val brief = ready.brief
    val body = remember(brief) {
        buildAnnotatedString {
            append(brief.body)
            brief.line.evidence?.takeIf { it.first >= 0 && !it.isEmpty() && it.last < length }?.let {
                addStyle(SpanStyle(background = Color(0xFFFFE8A5), fontWeight = FontWeight.SemiBold), it.first, it.last + 1)
            }
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(18.dp).widthIn(max = 700.dp).fillMaxWidth(),
            shape = RoundedCornerShape(24.dp), color = Color.White) {
            Column(Modifier.padding(horizontal = 22.dp, vertical = 14.dp)) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (course != null) Text(course, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = LabelBlue)
                    Text(brief.title, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = MoaText)
                    NoticeResult(ready)
                    Text(stringResource(R.string.notice_original_heading), fontWeight = FontWeight.Bold, color = Secondary)
                    Text(body, color = MoaText, fontSize = 16.sp, lineHeight = 24.sp)
                }
                TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.notice_close))
                }
            }
        }
    }
}
