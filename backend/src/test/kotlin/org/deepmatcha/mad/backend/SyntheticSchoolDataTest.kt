package org.deepmatcha.mad.backend

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.deepmatcha.mad.backend.school.SchoolStore
import org.deepmatcha.mad.backend.school.SyntheticSchoolSource
import org.deepmatcha.mad.backend.school.seedSyntheticSchool
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.JobStatus
import org.deepmatcha.mad.contract.NoteKind
import org.deepmatcha.mad.contract.ResourceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SyntheticSchoolDataTest {
    @get:Rule
    val temp = TemporaryFolder()

    // 2026-12-08 in KST
    private val clock = Clock.fixed(Instant.parse("2026-12-08T03:00:00Z"), ZoneOffset.UTC)

    @Test
    fun seededBackendExposesAssignmentsNoticesFilesAndLectures() = runBlocking {
        withTimeout(10_000) {
            val file = temp.root.resolve("school.json")
            assertSuccess(SchoolStore(file).seedSyntheticSchool())
            val scope = CoroutineScope(SupervisorJob())
            try {
                val backend = SchoolBackend.open(file, SyntheticSchoolSource(clock), scope, clock)
                val jobId = assertSuccess(backend.sync.startSync())
                val job = backend.sync.observeSyncJob(jobId).first { it.state == JobStatus.SUCCEEDED }
                assertEquals(JobStatus.SUCCEEDED, job.state)

                val courses = backend.school.observeCourses().first()
                assertEquals(3, courses.size)
                val networks = courses.single { it.name == "컴퓨터 네트워크" }
                val databases = courses.single { it.name == "데이터베이스" }
                val empty = courses.single { it.name == "모바일 앱 개발" }

                val resources = backend.school.observeResources(networks.id, null).first()
                assertEquals(
                    setOf(ResourceKind.ASSIGNMENT, ResourceKind.NOTICE, ResourceKind.FILE, ResourceKind.LECTURE),
                    resources.map { it.kind }.toSet(),
                )
                resources.forEach { assertTrue(it.source.url!!.startsWith("https://example.com/")) }
                assertNotNull(resources.single { it.kind == ResourceKind.FILE }.fileInfo?.downloadUrl)

                val assignments = backend.school.observeAssignments(networks.id).first()
                val quiz = assignments.single { it.title == "Routing table quiz" }
                assertEquals(LocalDate.of(2026, 12, 11), quiz.availableAt?.date)
                assertEquals(LocalDate.of(2026, 12, 13), quiz.dueAt?.date)
                val lab = assignments.single { it.title == "Packet capture lab" }
                assertEquals(LocalDate.of(2026, 12, 3), lab.availableAt?.date)

                // Missing original links and a notice without a body
                val dbResources = backend.school.observeResources(databases.id, null).first()
                assertNull(dbResources.single { it.title == "Schema design draft" }.source.url)
                val bare = dbResources.single { it.title == "No class next Tuesday" }
                assertNull(bare.source.url)
                assertNull(bare.contentText)

                // A course with nothing in it
                assertTrue(backend.school.observeResources(empty.id, null).first().isEmpty())
                assertTrue(backend.school.observeAssignments(empty.id).first().isEmpty())

                // Files and lectures stay out of Notes; notices still appear there.
                val notes = backend.notes.observeNotes().first()
                val resourceNotes = notes.filter { it.kind == NoteKind.SCHOOL_RESOURCE }
                assertEquals(3, resourceNotes.size)
                assertTrue(resourceNotes.all { it.id.startsWith("notice:") })
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun reseedingKeepsHiddenResourcesHidden() = runBlocking {
        withTimeout(10_000) {
            val file = temp.root.resolve("school.json")
            val store = SchoolStore(file)
            assertSuccess(store.seedSyntheticSchool())
            val scope = CoroutineScope(SupervisorJob())
            try {
                val backend = SchoolBackend.open(file, SyntheticSchoolSource(clock), scope, clock)
                val course = backend.school.observeCourses().first().first()
                val target = backend.school.observeResources(course.id, setOf(ResourceKind.FILE, ResourceKind.NOTICE)).first().first()
                assertSuccess(backend.school.setSchoolItemHidden(target.id, true))
            } finally {
                scope.cancel()
            }

            val reopened = SchoolStore(file)
            assertSuccess(reopened.seedSyntheticSchool())
            val scope2 = CoroutineScope(SupervisorJob())
            try {
                val backend = SchoolBackend.open(file, SyntheticSchoolSource(clock), scope2, clock)
                val course = backend.school.observeCourses().first().first()
                val visible = backend.school.observeResources(course.id, setOf(ResourceKind.FILE, ResourceKind.NOTICE)).first()
                val all = SyntheticSchoolSource.resources(course.id, course.source.externalId!!)
                    .filter { it.kind == ResourceKind.FILE || it.kind == ResourceKind.NOTICE }
                assertEquals(all.size - 1, visible.size)
            } finally {
                scope2.cancel()
            }
        }
    }

    private fun <T> assertSuccess(result: ApiResult<T>): T = when (result) {
        is ApiResult.Success -> result.data
        is ApiResult.Failure -> throw AssertionError("Request failed with ${result.code}")
    }
}
