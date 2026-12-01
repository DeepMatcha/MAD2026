package org.deepmatcha.mad.backend.school.canvas

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import java.net.URI
import org.deepmatcha.mad.contract.Resource
import org.deepmatcha.mad.contract.SchoolFileLink
import org.jsoup.Jsoup

internal val fileNumber = Regex("[1-9][0-9]{0,19}")
private val filePath = Regex("/(?:api/v1/)?(?:courses/([1-9][0-9]{0,19})/)?files/([1-9][0-9]{0,19})(?:/(?:download|preview))?/?")
private val canvas = URI.create(CANVAS_WEB)

internal fun JsonObject.fileField(key: String): String? =
    (get(key) as? JsonPrimitive)?.asString?.trim()?.takeUnless(String::isBlank)

internal fun JsonObject.schoolFileLinks(): List<SchoolFileLink>? =
    (get("attachments") as? JsonArray)?.mapNotNull { (it as? JsonObject)?.toFileLink() }
        ?.distinctBy { it.id }?.takeIf { it.isNotEmpty() }

internal fun JsonObject.toFileLink(): SchoolFileLink? {
    val id = fileField("id")?.takeIf(fileNumber::matches) ?: return null
    if (listOf("hidden_for_user", "locked_for_user").any { fileField(it) == "true" }) return null
    return SchoolFileLink(id, fileField("display_name") ?: fileField("filename"),
        fileField("content-type") ?: fileField("content_type"))
}

internal fun SchoolFileLink.isPdf(): Boolean = mimeType?.substringBefore(';')?.equals("application/pdf", true) == true ||
    (mimeType.isNullOrBlank() || mimeType.equals("application/octet-stream", true)) && name?.endsWith(".pdf", true) == true

internal fun Resource.canvasFileLinks(externalCourse: String): List<SchoolFileLink> {
    val links = linkedMapOf<String, SchoolFileLink>()
    attachments.orEmpty().forEach { if (fileNumber.matches(it.id)) links[it.id] = it }
    val html = contentText ?: return links.values.toList()
    if (!html.contains("files/", ignoreCase = true)) return links.values.toList()
    val fragment = Jsoup.parseBodyFragment(html)
    for (node in fragment.select("a[href], a[data-api-endpoint]")) {
        for (attribute in listOf("data-api-endpoint", "href")) {
            val value = node.attr(attribute).trim()
            if (value.isEmpty()) continue
            val uri = try { canvas.resolve(value) } catch (_: IllegalArgumentException) { continue }
            if (!isCanvasOrigin(uri) || uri.rawPath != uri.path || uri.normalize().rawPath != uri.rawPath) continue
            val path = filePath.matchEntire(uri.rawPath) ?: continue
            val owner = path.groupValues[1]
            if (owner.isNotEmpty() && owner != externalCourse) continue
            val id = path.groupValues[2]
            links.putIfAbsent(id, SchoolFileLink(id, node.attr("title").ifBlank { node.text() }.take(320), null))
        }
    }
    return links.values.toList()
}

internal fun isCanvasOrigin(uri: URI): Boolean =
    uri.scheme.equals("https", true) && uri.host.equals(canvas.host, true) && uri.port in setOf(-1, 443) &&
        uri.rawUserInfo == null && uri.rawFragment == null
