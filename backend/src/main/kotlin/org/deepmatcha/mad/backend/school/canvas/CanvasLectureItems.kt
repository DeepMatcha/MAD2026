package org.deepmatcha.mad.backend.school.canvas

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import org.deepmatcha.mad.backend.ai.CanvasLectureCatalog
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult

/** Canvas sometimes omits inline items even with include[]=items. Only expand listed module IDs. */
internal suspend fun CanvasClient.fetchLectureItems(
    course: String,
    question: String = "",
    courseFailure: (ApiResult.Failure) -> ApiResult.Failure = { it },
): ApiResult<CanvasLectureCatalog> {
    if (!fileNumber.matches(course)) return ApiResult.Failure(ApiErrorCode.INVALID_ARGUMENT, false)
    val base = "/api/v1/courses/$course/modules"
    val modules = when (val result = getList("$base?include%5B%5D=items&include%5B%5D=content_details&per_page=100", maxPages = 2)) {
        is ApiResult.Failure -> return courseFailure(result)
        is ApiResult.Success -> result.data
    }
    val rows = mutableListOf<String>()
    val warnings = mutableListOf<String>()
    var videoFiles: Map<String, JsonObject>? = null
    var videoTypesUnavailable = false
    val visible = modules.filter { it.fileField("published") != "false" }
    val selected = if (visible.size <= MODULE_LIMIT) visible else {
        val weeks = weekNumbers(question)
        visible.withIndex().sortedWith(compareByDescending<IndexedValue<JsonObject>> {
            val name = it.value.fileField("name").orEmpty()
            val moduleWeeks = weekNumbers(name)
            if (weeks.isNotEmpty() && moduleWeeks.isNotEmpty()) moduleWeeks.any(weeks::contains)
            else name.isNotBlank() && question.contains(name, ignoreCase = true)
        }.thenByDescending { it.value.fileField("position")?.toIntOrNull() ?: it.index + 1 })
            .take(MODULE_LIMIT).map { it.value }
    }
    for (module in selected) {
        val id = module.fileField("id")?.takeIf(fileNumber::matches) ?: return ApiResult.Failure(ApiErrorCode.PARSE_FAILED, false)
        val name = module.fileField("name").orEmpty()
        val inline = module.get("items") as? JsonArray
        val items = if (inline != null && (module.fileField("items_count")?.toIntOrNull() ?: inline.size()) <= inline.size()) {
            inline.mapNotNull { it as? JsonObject }
        } else when (val result = getList("$base/$id/items?include%5B%5D=content_details&per_page=100", maxPages = 2)) {
            is ApiResult.Failure -> return courseFailure(result)
            is ApiResult.Success -> result.data
        }
        if (videoFiles == null && items.any { it.fileField("type") == "File" }) {
            when (val files = getList("/api/v1/courses/$course/files?content_types%5B%5D=video&per_page=100", maxPages = 2)) {
                is ApiResult.Failure -> {
                    val failure = courseFailure(files)
                    if (failure.blocksCanvasQuestion) return failure
                    warnings += "동영상 파일 형식 확인 실패 (${failure.code.name})"
                    videoFiles = emptyMap()
                    videoTypesUnavailable = true
                }
                is ApiResult.Success -> videoFiles = files.data.mapNotNull { file ->
                    file.toFileLink()?.takeIf { it.mimeType?.startsWith("video/", true) == true }?.let { it.id to file }
                }.toMap()
            }
        }
        for (item in items) {
            if (item.fileField("published") == "false") continue
            val title = item.fileField("title") ?: continue
            val file = videoFiles?.get(item.fileField("content_id"))
            val details = item.get("content_details") as? JsonObject
            val dates = listOfNotNull(
                (details?.fileField("unlock_at") ?: module.fileField("unlock_at"))?.let { "공개 $it" },
                details?.fileField("due_at")?.let { "기한 $it" }, details?.fileField("lock_at")?.let { "종료 $it" },
                file?.fileField("updated_at")?.let { "수정 $it" },
            )
            val kind = when (item.fileField("type")) {
                "ExternalTool", "ExternalUrl" -> "외부 활동 링크 · 동영상 여부 미확인"
                "File" -> when {
                    file != null -> "동영상 파일"
                    videoFile.containsMatchIn(title) -> "제목상 동영상 추정 · 형식 미확인"
                    videoTypesUnavailable -> "파일 · 동영상 여부 미확인"
                    else -> continue
                }
                "Page" -> "강의 페이지 · 본문/동영상 여부 미확인"
                else -> continue
            }
            rows += (listOf(name, title, kind) + dates).joinToString(" · ")
        }
    }
    if (visible.size > MODULE_LIMIT) warnings += "전체 모듈 ${visible.size}개 중 질문에 언급된 모듈과 과목 뒷순서 모듈부터 ${MODULE_LIMIT}개만 조회"
    return ApiResult.Success(CanvasLectureCatalog(rows, warnings))
}

private val videoFile = Regex("""\.(mp4|mov|webm|m4v|avi|mkv)$""", RegexOption.IGNORE_CASE)
private const val MODULE_LIMIT = 12
private val week = Regex("""\bweek\s*(\d{1,2})(?!\d)|(?<!\d)(\d{1,2})\s*주\s*차""", RegexOption.IGNORE_CASE)
private fun weekNumbers(text: String) = week.findAll(text).map {
    (it.groups[1] ?: requireNotNull(it.groups[2])).value.toInt()
}.toSet()
