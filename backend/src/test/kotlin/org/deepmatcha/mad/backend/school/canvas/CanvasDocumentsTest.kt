package org.deepmatcha.mad.backend.school.canvas

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.deepmatcha.mad.backend.CanvasSchoolBackend
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.ResourceKind
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CanvasDocumentsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun optionalFilesDenialPreservesNoticesAndTypedOrResolvedAttachments() = runBlocking {
        val html = """<p>첫 문단</p><p>시험 일정은 12월 11일입니다.</p><script>hidden</script>
            <a href="/courses/100/files/99/download">자료 열기</a>
            <a href="/api/v1/files/99">중복</a>
            <a href="/courses/300/files/203">다른 강의</a>
            <a href="http://127.0.0.1/files/204">외부</a>"""
        val notice = JsonObject().apply {
            addProperty("id", 55)
            addProperty("title", "기말 공지")
            addProperty("message", html)
            addProperty("created_at", "2026-10-20T00:00:00Z")
            addProperty("posted_at", "2026-11-25T09:00:00+09:00")
            addProperty("updated_at", "2026-12-01T00:00:00Z")
            add("attachments", JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("id", 77)
                    addProperty("display_name", "수업계획.pdf")
                    addProperty("content-type", "application/pdf")
                })
            })
        }
        val calls = mutableListOf<String>()
        var allowListing = false
        val client = CanvasClient({ "test-bearer" }, CanvasTransport { uri, credential ->
            assertEquals("test-bearer", credential)
            assertEquals("eclass3.cau.ac.kr", uri.host)
            calls += uri.path
            when (uri.path) {
                "/api/v1/courses" -> CanvasResponse(200,
                    """[{"id":100,"name":"합성 과목","term":{"start_at":"2000-01-01","end_at":"2100-01-01"}}]""")
                "/api/v1/courses/100/discussion_topics" -> CanvasResponse(200, "[$notice]")
                "/api/v1/courses/100/files" -> if (allowListing) CanvasResponse(200,
                    """[{"id":101,"content-type":"application/pdf","display_name":"추가.pdf"},{"id":77,"content-type":"application/pdf","display_name":"수업계획.pdf"}]""")
                    else CanvasResponse(401, "{}")
                "/api/v1/files/99" -> CanvasResponse(200, """{"id":99,"content-type":"application/pdf","display_name":"시험.pdf"}""")
                else -> error("unexpected synthetic request: ${uri.path}")
            }
        })
        val file = temp.newFolder().resolve("catalog.json")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val backend = CanvasSchoolBackend.open(file, scope, client)
            val course = (backend.refreshCourses() as ApiResult.Success).data.single().id
            assertTrue(backend.refreshNotices(course) is ApiResult.Success)
            assertTrue(backend.refreshDocuments(course) is ApiResult.Success)
            val callsAfterRefresh = calls.size
            val docs = (backend.school.listDocuments(course) as ApiResult.Success).data
            assertEquals(setOf("기말 공지","시험.pdf","수업계획.pdf"), docs.map { it.title }.toSet())
            val noticeDoc = docs.single { it.kind == ResourceKind.NOTICE }
            val body = (backend.school.readDocument(noticeDoc.id) as ApiResult.Success).data.single()
            assertNull(body.page)
            assertTrue(body.text.contains("첫 문단\n시험 일정"))
            assertFalse(body.text.contains("hidden"))
            assertEquals(body.text.length, noticeDoc.textLength)
            val reopened = CanvasSchoolBackend.open(file, scope, client)
            val reopenedNotice = (reopened.school.getResource(noticeDoc.id) as ApiResult.Success).data
            assertEquals(html, reopenedNotice.contentText)
            val noticeNote = reopened.notes.observeNotes(folderId = course).first().single()
            assertEquals(body.text, noticeNote.body)
            assertEquals(noticeNote, (reopened.notes.getNote(noticeNote.id) as ApiResult.Success).data)
            assertEquals(Instant.parse("2026-11-25T00:00:00Z"), reopenedNotice.publishedAt)
            assertEquals(Instant.parse("2026-12-01T00:00:00Z"), reopenedNotice.source.remoteUpdatedAt)
            assertEquals(docs, (reopened.school.listDocuments(course) as ApiResult.Success).data)
            assertEquals(callsAfterRefresh, calls.size)
            assertFalse(file.readText().contains("test-bearer"))

            // The previous release stored HTML but had no PDF index or typed attachment fields.
            val legacyFile = temp.newFolder().resolve("legacy.json")
            val old = JsonParser.parseString(file.readText()).asJsonObject
            val planner = old.getAsJsonObject("state").getAsJsonObject("planner")
            planner.remove("pdfIndexes")
            planner.getAsJsonObject("notices").entrySet().forEach {
                it.value.asJsonObject.remove("attachments")
                it.value.asJsonObject.remove("publishedAt")
            }
            legacyFile.writeText(old.toString())
            val migrated = CanvasSchoolBackend.open(legacyFile, scope, client)
            assertNull((migrated.school.getResource(noticeDoc.id) as ApiResult.Success).data.publishedAt)
            val legacyDocs = (migrated.school.listDocuments(course) as ApiResult.Success).data
            assertEquals(listOf(noticeDoc), legacyDocs)
            assertEquals(callsAfterRefresh, calls.size)
            assertTrue(migrated.refreshDocuments(course) is ApiResult.Success)
            assertTrue((migrated.school.listDocuments(course) as ApiResult.Success).data.any { it.id == "pdf:$course:99" })

            notice.remove("posted_at")
            assertTrue(backend.refreshNotices(course) is ApiResult.Success)
            assertNull((backend.school.getResource(noticeDoc.id) as ApiResult.Success).data.publishedAt)

            allowListing = true
            assertTrue(backend.refreshDocuments(course) is ApiResult.Success)
            val listed = (backend.school.listDocuments(course) as ApiResult.Success).data
            assertEquals(1, listed.count { it.id == "pdf:$course:77" })
            assertTrue(listed.any { it.id == "pdf:$course:101" })
            allowListing = false
            assertTrue(backend.refreshDocuments(course) is ApiResult.Success)
            assertEquals(docs, (backend.school.listDocuments(course) as ApiResult.Success).data)
            assertTrue(backend.school.readDocument("pdf:$course:101") is ApiResult.Failure)
            assertTrue(backend.school.setSchoolItemHidden(noticeDoc.id, true) is ApiResult.Success)
            assertTrue((backend.school.listDocuments(course) as ApiResult.Success).data.isEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun credentialsAndRedirectsAreBoundToTheSchoolAndExactFile() {
        val origin = "https://eclass3.cau.ac.kr"
        fun allowed(url: String) = schoolDownload(URI.create(url), "100", "99")
        assertTrue(allowed("$origin/files/99/download?download_frd=1"))
        assertTrue(allowed("$origin/courses/100/files/99/download?verifier=fixture"))
        listOf("$origin/files/98/download", "$origin/courses/200/files/99/download",
            "$origin/files/99/download?_method=PUT", "$origin/files/99/download?verifier=abc%0d%0a",
            "$origin:9443/files/99/download", "http://eclass3.cau.ac.kr/files/99/download",
            "https://eclass3.cau.ac.kr.example.org/files/99/download",
            "https://eclass3.cau.ac.kr@127.0.0.1/files/99/download").forEach { assertFalse(it, allowed(it)) }
        val signed = "https://kr.object.gov-ncloudstorage.com/school/object.pdf?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Expires=600&X-Amz-Signature=" + "0".repeat(64)
        assertTrue(signedSchoolStorage(URI.create(signed)))
        assertFalse(allowed(signed))
        for (unsafe in listOf(signed.replace("600", "0"), signed.dropLast(1), signed.replace("https:", "http:"),
            signed.replace("ncloudstorage.com", "ncloudstorage.com.example.org"), signed.replace("/school/", "/school/../"),
            signed.replace("kr.object.gov-ncloudstorage.com","127.0.0.1")))
            assertFalse(unsafe, signedSchoolStorage(URI.create(unsafe)))
    }
}
