package org.deepmatcha.mad.backend.ai

import com.google.gson.JsonParser
import java.time.LocalDate
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.deepmatcha.mad.contract.*
import org.deepmatcha.mad.demo.DemoMadDependencies
import org.junit.Assert.*
import org.junit.Test

class SchoolCacheResearchTest {
    private val config = PersonalServerConfig("https://model.example.test/v1", "fixture", "")
    private val source = SourceRef(Provider.SCHOOL, "synthetic-id", "https://example.test/private?key=local-only", null)

    @Test fun namedCourseOutsideFirstBatchSuppliesNoticeAndReadableCitation() = runBlocking {
        val target = course("Zeta Robotics")
        val otherCourses = (1..45).map { course("Course " + it) }
        val resources = listOf(
            Resource("notice", target.id, ResourceKind.NOTICE, "Workshop", "Meet at 10:00.", source, null),
            Resource("file", target.id, ResourceKind.FILE, "Handout", "Different file contents", source, null),
            Resource("other", "inactive-account", ResourceKind.NOTICE, "Unrelated", "Secret from other cache", source, null)
        )
        val repository = repository(otherCourses + target, resources = resources)
        val observations = mutableListOf<String>()
        val model = PersonalServerClient { _, _, request ->
            val messages = JsonParser.parseString(request).asJsonObject.getAsJsonArray("messages")
            observations += messages.last().asJsonObject["content"].asString
            when (observations.size) {
                1 -> toolCall()
                else -> answer("Meet at 10:00. /documents/1 https://hallucinated.example/reference")
            }
        }
        val result = (runSchoolResearch(model, config, "Zeta Robotics Workshop 공지", repository) as ApiResult.Success).data
        assertEquals(listOf("Zeta Robotics · 공지 · Workshop"), result.sources)
        assertTrue(result.answer.contains(result.sources.single()))
        assertFalse(result.answer.contains("https://"))
        assertFalse(result.answer.contains("/documents/"))
        assertTrue(observations.first().contains("Handout"))
        assertFalse(observations.first().contains("Meet at 10:00."))
        assertTrue(observations.last().contains("Meet at 10:00."))
        assertFalse(observations.joinToString().contains("local-only"))
        assertFalse(observations.joinToString().contains("Secret from other cache"))
        assertFalse(observations.joinToString().contains("Different file contents"))
    }

    @Test fun assignmentEvidenceIncludesDeadlineAndOmitsHiddenDuplicateAndForeignItems() = runBlocking {
        val course = course("Methods")
        val task = Assignment("work", course.id, "Paper", "Discuss an example.", null, "Canvas", null, null,
            KstMoment(LocalDate.of(2027, 1, 15), null), false, true, false, source)
        val duplicate = Resource(task.id, course.id, ResourceKind.ASSIGNMENT, "Duplicate", "Do not send", source, null)
        val repository = repository(listOf(course), listOf(task, task.copy(id = "hidden", title = "Hidden", hidden = true),
            task.copy(id = "foreign", courseId = "unknown", title = "Foreign")), listOf(duplicate))
        val sent = mutableListOf<String>()
        val model = PersonalServerClient { _, _, request ->
            sent += requireNotNull(request)
            if (sent.size == 1) toolCall() else answer("January 15")
        }
        val result = (runSchoolResearch(model, config, "Paper due date", repository) as ApiResult.Success).data
        assertEquals(listOf("Methods · 과제 · Paper"), result.sources)
        assertTrue(sent.last().contains("2027-01-15"))
        assertTrue(sent.last().contains("Canvas"))
        assertTrue(sent.last().contains("완료: 예"))
        for (unexpected in listOf("Duplicate", "Hidden", "Foreign", "local-only")) {
            assertFalse(sent.last().contains(unexpected))
        }
    }

    @Test fun emptyCacheDoesNotContactModelAndUnopenedSourcesCannotSupportAnAnswer() = runBlocking {
        val course = course("Methods")
        val model = PersonalServerClient { _, _, _ -> error("empty cache contacted model") }
        val empty = runSchoolResearch(model, config, "Any test?", repository(listOf(course)))
        assertEquals("school_cache_empty", (empty as ApiResult.Failure).detail)

        val notice = Resource("notice", course.id, ResourceKind.NOTICE, "Notice", "Text.", source, null)
        val answerOnly = PersonalServerClient { _, _, _ -> answer("Ungrounded answer") }
        val noEvidence = runSchoolResearch(answerOnly, config, "Any test?", repository(listOf(course), resources = listOf(notice)))
        assertEquals("school_research_no_evidence", (noEvidence as ApiResult.Failure).detail)
    }

    private fun course(name: String) = Course(name, name, source, true, SyncStatus(SyncState.IDLE, null, null, null))

    private fun repository(courses: List<Course>, assignments: List<Assignment> = emptyList(), resources: List<Resource> = emptyList()) =
        object : SchoolRepository by DemoMadDependencies.create().school {
            override fun observeCourses() = flowOf(courses)
            override fun observeAssignments(courseId: String?, includeCompleted: Boolean, includeHidden: Boolean) =
                flowOf(assignments)
            override fun observeResources(courseId: String, kinds: Set<ResourceKind>?) =
                flowOf(resources.filter { it.courseId == courseId })
        }

    private fun toolCall() = response("""{"finish_reason":"tool_calls","message":{"content":null,"tool_calls":[
        {"id":"1","type":"function","function":{"name":"open_link","arguments":"{\"linkId\":\"L1\"}"}}]}}""")
    private fun answer(text: String) = response("""{"finish_reason":"stop","message":{"content":"$text"}}""")
    private fun response(choice: String) = ApiResult.Success(PersonalServerResponse(200, """{"choices":[$choice]}"""))
}
