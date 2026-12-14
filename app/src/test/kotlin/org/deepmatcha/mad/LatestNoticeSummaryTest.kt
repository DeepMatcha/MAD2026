package org.deepmatcha.mad

import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.deepmatcha.mad.contract.Provider
import org.deepmatcha.mad.contract.Resource
import org.deepmatcha.mad.contract.ResourceKind
import org.deepmatcha.mad.contract.SchoolRepository
import org.deepmatcha.mad.contract.SourceRef
import org.deepmatcha.mad.demo.DemoMadDependencies
import org.junit.Assert.*
import org.junit.Test

class LatestNoticeSummaryTest {
    private val sample = DemoMadDependencies.create().school
    private val courses = runBlocking { sample.observeCourses().first().take(2) }
    private val available = MutableStateFlow(courses)
    private val groups = courses.associate { it.id to MutableStateFlow(emptyList<Resource>()) }
    private val school = object : SchoolRepository by sample {
        override fun observeCourses() = available
        override fun observeResources(courseId: String, kinds: Set<ResourceKind>?): MutableStateFlow<List<Resource>> {
            assertEquals(setOf(ResourceKind.NOTICE), kinds)
            return groups.getValue(courseId)
        }
    }
    private val entries = ConcurrentHashMap<Triple<String, String, String>, NoticeSummaryLine>()
    private val cache = object : LatestNoticeCache {
        override suspend fun read(owner: String, noticeId: String, fingerprint: String) =
            entries[Triple(owner, noticeId, fingerprint)]
        override suspend fun write(owner: String, noticeId: String, fingerprint: String, line: NoticeSummaryLine) {
            entries[Triple(owner, noticeId, fingerprint)] = line
        }
    }

    private fun notice(id: String, course: Int, posted: Long?, edited: Long?, body: String = "본문") = Resource(
        id = id, courseId = courses[course].id, kind = ResourceKind.NOTICE, title = "공지 $id", contentText = body,
        source = SourceRef(Provider.SCHOOL, id, null, edited?.let(Instant::ofEpochSecond)), fileInfo = null,
        publishedAt = posted?.let(Instant::ofEpochSecond),
    )

    private suspend fun LatestNoticeSummary.ready(owner: String = "demo") =
        withTimeout(5_000) { observe(owner).filterIsInstance<LatestNoticeState.Ready>().first().brief }

    @Test fun newestPublicationWinsAcrossCoursesAndMissingPublicationUsesLastUpdate() = runBlocking {
        val a = notice("a", 0, posted = 100, edited = 999)
        val b = notice("b", 1, posted = null, edited = 200, body = "<p>시험 안내</p><script>비공개</script>")
        groups.getValue(a.courseId).value = listOf(a, a.copy(id = "task", kind = ResourceKind.ASSIGNMENT))
        groups.getValue(b.courseId).value = listOf(b, b.copy(id = "unknown", source = b.source.copy(remoteUpdatedAt = null)))
        val coordinator = LatestNoticeSummary(school, cache, { input ->
            NoticeSummaryLine(input.contentText.orEmpty(), NoticeSummaryOrigin.ON_DEVICE)
        })
        val result = coordinator.ready()
        assertEquals("b", result.noticeId)
        assertEquals("시험 안내", result.line.text)
        available.value = courses.take(1)
        assertEquals("a", coordinator.ready().noticeId)
        available.value = emptyList()
        assertEquals(LatestNoticeState.Empty, withTimeout(5_000) { coordinator.observe("demo").first() })
    }

    @Test fun cacheReuseRequiresSameOwnerInputAndEngineProfile() = runBlocking {
        val n = notice("a", 0, 20, 30)
        groups.getValue(n.courseId).value = listOf(n)
        var calls = 0
        fun coordinator(profile: String = "p") = LatestNoticeSummary(school, cache, {
            calls++
            NoticeSummaryLine("요약 $calls", NoticeSummaryOrigin.PERSONAL_SERVER)
        }, profile)
        assertEquals("요약 1", coordinator().ready().line.text)
        assertEquals("요약 1", coordinator().ready().line.text)
        assertEquals("요약 2", coordinator().ready("other").line.text)
        groups.getValue(n.courseId).value = listOf(n.copy(contentText = "수정된 본문"))
        assertEquals("요약 3", coordinator().ready().line.text)
        assertEquals("요약 4", coordinator("new-profile").ready().line.text)
        groups.getValue(n.courseId).value = listOf(n.copy(title = "수정된 제목", contentText = "수정된 본문"))
        assertEquals("요약 5", coordinator("new-profile").ready().line.text)
    }

    @Test fun onlyUncachedGenerationsShowProgressAndTheirEvidenceComesFromTheCleanBody() = runBlocking {
        val n = notice("x", 0, 1, 1, "<p>New date.</p><script>hidden()</script>")
        groups.getValue(n.courseId).value = listOf(n)
        var calls = 0
        val summary = LatestNoticeSummary(school, cache, {
            calls++
            NoticeSummaryLine("Rescheduled.", NoticeSummaryOrigin.PERSONAL_SERVER, evidence = 0..8)
        }, activeProvider = SummaryProvider.SERVER)
        val states = withTimeout(5_000) { summary.observe("sample").take(2).toList() }
        assertEquals(LatestNoticeState.Generating("sample", n.courseId, n.title, SummaryProvider.SERVER), states.first())
        val brief = (states.last() as LatestNoticeState.Ready).brief
        assertFalse(brief.fromCache)
        assertEquals("New date.", brief.body)
        val cached = withTimeout(5_000) { summary.observe("sample").first() } as LatestNoticeState.Ready
        assertEquals(brief.copy(fromCache = true), cached.brief)
        assertEquals(1, calls)
    }

    @Test fun transientExcerptIsRetriedOnNextCollection() = runBlocking {
        val n = notice("a", 0, 20, 30)
        groups.getValue(n.courseId).value = listOf(n)
        var attempts = 0
        val coordinator = LatestNoticeSummary(school, cache, {
            if (++attempts == 1) NoticeSummaryLine("본문", NoticeSummaryOrigin.EXCERPT, cacheable = false)
            else NoticeSummaryLine("생성된 요약", NoticeSummaryOrigin.ON_DEVICE)
        })
        assertEquals(NoticeSummaryOrigin.EXCERPT, coordinator.ready().line.origin)
        assertTrue(entries.isEmpty())
        assertEquals(NoticeSummaryOrigin.ON_DEVICE, coordinator.ready().line.origin)
        assertEquals(1, entries.size)
    }

    @Test fun replacingLatestNoticeCancelsSupersededGeneration() = runBlocking {
        val a = notice("a", 0, 1, 1)
        val b = notice("b", 0, 2, 2)
        val items = groups.getValue(a.courseId)
        items.value = listOf(a)
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val coordinator = LatestNoticeSummary(school, cache, { input ->
            if (input.id == a.id) {
                started.complete(Unit)
                try { awaitCancellation() } finally { cancelled.complete(Unit) }
            }
            NoticeSummaryLine("새 공지", NoticeSummaryOrigin.ON_DEVICE)
        })
        val result = async { coordinator.ready() }
        withTimeout(5_000) { started.await() }
        items.value = listOf(a, b)
        assertEquals(b.id, result.await().noticeId)
        assertTrue(cancelled.isCompleted)
        assertEquals(listOf(b.id), entries.keys.map { it.second })
    }

    @Test fun foregroundRequestFinishesWithoutStartingChangedNoticeWhileStopped() = runBlocking {
        val a = notice("a", 0, 1, 1)
        val b = notice("b", 0, 2, 2)
        val items = groups.getValue(a.courseId)
        items.value = listOf(a)
        val foreground = MutableStateFlow(true)
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val coordinator = LatestNoticeSummary(school, cache, { input ->
            if (input.id == a.id) {
                started.complete(Unit)
                finish.await()
            }
            NoticeSummaryLine(input.id, NoticeSummaryOrigin.ON_DEVICE)
        })
        val result = async {
            coordinator.observe("demo", foreground).filterIsInstance<LatestNoticeState.Ready>().first()
        }
        withTimeout(5_000) { started.await() }
        foreground.value = false
        items.value = listOf(a, b)
        finish.complete(Unit)
        assertEquals(a.id, withTimeout(5_000) { result.await() }.brief.noticeId)
        assertEquals(listOf(a.id), entries.keys.map { it.second })
        foreground.value = true
        assertEquals(b.id, coordinator.ready().noticeId)
    }

    @Test fun syncingSeveralCoursesSelectsOnlyTheFinalNotice() = runBlocking {
        val foreground = MutableStateFlow(true)
        val idle = MutableStateFlow(true)
        val ids = Channel<String>(Channel.UNLIMITED)
        val first = notice("first", 0, 10, 10)
        val intermediate = notice("intermediate", 0, 20, 20)
        val latest = notice("latest", 1, 30, 30)
        groups.getValue(first.courseId).value = listOf(first)
        val summary = LatestNoticeSummary(school, cache, { input ->
            ids.send(input.id)
            NoticeSummaryLine(input.id, NoticeSummaryOrigin.ON_DEVICE)
        })
        val observer = launch { summary.observe("demo", foreground, idle).collect {} }
        try {
            withTimeout(5_000) {
                assertEquals(first.id, ids.receive())
                idle.value = false
                available.subscriptionCount.first { it == 0 }
                groups.getValue(first.courseId).value = listOf(intermediate)
                groups.getValue(latest.courseId).value = listOf(latest)
                idle.value = true
                assertEquals(latest.id, ids.receive())
                assertTrue(ids.tryReceive().isFailure)
            }
        } finally {
            observer.cancel()
        }
    }
}
