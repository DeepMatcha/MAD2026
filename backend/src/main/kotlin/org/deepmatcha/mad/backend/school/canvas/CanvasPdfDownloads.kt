package org.deepmatcha.mad.backend.school.canvas

import android.content.Context
import com.google.gson.JsonObject
import java.io.IOException
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.deepmatcha.mad.backend.school.MAX_PDF_BYTES
import org.deepmatcha.mad.backend.school.pdfError
import org.deepmatcha.mad.backend.school.readPdfDocument
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.DocumentSection

/** Only the school's fixed file download endpoint may receive Canvas credentials. */
internal fun schoolDownload(uri: URI, course: String, id: String): Boolean {
    if (!fileNumber.matches(id) || !fileNumber.matches(course) || !isCanvasOrigin(uri)) return false
    if (uri.rawPath !in setOf("/files/$id/download", "/courses/$course/files/$id/download")) return false
    return uri.rawQuery.isNullOrBlank() || uri.rawQuery.split('&').all {
        it.substringBefore('=') in setOf("download_frd", "verifier", "download", "inline", "wrap") &&
            it.substringAfter('=', "").matches(Regex("[A-Za-z0-9._~-]{1,512}"))
    }
}

/** CAU file downloads can redirect to a short-lived NCloud signed object. */
internal fun signedSchoolStorage(uri: URI): Boolean {
    if (uri.scheme != "https" || !uri.host.equals("kr.object.gov-ncloudstorage.com", true) ||
        uri.port !in setOf(-1, 443) || uri.rawUserInfo != null || uri.rawFragment != null ||
        uri.rawPath.isNullOrBlank() || uri.rawPath == "/" || uri.normalize().rawPath != uri.rawPath) return false
    val query = uri.rawQuery?.split('&')?.associate { it.substringBefore('=') to it.substringAfter('=', "") } ?: return false
    return query["X-Amz-Algorithm"] == "AWS4-HMAC-SHA256" &&
        query["X-Amz-Expires"]?.toLongOrNull() in 1L..604800L &&
        query["X-Amz-Signature"]?.matches(Regex("[a-fA-F0-9]{64}")) == true
}

internal suspend fun downloadCanvasPdf(context: Context, course: String, id: String, metadata: JsonObject, bearer: String):
    ApiResult<List<DocumentSection>> = withContext(Dispatchers.IO) {
    val link = metadata.toFileLink()
    if (link == null || link.id != id || !link.isPdf()) return@withContext pdfError("pdf_access")
    if ((metadata.fileField("size")?.toLongOrNull() ?: 0) > MAX_PDF_BYTES) return@withContext pdfError("document_too_large")
    val origin = URI.create(CANVAS_WEB)
    val given = try { metadata.fileField("url")?.let(origin::resolve) } catch (_: IllegalArgumentException) { null }
    var uri = given?.takeIf { schoolDownload(it, course, id) || signedSchoolStorage(it) }
        ?: origin.resolve("/files/$id/download?download_frd=1")
    try {
        repeat(4) {
            val atSchool = schoolDownload(uri, course, id)
            if (!atSchool && !signedSchoolStorage(uri)) return@withContext pdfError("pdf_access")
            val connection = uri.toURL().openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.requestMethod = "GET"
                connection.useCaches = false
                connection.connectTimeout = 12_000
                connection.readTimeout = 20_000
                if (atSchool) connection.setRequestProperty("Authorization", "Bearer $bearer")
                connection.setRequestProperty("Accept", "application/pdf, application/octet-stream")
                when (val status = connection.responseCode) {
                    in listOf(301, 302, 303, 307, 308) -> {
                        val location = connection.getHeaderField("Location") ?: return@withContext pdfError("pdf_access")
                        val next = try { uri.resolve(location) } catch (_: IllegalArgumentException) { return@withContext pdfError("pdf_access") }
                        // Never reattach a credential after crossing to the signed object store.
                        if (!atSchool && !signedSchoolStorage(next)) return@withContext pdfError("pdf_access")
                        uri = next
                    }
                    200 -> {
                        if (connection.contentLengthLong > MAX_PDF_BYTES) return@withContext pdfError("document_too_large")
                        return@withContext readPdfDocument(context) { connection.inputStream }
                    }
                    401 -> return@withContext if (atSchool) canvasHttpUnauthorized() else pdfError("pdf_access")
                    403, 404 -> return@withContext pdfError("pdf_access")
                    else -> return@withContext ApiResult.Failure(ApiErrorCode.SOURCE_UNAVAILABLE, status >= 500, "pdf_unavailable")
                }
            } finally {
                connection.disconnect()
            }
        }
        pdfError("pdf_access")
    } catch (_: IOException) {
        ApiResult.Failure(ApiErrorCode.NETWORK, true, "pdf_unavailable")
    }
}
