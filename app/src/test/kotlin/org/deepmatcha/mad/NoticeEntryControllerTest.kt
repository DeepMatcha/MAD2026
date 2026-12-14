package org.deepmatcha.mad

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.deepmatcha.mad.demo.DemoMadDependencies
import org.junit.Assert.*
import org.junit.Test

class NoticeEntryControllerTest {
    private val school = DemoMadDependencies.create().school
    private val first = NoticeSession("user-a", school)
    private val second = NoticeSession("user-b", school)

    private class Request(val owner: String) {
        val updates = Channel<LatestNoticeState>(Channel.UNLIMITED)
        val stopped = CompletableDeferred<Unit>()
    }

    private class App {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val sessions = MutableStateFlow<NoticeSession?>(null)
        val foreground = MutableStateFlow(false)
        val revisions = MutableStateFlow(0)
        val requests = Channel<Request>(Channel.UNLIMITED)
        val controller = NoticeEntryController(scope, sessions, foreground, revisions) { session ->
            flow {
                val request = Request(session.owner)
                requests.send(request)
                try {
                    for (update in request.updates) emit(update)
                } finally {
                    request.stopped.complete(Unit)
                }
            }
        }
        suspend fun next() = withTimeout(5_000) { requests.receive() }
        suspend fun await(state: LatestNoticeState) =
            withTimeout(5_000) { controller.state.first { it == state } }
    }

    private fun ready(owner: String) = LatestNoticeState.Ready(
        owner,
        LatestNoticeBrief("id", "course", "공지", NoticeSummaryLine(owner, NoticeSummaryOrigin.ON_DEVICE))
    )

    @Test fun backgroundDoesNotStartWorkAndInFlightResultCanFinishWhileStopped() = runBlocking {
        val app = App()
        try {
            app.sessions.value = first
            assertTrue(app.requests.tryReceive().isFailure)
            app.foreground.value = true
            val request = app.next()
            val generating = LatestNoticeState.Generating(first.owner, "course", "Notice", SummaryProvider.SERVER)
            request.updates.send(generating)
            app.await(generating)
            app.foreground.value = false
            assertFalse(request.stopped.isCompleted)
            request.updates.send(ready(first.owner))
            app.await(ready(first.owner))
            withTimeout(5_000) { request.stopped.await() }
            assertTrue(app.requests.tryReceive().isFailure)
            app.foreground.value = true
            assertEquals(first.owner, app.next().owner)
        } finally {
            app.scope.cancel()
        }
    }

    @Test fun returningWhileSameRequestIsActiveReusesIt() = runBlocking {
        val app = App()
        try {
            app.foreground.value = true
            app.sessions.value = first
            val request = app.next()
            request.updates.send(LatestNoticeState.Loading)
            app.foreground.value = false
            app.foreground.value = true
            request.updates.send(ready(first.owner))
            app.await(ready(first.owner))
            assertFalse(request.stopped.isCompleted)
            assertTrue(app.requests.tryReceive().isFailure)
        } finally {
            app.scope.cancel()
        }
    }

    @Test fun switchingSessionOrEndpointClearsPriorResultAndLogoutCancelsEvenInBackground() = runBlocking {
        val app = App()
        try {
            app.foreground.value = true
            app.sessions.value = first
            val a = app.next()
            a.updates.send(ready(first.owner))
            app.await(ready(first.owner))
            app.sessions.value = second
            val b = app.next()
            assertTrue(a.stopped.isCompleted)
            assertEquals(second.owner, b.owner)
            app.await(LatestNoticeState.Loading)
            b.updates.send(ready(second.owner))
            app.await(ready(second.owner))
            app.revisions.value++
            val configured = app.next()
            assertTrue(b.stopped.isCompleted)
            app.await(LatestNoticeState.Loading)
            app.foreground.value = false
            app.sessions.value = null
            app.await(LatestNoticeState.Empty)
            assertTrue(configured.stopped.isCompleted)
            configured.updates.send(ready(second.owner))
            assertEquals(LatestNoticeState.Empty, app.controller.state.value)
            assertTrue(app.requests.tryReceive().isFailure)
        } finally {
            app.scope.cancel()
        }
    }
}
