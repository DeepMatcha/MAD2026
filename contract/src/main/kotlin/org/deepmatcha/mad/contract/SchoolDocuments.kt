package org.deepmatcha.mad.contract

import kotlinx.coroutines.flow.first

/** A document from one course in the currently signed-in account. IDs are opaque to callers. */
data class SchoolDocumentRef(
    val id: String, val courseId: String, val title: String, val kind: ResourceKind, val textLength: Int = 0,
)

/** PDF page numbers start at 1. A null page denotes the text body of a resource. */
data class DocumentSection(val page: Int?, val text: String)

/** The display name and stable Canvas ID are sufficient to find a file again without caching signed URLs. */
data class SchoolFileLink(val id: String, val name: String?, val mimeType: String?)

internal suspend fun SchoolRepository.textDocuments(courseId: String): ApiResult<List<SchoolDocumentRef>> =
    ApiResult.Success(observeResources(courseId).first().mapNotNull { resource ->
        val text = visibleDocumentText(resource.contentText.orEmpty())
        if (text.isBlank()) null else SchoolDocumentRef(resource.id, courseId, resource.title, resource.kind, text.length)
    })

internal suspend fun SchoolRepository.textSections(id: String): ApiResult<List<DocumentSection>> =
    when (val result = getResource(id)) {
        is ApiResult.Failure -> result
        is ApiResult.Success -> {
            val text = visibleDocumentText(result.data.contentText.orEmpty())
            if (text.isBlank()) ApiResult.Failure(ApiErrorCode.NOT_FOUND, false, "document_no_text")
            else ApiResult.Success(listOf(DocumentSection(null, text)))
        }
    }

private val htmlTag = Regex("<\\/?[A-Za-z][^>]*>")

fun visibleDocumentText(raw: String): String =
    if (htmlTag.containsMatchIn(raw)) {
        val body = org.jsoup.Jsoup.parseBodyFragment(raw).body()
        body.select("script, style, template, noscript, [hidden]").remove()
        body.select("p, div, li, tr, h1, h2, h3, h4, h5, h6").forEach { it.after(org.jsoup.nodes.TextNode("\n")) }
        body.select("td, th").forEach { it.after(org.jsoup.nodes.TextNode(" ")) }
        body.wholeText().trim()
    } else raw
