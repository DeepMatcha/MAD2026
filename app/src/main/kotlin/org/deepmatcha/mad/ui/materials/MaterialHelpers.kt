package org.deepmatcha.mad.ui.materials

import org.deepmatcha.mad.contract.FileInfo
import org.deepmatcha.mad.contract.Resource
import org.deepmatcha.mad.contract.ResourceKind
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

internal val MaterialKstZone: ZoneId = ZoneId.of("Asia/Seoul")

internal val MaterialResourceKinds: Set<ResourceKind> = setOf(
    ResourceKind.NOTICE,
    ResourceKind.FILE,
    ResourceKind.LECTURE,
)

private val UpdatedDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)

internal data class MaterialSection(
    val kind: ResourceKind,
    val title: String,
    val items: List<Resource>,
)

internal fun materialKindLabel(kind: ResourceKind): String = when (kind) {
    ResourceKind.NOTICE -> "Notice"
    ResourceKind.FILE -> "File"
    ResourceKind.LECTURE -> "Lecture"
    ResourceKind.ASSIGNMENT -> "Assignment"
    ResourceKind.OTHER -> "Material"
}

internal fun formatFileSize(sizeBytes: Long?): String? {
    if (sizeBytes == null || sizeBytes < 0L) return null
    if (sizeBytes < 1024L) return "$sizeBytes B"
    val kb = (sizeBytes / 1024.0).roundToLong()
    if (sizeBytes < 1024L * 1024L) {
        return if (kb >= 1024L) "1.0 MB" else "$kb KB"
    }
    val mb = sizeBytes / (1024.0 * 1024.0)
    if (sizeBytes < 1024L * 1024L * 1024L) {
        return String.format(Locale.ENGLISH, "%.1f MB", mb)
    }
    val gb = sizeBytes / (1024.0 * 1024.0 * 1024.0)
    return String.format(Locale.ENGLISH, "%.1f GB", gb)
}

internal fun extractFileExtension(fileInfo: FileInfo?): String? {
    if (fileInfo == null) return null
    val name = fileInfo.name?.trim().orEmpty()
    val dotIndex = name.lastIndexOf('.')
    if (dotIndex in 1 until name.lastIndex) {
        val ext = name.substring(dotIndex + 1).trim()
        if (ext.length in 1..10 && ext.all { it.isLetterOrDigit() }) {
            return ext.uppercase(Locale.ENGLISH)
        }
    }
    val mime = fileInfo.mimeType?.trim()?.lowercase(Locale.ENGLISH) ?: return null
    return when (mime) {
        "application/pdf" -> "PDF"
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> "PPTX"
        "application/vnd.ms-powerpoint" -> "PPT"
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "DOCX"
        "application/msword" -> "DOC"
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "XLSX"
        "application/vnd.ms-excel" -> "XLS"
        "application/zip", "application/x-zip-compressed" -> "ZIP"
        "text/plain" -> "TXT"
        else -> {
            val subtype = mime.substringAfter('/', missingDelimiterValue = "")
            if (subtype.length in 1..8 && subtype.all { it.isLetterOrDigit() }) {
                subtype.uppercase(Locale.ENGLISH)
            } else {
                null
            }
        }
    }
}

internal fun formatResourceSubtitle(resource: Resource): String? = when (resource.kind) {
    ResourceKind.NOTICE -> {
        resource.contentText
            ?.lineSequence()
            ?.map { it.trim() }
            ?.firstOrNull { it.isNotEmpty() }
            ?: "No content"
    }
    ResourceKind.FILE -> {
        val fileInfo = resource.fileInfo
        val name = fileInfo?.name?.trim()?.takeIf { it.isNotEmpty() }
        val size = formatFileSize(fileInfo?.sizeBytes)
        val ext = extractFileExtension(fileInfo)
        listOfNotNull(name, size, ext)
            .takeIf { it.isNotEmpty() }
            ?.joinToString(" · ")
    }
    ResourceKind.LECTURE -> {
        resource.contentText
            ?.lineSequence()
            ?.map { it.trim() }
            ?.firstOrNull { it.isNotEmpty() }
    }
    else -> resource.contentText?.trim()?.takeIf { it.isNotEmpty() }
}

internal fun formatMaterialUpdatedDate(
    updatedAt: Instant?,
    zone: ZoneId = MaterialKstZone,
): String? {
    if (updatedAt == null) return null
    val formatted = updatedAt.atZone(zone).format(UpdatedDateFormatter)
    return "Updated $formatted"
}

internal fun groupAndSortMaterials(resources: List<Resource>): List<MaterialSection> {
    val comparator = Comparator<Resource> { a, b ->
        val timeA = a.source.remoteUpdatedAt
        val timeB = b.source.remoteUpdatedAt
        when {
            timeA == null && timeB == null -> 0
            timeA == null -> 1
            timeB == null -> -1
            else -> timeB.compareTo(timeA)
        }
    }

    val sections = listOf(
        ResourceKind.NOTICE to "Notices",
        ResourceKind.FILE to "Files",
        ResourceKind.LECTURE to "Lectures",
    )

    return sections.mapNotNull { (kind, title) ->
        val items = resources
            .filter { it.kind == kind }
            .sortedWith(comparator)
        if (items.isEmpty()) null else MaterialSection(kind = kind, title = title, items = items)
    }
}
