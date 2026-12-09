package org.deepmatcha.mad.backend.school.canvas

import android.content.Context
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import org.deepmatcha.mad.backend.school.CoursePdfIndex
import org.deepmatcha.mad.backend.school.SchoolStore
import org.deepmatcha.mad.backend.school.isCurrentCourse
import org.deepmatcha.mad.backend.school.pdfError
import org.deepmatcha.mad.contract.*

/** One authenticated school's document catalog. Listing never triggers an LMS request. */
internal class CanvasDocuments(
    private val local: SchoolRepository,
    private val store: SchoolStore,
    private val client: CanvasClient,
    private val context: Context?,
) : SchoolRepository by local {
    override suspend fun listDocuments(courseId: String): ApiResult<List<SchoolDocumentRef>> =
        withContext(Dispatchers.Default) { cachedDocuments(courseId) }

    private suspend fun cachedDocuments(courseId: String): ApiResult<List<SchoolDocumentRef>> {
        val state = store.state.value
        val remote = state.courses[courseId]?.course?.source?.externalId
        if (remote == null || !state.isCurrentCourse(courseId, Instant.now())) return ApiResult.Success(emptyList())
        val resources = local.observeResources(courseId).first()
        val documents = resources.mapNotNull { item ->
            val text = visibleDocumentText(item.contentText.orEmpty())
            if (text.isBlank()) null else SchoolDocumentRef(item.id, courseId, item.title, item.kind, text.length)
        }
        val index = state.planner.pdfIndexes[courseId] ?: CoursePdfIndex()
        val files = index.listed.toMutableMap()
        for (link in resources.flatMap { it.canvasFileLinks(remote) }) {
            val title = index.linked[link.id] ?: link.name?.takeIf { link.isPdf() } ?: continue
            files.putIfAbsent(link.id, title)
        }
        return ApiResult.Success(documents + files.map { (id, title) ->
            SchoolDocumentRef("pdf:$courseId:$id", courseId, title, ResourceKind.FILE)
        })
    }

    override suspend fun readDocument(id: String): ApiResult<List<DocumentSection>> =
        withContext(Dispatchers.IO) { read(id) }

    private suspend fun read(id: String): ApiResult<List<DocumentSection>> {
        if (!id.startsWith("pdf:")) {
            val resource = when (val result = local.getResource(id)) {
                is ApiResult.Success -> result.data
                is ApiResult.Failure -> return result
            }
            val visible = local.observeResources(resource.courseId).first().firstOrNull { it.id == id }
                ?: return ApiResult.Failure(ApiErrorCode.NOT_FOUND, false)
            val text = visibleDocumentText(visible.contentText.orEmpty())
            return if (text.isBlank()) ApiResult.Failure(ApiErrorCode.NOT_FOUND, false, "document_no_text")
                else ApiResult.Success(listOf(DocumentSection(null, text)))
        }
        val fileId = id.substringAfterLast(':')
        val courseId = id.removePrefix("pdf:").substringBeforeLast(':', "")
        if (courseId.isEmpty() || !fileNumber.matches(fileId)) return pdfError("pdf_access")
        val documents = listDocuments(courseId)
        if (documents !is ApiResult.Success || documents.data.none { it.id == id }) return pdfError("pdf_access")
        val course = store.state.value.courses[courseId]?.course?.source?.externalId ?: return pdfError("pdf_access")
        val result = readConfirmedPdf(course, fileId)
        return if (result is ApiResult.Failure && result.code == ApiErrorCode.UNAUTHENTICATED) pdfError("pdf_access") else result
    }

    /** Caller holds a freshly observed course Files entry or an attachment in a visible course resource. */
    internal suspend fun readConfirmedPdf(course: String, fileId: String): ApiResult<List<DocumentSection>> {
        val app = context ?: return ApiResult.Failure(ApiErrorCode.UNSUPPORTED, false, "pdf_unavailable")
        val metadata = when (val result = client.fileMetadata(fileId)) {
            is ApiResult.Success -> result.data
            is ApiResult.Failure -> return if (result.code == ApiErrorCode.FORBIDDEN && !result.blocksCanvasQuestion)
                pdfError("pdf_access") else result
        }
        return client.readPdf(app, course, fileId, metadata)
    }

    /** Refresh metadata only: the course Files API can be forbidden even when linked files are readable. */
    suspend fun refresh(courseId: String): ApiResult<Unit> {
        val state = store.state.value
        val remote = state.courses[courseId]?.course?.source?.externalId
        if (remote == null || !fileNumber.matches(remote) || !state.isCurrentCourse(courseId, Instant.now()))
            return ApiResult.Failure(ApiErrorCode.NOT_FOUND, false)
        val before = state.planner.pdfIndexes[courseId] ?: CoursePdfIndex()
        val listed = when (val result = client.getList("/api/v1/courses/$remote/files?content_types%5B%5D=application%2Fpdf&per_page=100")) {
            is ApiResult.Success -> result.data.mapNotNull { it.toFileLink() }.filter { it.isPdf() }
                .associate { it.id to (it.name ?: "PDF") }
            is ApiResult.Failure -> if (result.retryable) before.listed else emptyMap()
        }
        val links = local.observeResources(courseId).first().flatMap { it.canvasFileLinks(remote) }
        val linked = linkedMapOf<String, String>()
        // Prefer typed attachment objects to a rich-text link with the same ID.
        for ((id, candidates) in links.groupBy { it.id }) {
            if (id in listed) continue
            val known = candidates.firstOrNull { !it.mimeType.isNullOrBlank() }
            if (known != null) {
                if (known.isPdf()) linked[id] = known.name ?: "PDF"
                continue
            }
            when (val result = client.fileMetadata(id)) {
                is ApiResult.Success -> result.data.toFileLink()?.takeIf { it.isPdf() }?.let { linked[id] = it.name ?: "PDF" }
                is ApiResult.Failure -> if (result.retryable) before.linked[id]?.let { linked[id] = it }
            }
        }
        val refreshed = CoursePdfIndex(listed, linked)
        return store.update { latest ->
            val planner = latest.planner
            if (planner.pdfIndexes[courseId] == refreshed || !latest.isCurrentCourse(courseId, Instant.now())) latest to ApiResult.Success(Unit)
            else latest.copy(planner = planner.copy(pdfIndexes = planner.pdfIndexes + (courseId to refreshed))) to ApiResult.Success(Unit)
        }
    }
}
