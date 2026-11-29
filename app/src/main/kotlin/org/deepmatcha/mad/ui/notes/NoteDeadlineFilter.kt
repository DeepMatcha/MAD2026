package org.deepmatcha.mad.ui.notes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import org.deepmatcha.mad.contract.NoteItem
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private val NoteKstZone = ZoneId.of("Asia/Seoul")

/** 한국 시간을 주기적으로 갱신해 마감 여부와 정렬에 반영합니다. */
@Composable
internal fun rememberNoteNowKst(): LocalDateTime {
    var now by remember {
        mutableStateOf(LocalDateTime.now(NoteKstZone))
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            now = LocalDateTime.now(NoteKstZone)
        }
    }
    return now
}

/** 시간이 지정되지 않은 마감 날짜는 그날 끝까지 유효합니다. */
private fun NoteItem.noteDeadlineKst(): LocalDateTime? =
    dateAt?.let { it.date.atTime(it.time ?: LocalTime.MAX) }

internal fun NoteItem.isNoteOverdue(now: LocalDateTime): Boolean =
    noteDeadlineKst()?.isBefore(now) == true

/** 마감 예정(빠른 순) → 지난 마감(최근 순) → 날짜 없음 순으로 정렬합니다. */
internal fun sortedNotesForDisplay(
    notes: List<NoteItem>,
    showOverdue: Boolean,
    now: LocalDateTime
): List<NoteItem> = notes
    .filter { showOverdue || !it.isNoteOverdue(now) }
    .sortedWith(Comparator { first, second ->
        val a = first.noteDeadlineKst()
        val b = second.noteDeadlineKst()

        fun priority(deadline: LocalDateTime?): Int = when {
            deadline == null -> 2
            deadline.isBefore(now) -> 1
            else -> 0
        }

        val pa = priority(a)
        val pb = priority(b)

        val order = if (pa != pb) {
            pa.compareTo(pb)
        } else {
            when (pa) {
                0 -> a!!.compareTo(b!!) // 마감 예정: 빠른 순
                1 -> b!!.compareTo(a!!) // 지난 마감: 최근에 지난 순
                else -> 0              // 날짜 없는 노트: 제목순
            }
        }

        if (order != 0) order
        else first.title.compareTo(second.title).takeIf { it != 0 }
            ?: first.id.compareTo(second.id)
    })
