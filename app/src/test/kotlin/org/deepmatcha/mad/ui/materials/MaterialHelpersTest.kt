package org.deepmatcha.mad.ui.materials

import org.deepmatcha.mad.contract.FileInfo
import org.deepmatcha.mad.contract.Provider
import org.deepmatcha.mad.contract.Resource
import org.deepmatcha.mad.contract.ResourceKind
import org.deepmatcha.mad.contract.SourceRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class MaterialHelpersTest {

    private fun resource(
        id: String,
        kind: ResourceKind,
        title: String = "Title $id",
        contentText: String? = null,
        updatedAt: Instant? = null,
        fileInfo: FileInfo? = null,
    ): Resource = Resource(
        id = id,
        courseId = "course-1",
        kind = kind,
        title = title,
        contentText = contentText,
        source = SourceRef(
            provider = Provider.SCHOOL,
            externalId = id,
            url = null,
            remoteUpdatedAt = updatedAt,
        ),
        fileInfo = fileInfo,
    )

    @Test
    fun formatFileSizeHandlesBytesKbMbGbAndNull() {
        assertNull(formatFileSize(null))
        assertNull(formatFileSize(-1L))
        assertEquals("0 B", formatFileSize(0L))
        assertEquals("512 B", formatFileSize(512L))
        assertEquals("811 KB", formatFileSize(830_000L))
        assertEquals("2.3 MB", formatFileSize(2_457_600L))
        assertEquals("1.5 GB", formatFileSize(1_610_612_736L))
    }

    @Test
    fun formatResourceSubtitleBuildsExpectedTextPerKind() {
        val noticeWithText = resource(
            id = "n1",
            kind = ResourceKind.NOTICE,
            contentText = "\n  Midterm schedule updated.\nSecond line details."
        )
        assertEquals("Midterm schedule updated.", formatResourceSubtitle(noticeWithText))

        val noticeEmpty = resource(id = "n2", kind = ResourceKind.NOTICE, contentText = "   ")
        assertEquals("No content", formatResourceSubtitle(noticeEmpty))

        val fileFull = resource(
            id = "f1",
            kind = ResourceKind.FILE,
            fileInfo = FileInfo(
                name = "week12-transport.pdf",
                mimeType = "application/pdf",
                sizeBytes = 2_457_600L,
                remoteUpdatedAt = null,
                downloadUrl = "https://example.edu/week12.pdf",
                contentHash = null,
            )
        )
        assertEquals("week12-transport.pdf · 2.3 MB · PDF", formatResourceSubtitle(fileFull))

        val filePartial = resource(
            id = "f2",
            kind = ResourceKind.FILE,
            fileInfo = FileInfo(
                name = "notes",
                mimeType = "application/pdf",
                sizeBytes = null,
                remoteUpdatedAt = null,
                downloadUrl = null,
                contentHash = null,
            )
        )
        assertEquals("notes · PDF", formatResourceSubtitle(filePartial))

        val fileEmpty = resource(id = "f3", kind = ResourceKind.FILE, fileInfo = null)
        assertNull(formatResourceSubtitle(fileEmpty))

        val lectureWithText = resource(
            id = "l1",
            kind = ResourceKind.LECTURE,
            contentText = "Week 12 · 48 min"
        )
        assertEquals("Week 12 · 48 min", formatResourceSubtitle(lectureWithText))

        val lectureEmpty = resource(id = "l2", kind = ResourceKind.LECTURE, contentText = null)
        assertNull(formatResourceSubtitle(lectureEmpty))
    }

    @Test
    fun formatMaterialUpdatedDateUsesKstAndHandlesNull() {
        assertNull(formatMaterialUpdatedDate(null))
        // 2026-11-30T16:00:00Z == 2026-12-01 01:00 KST
        val instant = Instant.parse("2026-11-30T16:00:00Z")
        assertEquals("Updated Dec 1, 2026", formatMaterialUpdatedDate(instant))
    }

    @Test
    fun groupAndSortMaterialsOrdersSectionsHidesEmptyAndSortsNewestFirstWithNullsLast() {
        val older = Instant.parse("2026-11-20T01:00:00Z")
        val newer = Instant.parse("2026-12-01T01:00:00Z")

        val resources = listOf(
            resource("f-null", ResourceKind.FILE, updatedAt = null),
            resource("n-old", ResourceKind.NOTICE, updatedAt = older),
            resource("n-new", ResourceKind.NOTICE, updatedAt = newer),
            resource("n-null", ResourceKind.NOTICE, updatedAt = null),
            resource("f-new", ResourceKind.FILE, updatedAt = newer),
            resource("other", ResourceKind.OTHER, updatedAt = newer),
        )

        val sections = groupAndSortMaterials(resources)
        assertEquals(listOf("Notices", "Files"), sections.map { it.title })
        assertEquals(listOf("n-new", "n-old", "n-null"), sections[0].items.map { it.id })
        assertEquals(listOf("f-new", "f-null"), sections[1].items.map { it.id })
    }
}
