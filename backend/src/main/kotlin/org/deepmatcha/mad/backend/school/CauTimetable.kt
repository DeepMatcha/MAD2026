package org.deepmatcha.mad.backend.school

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonPrimitive
import com.google.gson.Strictness
import java.io.IOException
import java.net.URI
import java.time.Clock
import java.time.DateTimeException
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.TimetableEntryInput
import org.deepmatcha.mad.contract.TimetableRepository

enum class CauCampus(internal val code: String) { SEOUL("1"), DAVINCI("2") }

@ConsistentCopyVisibility
data class CauTerm internal constructor(
    val year: Int,
    val semester: Int,
    val start: LocalDate,
    val end: LocalDate,
) {
    internal operator fun contains(date: LocalDate) = date in start..end
    internal val key get() = "$year-$semester"
}

@ConsistentCopyVisibility
data class CauLecture internal constructor(
    val title: String,
    val courseCode: String,
    val section: String,
    val campus: CauCampus,
    val department: String,
    val term: CauTerm,
    val meetings: List<CauMeeting>,
)

data class CauTimetableMatches(val term: CauTerm, val lectures: List<CauLecture>)

/** Uses the two read-only data requests made by the university's public undergraduate pages. */
class CauTimetable internal constructor(
    private val clock: Clock,
    private val transport: CauTimetableTransport,
) {
    constructor() : this(Clock.systemUTC(), CauPublicTimetableTransport())

    suspend fun search(name: String, campus: CauCampus): ApiResult<CauTimetableMatches> {
        val query = name.trim()
        if (!validCauQuery(query)) return ApiResult.Failure(ApiErrorCode.INVALID_ARGUMENT, false)
        val term = when (val result = currentTerm()) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.data ?: return inactiveTerm()
        }
        return when (val result = lectures(term, campus, query)) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> ApiResult.Success(CauTimetableMatches(term, result.data))
        }
    }

    internal fun now() = clock.instant()

    internal suspend fun currentTerm(): ApiResult<CauTerm?> = fetchCau {
        val today = now().atZone(SEOUL).toLocalDate()
        currentCauTerm(transport.calendar(today.year), today)
    }

    internal suspend fun lectures(term: CauTerm, campus: CauCampus, name: String, includeFlexible: Boolean = false) =
        fetchCau { cauLectures(transport.lectures(term, campus, name), term, campus, includeFlexible) }

    suspend fun addToTimetable(
        timetable: TimetableRepository,
        lecture: CauLecture,
        courseId: String?,
    ): ApiResult<Int> {
        if (now().atZone(SEOUL).toLocalDate() !in lecture.term) return inactiveTerm()
        return timetable.importTimetableEntries(lecture.entries(courseId))
    }
}

internal val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")

internal fun validCauQuery(query: String) = query.length in 1..80 && query.none(Char::isISOControl)

internal fun CauLecture.entries(courseId: String?) = meetings.map { meeting ->
    TimetableEntryInput(courseId, title, meeting.day, meeting.start, meeting.end, meeting.room, term.start, term.end)
}

private fun inactiveTerm() = ApiResult.Failure(ApiErrorCode.NOT_FOUND, false, "cau_term_inactive")

private suspend fun <T> fetchCau(read: () -> T): ApiResult<T> = runInterruptible(Dispatchers.IO) {
    try {
        ApiResult.Success(read())
    } catch (_: JsonParseException) {
        ApiResult.Failure(ApiErrorCode.PARSE_FAILED, false)
    } catch (_: IOException) {
        ApiResult.Failure(ApiErrorCode.NETWORK, true)
    }
}

internal interface CauTimetableTransport {
    fun calendar(year: Int): JsonObject
    fun lectures(term: CauTerm, campus: CauCampus, name: String): JsonObject
}

private class CauPublicTimetableTransport : CauTimetableTransport {
    private val http = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()
    private val gson = GsonBuilder().setStrictness(Strictness.STRICT).create()

    override fun calendar(year: Int): JsonObject = fetch(
        "https://www.cau.ac.kr/ajax/FR_SCH_SVC/ScheduleListData.do",
        "https://www.cau.ac.kr/cms/FR_CON/index.do?MENU_ID=590",
        "SCH_YEAR=$year&SCH_SITE_NO=2",
        "application/x-www-form-urlencoded; charset=UTF-8",
    )

    override fun lectures(term: CauTerm, campus: CauCampus, name: String): JsonObject {
        val body = JsonObject().apply {
            addProperty("year", term.year.toString())
            addProperty("shtm", term.semester.toString())
            addProperty("campfg", campus.code)
            addProperty("course", "3")
            addProperty("gb", "3")
            addProperty("sust", "-9999999")
            addProperty("search_gb", "nm")
            addProperty("kornm", name)
        }
        return fetch("https://mportal.cau.ac.kr/std/usk/sUskSif001/selectSbjt.ajax",
            "https://mportal.cau.ac.kr/std/usk/sUskSif001/search.do", body.toString(), "application/json; charset=UTF-8")
    }

    private fun fetch(url: String, referer: String, body: String, contentType: String): JsonObject {
        val origin = URI.create(url)
        val request = Request.Builder().url(url)
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Origin", "${origin.scheme}://${origin.host}")
            .header("Referer", referer)
            .post(body.toRequestBody(contentType.toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("CAU public request failed")
            val source = response.body.source()
            if (source.request(2_000_001)) throw JsonParseException("CAU response is too large")
            return gson.fromJson(source.readUtf8(), JsonObject::class.java)
                ?: throw JsonParseException("Missing CAU response")
        }
    }
}

internal fun currentCauTerm(calendar: JsonObject, today: LocalDate): CauTerm? {
    val rows = calendar.cauRows("data")
    return (1..2).mapNotNull { semester ->
        val title = Regex("""${today.year}(?:학년도|년도|년)\s*${semester}\s*학기""")
        val events = rows.filter { title.containsMatchIn(it.cauText("SUBJECT").orEmpty()) }
        val start = events.filter { "개강" in it.cauText("SUBJECT").orEmpty() }
            .mapNotNull { it.cauDate("START") }.distinct().singleOrNull() ?: return@mapNotNull null
        val finish = events.filter {
            it.cauText("SUBJECT").orEmpty().let { name -> "종강" in name || "수업 종료" in name }
        }.ifEmpty { events.filter { "기말시험" in it.cauText("SUBJECT").orEmpty() } }
        val end = finish.mapNotNull { it.cauDate("END") }.distinct().singleOrNull()
            ?: return@mapNotNull null
        CauTerm(today.year, semester, start, end).takeIf { today in it }
    }.singleOrNull()
}

private fun JsonObject.cauDate(prefix: String): LocalDate? {
    val year = cauText("${prefix}_Y")?.toIntOrNull() ?: return null
    val month = cauText("${prefix}_M")?.toIntOrNull() ?: return null
    val day = cauText("${prefix}_D")?.toIntOrNull() ?: return null
    return try { LocalDate.of(year, month, day) } catch (_: DateTimeException) { null }
}

internal fun JsonObject.cauText(name: String): String? =
    (get(name) as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.asString?.trim()?.ifBlank { null }

internal fun JsonObject.cauRows(name: String): List<JsonObject> {
    val array = get(name)?.takeIf { it.isJsonArray }?.asJsonArray
        ?: throw JsonParseException("Missing CAU data rows")
    return array.map { it as? JsonObject ?: throw JsonParseException("Invalid CAU data row") }
}
