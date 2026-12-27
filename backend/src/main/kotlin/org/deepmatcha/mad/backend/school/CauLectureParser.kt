package org.deepmatcha.mad.backend.school

import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import java.time.format.DateTimeParseException
import org.jsoup.parser.Parser

@ConsistentCopyVisibility
data class CauMeeting internal constructor(
    val day: DayOfWeek,
    val start: LocalTime,
    val end: LocalTime,
    val room: String?,
)

internal fun cauLectures(
    response: JsonObject, term: CauTerm, campus: CauCampus, includeFlexible: Boolean = false,
): List<CauLecture> {
    if (response.cauText("msgCode") != "success") throw JsonParseException("CAU timetable lookup failed")
    return response.cauRows("selectSust").mapNotNull { row ->
        if (row.cauText("shtm") != term.semester.toString() || row.cauText("campcd") != campus.code ||
            row.cauText("year")?.let { it != term.year.toString() } == true ||
            row.cauText("clsefg") !in setOf(null, "N")
        ) return@mapNotNull null
        val flexible = row.cauText("flx") != null
        if (flexible && !includeFlexible) return@mapNotNull null
        val title = row.cauText("clssnm") ?: return@mapNotNull null
        val code = row.cauText("sbjtno") ?: return@mapNotNull null
        val section = row.cauText("clssno") ?: return@mapNotNull null
        val department = row.cauText("sustnm").orEmpty()
        val meetings = row.cauText("ltbdrm")?.takeUnless { flexible }?.let { cauMeetings(it, campus) }.orEmpty()
        CauLecture(Parser.unescapeEntities(title, false), code, section, campus, department, term, meetings)
    }.distinct().sortedWith(compareBy(CauLecture::title, CauLecture::courseCode, CauLecture::section, CauLecture::department))
}

private const val DAYS = "월화수목금토일"
private val dayStart = Regex("""^[${DAYS}]\s*(?:[0-9A-Za-z(]|미정\s*$)""")
private val daySeparator = Regex(""",\s*(?=[${DAYS}])""")
private val roomDetails = Regex("""\s*<[^<>]*>""")
private val buildingPrefix = Regex("""^\d{3}관(?:\([^)]*\))?(?=\s)""")
private val abbreviatedRoom = Regex("""[A-Za-z]?\d+호""")
private val explicitTime = Regex("""\((\d{2}:\d{2})\s*[~–-]\s*(\d{2}:\d{2})\)""")
private val periodToken = Regex("""(?:[0-9]|1[0-2]|[A-H])""")

internal fun cauMeetings(raw: String, campus: CauCampus): List<CauMeeting> {
    val parts = Parser.unescapeEntities(raw, false).replace(roomDetails, "")
        .split('/').map(String::trim)
    val days = parts.takeWhile { dayStart.containsMatchIn(it) }
        .flatMap { it.split(daySeparator).map(String::trim) }
    if (days.isEmpty()) return emptyList()

    val roomParts = parts.dropWhile { dayStart.containsMatchIn(it) }
    val rooms = if (roomParts.all(String::isBlank)) emptyList() else expandRooms(roomParts)
    if (rooms.size > 1 && rooms.size != days.size) return emptyList()
    return days.flatMapIndexed { index, entry ->
        val day = DayOfWeek.of(DAYS.indexOf(entry.first()) + 1)
        val room = rooms.getOrNull(if (rooms.size == 1) 0 else index)
        val time = entry.drop(1).trim()
        val intervals = explicitTime.matchEntire(time)?.let { match ->
            val start = parseTime(match.groupValues[1]) ?: return emptyList()
            val end = parseTime(match.groupValues[2]) ?: return emptyList()
            if (start >= end) return emptyList()
            listOf(start to end)
        } ?: periodIntervals(time, campus) ?: return emptyList()
        intervals.map { (start, end) -> CauMeeting(day, start, end, room) }
    }.distinct().sortedWith(compareBy(CauMeeting::day, CauMeeting::start))
}

private fun expandRooms(parts: List<String>): List<String?> {
    var building: String? = null
    return parts.map { room ->
        if (abbreviatedRoom.matches(room)) {
            building?.let { "$it $room" } ?: room
        } else {
            building = buildingPrefix.find(room)?.value
            room.takeUnless { it.isBlank() || it == "00 000000" }
        }
    }
}

private fun parseTime(value: String): LocalTime? =
    try { LocalTime.parse(value) } catch (_: DateTimeParseException) { null }

private fun periodIntervals(time: String, campus: CauCampus): List<Pair<LocalTime, LocalTime>>? {
    val tokens = time.split(',').map(String::trim).distinct()
    if (!tokens.all(periodToken::matches)) return null
    val offset = if (campus == CauCampus.DAVINCI) 30L else 0L
    val blocks = tokens.map { token ->
        val number = token.toIntOrNull()
        if (number != null) {
            LocalTime.of(8 + number, 0).plusMinutes(offset).let { it to it.plusMinutes(50) }
        } else {
            val start = LocalTime.of(9, 0).plusMinutes(offset + 90L * (token[0] - 'A'))
            start to start.plusMinutes(75)
        }
    }.sortedBy { it.first }
    val merged = mutableListOf<Pair<LocalTime, LocalTime>>()
    for (block in blocks) {
        val previous = merged.lastOrNull()
        if (previous != null && block.first < previous.second) return null
        val gap = previous?.let { Duration.between(it.second, block.first).toMinutes() }
        if (previous != null && gap in listOf(10L, 15L)) {
            merged[merged.lastIndex] = previous.first to block.second
        } else {
            merged += block
        }
    }
    return merged
}
