package org.deepmatcha.mad.backend

import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.deepmatcha.mad.backend.ai.AnalysisSecrets
import org.deepmatcha.mad.backend.school.canvas.CanvasResponse
import org.deepmatcha.mad.backend.school.canvas.CanvasTransport
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CanvasAccountSessionTest {
    @get:Rule val temp = TemporaryFolder()

    private val fixtureSecrets = object : AnalysisSecrets {
        override fun seal(value: String): String = Base64.getEncoder().encodeToString(value.toByteArray())
        override fun unseal(encrypted: String): String = String(Base64.getDecoder().decode(encrypted))
    }

    @Test fun rejectsMalformedIdentityAndUnverifiedCredentialBeforeSaving() = runBlocking {
        val storage = CanvasSessionStorage(temp.newFolder(), fixtureSecrets)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport = CanvasTransport { uri, token ->
            assertEquals("https://eclass3.cau.ac.kr/api/v1/users/self/profile", uri.toString())
            if (token == "fixture-shape") CanvasResponse(200, """{"id":"../1","name":"fixture"}""")
            else CanvasResponse(401, "")
        }
        try {
            val session = CanvasAccountSession(storage, scope, transport)
            session.restore()
            assertEquals(ApiErrorCode.PARSE_FAILED, (session.connectToken("fixture-shape") as ApiResult.Failure).code)
            assertEquals(ApiErrorCode.UNAUTHENTICATED, (session.connectToken("fixture-denied") as ApiResult.Failure).code)
            assertNull(session.state.value.backend)
            assertNull(storage.load())
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }

    @Test fun aCourseReturning401KeepsTheVerifiedSessionAndOtherCourses() = runBlocking {
        val storage = CanvasSessionStorage(temp.newFolder(), fixtureSecrets)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport = CanvasTransport { uri, _ ->
            when (uri.path) {
                "/api/v1/users/self/profile" -> CanvasResponse(200, """{"id":41}""")
                "/api/v1/courses" -> {
                    val term = """{"start_at":"2000-01-01","end_at":"2100-01-01"}"""
                    CanvasResponse(200, """[{"id":1,"name":"First","term":$term},{"id":2,"name":"Second","term":$term}]""")
                }
                "/api/v1/courses/1/discussion_topics" -> CanvasResponse(401, "{}")
                "/api/v1/courses/2/discussion_topics" -> CanvasResponse(200, """[{"id":5,"title":"Exam","message":"Exam schedule"}]""")
                else -> CanvasResponse(200, "[]")
            }
        }
        try {
            withTimeout(15000) {
                val session = CanvasAccountSession(storage, scope, transport)
                assertTrue(session.connectToken("fixture-first") is ApiResult.Success)
                val state = session.state.first { !it.syncing && it.backend != null }
                assertEquals(ApiErrorCode.FORBIDDEN, state.error)
                assertNotNull(storage.load())
                val school = state.backend!!.school
                val second = school.observeCourses().first().single { it.source.externalId == "2" }
                assertEquals("Exam", (school.listDocuments(second.id) as ApiResult.Success).data.single().title)
            }
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }

    @Test fun retainsCorrectAccountCacheOfflineAndClearsExpiredSession() = runBlocking {
        val storage = CanvasSessionStorage(temp.newFolder(), fixtureSecrets)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        var online = true
        var expired = false
        val transport = CanvasTransport { uri, token ->
            when {
                !online -> throw IOException("fixture offline")
                expired -> CanvasResponse(401, "")
                uri.path == "/api/v1/users/self/profile" ->
                    CanvasResponse(200, if (token == "fixture-first") """{"id":41}""" else """{"id":"42"}""")
                else -> CanvasResponse(200, "[]")
            }
        }
        try {
            withTimeout(15000) {
                val session = CanvasAccountSession(storage, scope, transport)
                assertTrue(session.connectToken("fixture-first") is ApiResult.Success)
                session.state.first { !it.syncing }
                val first = session.state.value.backend!!
                assertTrue(first.notes.createNoteFolder("first folder") is ApiResult.Success)
                assertTrue(session.connectToken("fixture-second") is ApiResult.Success)
                session.state.first { !it.syncing }
                val second = session.state.value.backend!!
                assertFalse(second.notes.observeNoteCourseSummaries().first().any { it.displayName == "first folder" })
                assertTrue(session.disconnect() is ApiResult.Success)
                assertNull(storage.load())
                assertNull(session.state.value.backend)
                assertTrue(session.connectToken("fixture-first") is ApiResult.Success)
                session.state.first { !it.syncing }
                online = false
                val reopened = CanvasAccountSession(storage, scope, transport)
                reopened.restore()
                val offline = reopened.state.first { !it.syncing }
                assertEquals(ApiErrorCode.NETWORK, offline.error)
                assertTrue(offline.backend!!.notes.observeNoteCourseSummaries().first().any { it.displayName == "first folder" })
                online = true
                expired = true
                assertEquals(ApiErrorCode.UNAUTHENTICATED, (reopened.refresh() as ApiResult.Failure).code)
                assertNull(reopened.state.value.backend)
                assertNull(storage.load())
            }
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }
}
