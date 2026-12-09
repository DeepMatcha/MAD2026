package org.deepmatcha.mad.backend.school.canvas

import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.deepmatcha.mad.backend.CanvasSchoolBackend
import org.deepmatcha.mad.backend.ai.PersonalServerClient
import org.deepmatcha.mad.backend.ai.PersonalServerConfig
import org.deepmatcha.mad.backend.ai.PersonalServerResponse
import org.deepmatcha.mad.backend.ai.answerCanvasQuestion
import org.deepmatcha.mad.backend.school.awaitSchoolSync
import org.deepmatcha.mad.contract.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CanvasQuestionSourceTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun cacheIsEligibleOnlyAfterSuccessfulFetchStartedSinceQuestionAndLocalCompleteIsIndependent() = runBlocking {
        var assignments = 0
        var fail = false
        var roster = 0
        val canvas = CanvasClient({ "fixture" }, CanvasTransport { uri, _ ->
            when (uri.path) {
                "/api/v1/courses" -> {
                    roster++
                    CanvasResponse(200, """[{"id":100,"name":"합성","term":{"start_at":"2000-01-01","end_at":"2100-01-01"}}]""")
                }
                "/api/v1/courses/100/assignments" -> {
                    assignments++
                    if (fail) CanvasResponse(503, "{}") else CanvasResponse(200, """[
                        {"id":1,"name":"known","submission":{"workflow_state":"unsubmitted"}},
                        {"id":2,"name":"unknown"},{"id":3,"name":"done","submission":{"workflow_state":"submitted"}}]""")
                }
                else -> error("Unexpected fixture route ${uri.path}")
            }
        })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val backend = CanvasSchoolBackend.open(temp.newFolder().resolve("questions.json"), scope, canvas)
            val requestedAt = Instant.now()
            val course = (backend.refreshCourses() as ApiResult.Success).data.single()
            val source = backend.questionSource
            assertEquals(listOf(course), (source.courses(requestedAt) as ApiResult.Success).data)
            assertEquals(1, roster)
            backend.sync.awaitSchoolSync(listOf(course.id))
            assertEquals(1, assignments)
            val task = backend.school.observeAssignments(course.id).first().single { it.title == "known" }
            backend.school.setUserCompleted(task.id, true)
            val values = (source.assignments(course, requestedAt) as ApiResult.Success).data.associate { it.title to it.submission }
            assertEquals(mapOf("known" to "미제출", "unknown" to null, "done" to "제출"), values)
            assertEquals(1, assignments)
            fail = true
            assertTrue(source.assignments(course, Instant.now().plusSeconds(1)) is ApiResult.Failure)
            assertEquals(2, assignments)
            backend.school.setCourseSyncEnabled(course.id, false)
            assertFalse(source.current(course))
            assertTrue(source.assignments(course, requestedAt) is ApiResult.Failure)
        } finally {
            scope.cancel()
        }
    }

    @Test fun omittedModuleItemsAreLoadedByCourseAndMimeIdentifiesVideoWithNonFilenameTitle() = runBlocking {
        val paths = mutableListOf<String>()
        val canvas = CanvasClient({ "fixture" }, CanvasTransport { uri, _ ->
            paths += uri.path
            when (uri.path) {
                "/api/v1/courses/100/modules" -> {
                    assertTrue(uri.query.contains("include[]=content_details"))
                    CanvasResponse(200, """[{"id":1,"name":"Week 1","items_count":2}]""")
                }
                "/api/v1/courses/100/modules/1/items" -> {
                    assertTrue(uri.query.contains("include[]=content_details"))
                    CanvasResponse(200, """[{"type":"File","content_id":12,"title":"재료 실험","content_details":{"lock_at":"2026-12-12T01:00:00Z"}},
                        {"type":"ExternalTool","title":"외부 수업","external_url":"https://never-open.example.test/launch"}]""")
                }
                "/api/v1/courses/100/files" -> CanvasResponse(200, """[{"id":12,"display_name":"fixture.mp4","content-type":"video/mp4"}]""")
                else -> error("Unexpected fixture route ${uri.path}")
            }
        })
        val rows = (canvas.fetchLectureItems("100") as ApiResult.Success).data.entries
        assertTrue(rows.first().contains("재료 실험 · Video file"))
        assertTrue(rows.first().contains("2026-12-12"))
        assertTrue(rows.last().contains("Video unverified"))
        assertFalse(rows.joinToString().contains("https"))
        assertEquals(3, paths.size)
    }

    private class DeniedFilesFixture {
        val paths = mutableListOf<String>()
        var profile = CanvasResponse(200, """{"id":41}""")
        var consent = true
        var revokeOnProfile = false
        val canvas = CanvasClient({ "fixture" }, CanvasTransport { uri, _ ->
            paths += uri.path
            when {
                uri.path.endsWith("/profile") -> {
                    if (revokeOnProfile) consent = false
                    profile
                }
                uri.path.endsWith("/courses") -> {
                    val term = """{"start_at":"2000-01-01","end_at":"2100-01-01"}"""
                    CanvasResponse(200, """[{"id":100,"name":"Alpha","term":$term},{"id":200,"name":"Beta","term":$term}]""")
                }
                uri.path.endsWith("/assignments") -> CanvasResponse(200,
                    """[{"id":1,"name":"Task","attachments":[{"id":77,"display_name":"Handout.pdf","content-type":"application/pdf"}]}]""")
                uri.path.endsWith("/discussion_topics") -> CanvasResponse(200, "[]")
                uri.path.endsWith("/modules") -> CanvasResponse(200, """[{"id":10,"name":"Week 10","items":[
                    {"type":"ExternalTool","title":"Online lesson","external_url":"https://unused.example.test/launch"},
                    {"type":"File","title":"Recording","content_id":99}]}]""")
                uri.path.endsWith("/files") -> CanvasResponse(401, "")
                else -> error("Unexpected fixture route ${uri.path}")
            }
        })
    }

    @Test fun files401AcrossCoursesChecksProfileOnceAndKeepsVisibleAttachmentsAndModuleRows() = runBlocking {
        val fixture = DeniedFilesFixture()
        val backend = CanvasSchoolBackend.open(temp.newFolder().resolve("school.json"), this, fixture.canvas, ownsProfile = { it == "41" })
        val payloads = mutableListOf<String>()
        val model = PersonalServerClient { _, _, body ->
            assertEquals("/api/v1/users/self/profile", fixture.paths.last())
            payloads += requireNotNull(body)
            ApiResult.Success(PersonalServerResponse(200, """{"choices":[{"message":{"content":"fixture"}}]}"""))
        }
        val config = PersonalServerConfig("https://model.example.test/v1", "fixture-model", "")
        val result = answerCanvasQuestion(model, config, "PDF와 동영상 목록", backend.questionSource, { true })
        assertTrue(result is ApiResult.Success)
        assertEquals(4, fixture.paths.count { it.endsWith("/files") })
        assertEquals(1, fixture.paths.count { it.endsWith("/profile") })
        val body = payloads.single()
        assertTrue(body.contains("Handout.pdf"))
        assertTrue(body.contains("Online lesson"))
        assertTrue(body.contains("Recording · File · Video unverified"))
        assertTrue(body.contains("FORBIDDEN"))
        assertFalse(body.contains("unused.example.test"))
    }

    @Test fun rejectedUnavailableChangedOrRevokedProfileStopsBeforeModelDiscoveryOrChat() = runBlocking {
        val fixture = DeniedFilesFixture()
        val backend = CanvasSchoolBackend.open(temp.newFolder().resolve("school.json"), this, fixture.canvas, ownsProfile = { it == "41" })
        val model = PersonalServerClient { _, _, _ -> error("Unexpected model request") }
        val config = PersonalServerConfig("https://model.example.test/v1", null, "")
        for ((profile, expected) in listOf(
            CanvasResponse(401, "") to ApiErrorCode.UNAUTHENTICATED,
            CanvasResponse(403, "") to ApiErrorCode.FORBIDDEN,
            CanvasResponse(503, "") to ApiErrorCode.SOURCE_UNAVAILABLE,
            CanvasResponse(200, "{}") to ApiErrorCode.PARSE_FAILED,
            CanvasResponse(200, """{"id":42}""") to ApiErrorCode.UNAUTHENTICATED,
            CanvasResponse(200, """{"id":41}""") to ApiErrorCode.CANCELLED,
        )) {
            fixture.paths.clear()
            fixture.profile = profile
            fixture.revokeOnProfile = expected == ApiErrorCode.CANCELLED
            val result = answerCanvasQuestion(model, config, "PDF와 동영상 목록", backend.questionSource, { fixture.consent })
            assertEquals(expected, (result as ApiResult.Failure).code)
            assertEquals(1, fixture.paths.count { it.endsWith("/profile") })
            assertEquals("/api/v1/users/self/profile", fixture.paths.last())
        }
    }

    @Test fun boundedModuleListIncludesMentionedWeekAndLaterModulePositions() = runBlocking {
        val modules = (1..16).joinToString(prefix = "[", postfix = "]") {
            """{"id":$it,"position":$it,"name":"Week $it","items":[{"type":"Page","title":"Lecture $it"}]}"""
        }
        val canvas = CanvasClient({ "fixture" }, CanvasTransport { _, _ -> CanvasResponse(200, modules) })
        val catalog = (canvas.fetchLectureItems("100", "2주차 강의") as ApiResult.Success).data
        assertEquals(12, catalog.entries.size)
        assertTrue(catalog.entries.first().startsWith("Week 2 ·"))
        assertTrue(catalog.entries[1].startsWith("Week 16 ·"))
        assertTrue(catalog.warnings.single().contains("Checked 12 of 16 modules"))
    }
}
