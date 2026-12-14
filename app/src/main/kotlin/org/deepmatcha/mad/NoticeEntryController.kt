package org.deepmatcha.mad

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import org.deepmatcha.mad.contract.SchoolRepository

internal data class NoticeSession(val owner: String, val school: SchoolRepository)

internal class NoticeEntryController(
    scope: CoroutineScope,
    sessions: Flow<NoticeSession?>,
    foreground: StateFlow<Boolean>,
    revisions: StateFlow<Int>,
    observe: (NoticeSession) -> Flow<LatestNoticeState>,
) {
    private val current = MutableStateFlow<LatestNoticeState>(LatestNoticeState.Empty)
    val state = current.asStateFlow()

    private sealed interface Event {
        data class Entry(val session: NoticeSession?, val revision: Int, val visible: Boolean) : Event
        data class Result(val generation: Long, val state: LatestNoticeState) : Event
        data class End(val generation: Long) : Event
    }

    init {
        scope.launch {
            val events = Channel<Event>(Channel.UNLIMITED)
            launch {
                combine(sessions, revisions, foreground) { session, revision, visible ->
                    Event.Entry(session, revision, visible)
                }.distinctUntilChanged().collect { events.send(it) }
            }
            var entry: Event.Entry? = null
            var generation = 0L
            var observer: Job? = null
            var waiting = false

            fun stop() {
                generation++
                observer?.cancel()
                observer = null
                waiting = false
            }

            for (event in events) {
                when (event) {
                    is Event.Entry -> {
                        val previous = entry
                        entry = event
                        if (previous?.session != event.session || previous?.revision != event.revision) {
                            stop()
                            current.value = if (event.session == null) LatestNoticeState.Empty else LatestNoticeState.Loading
                        }
                        if (!event.visible && !waiting) stop()
                        if (event.visible && event.session != null && observer == null) {
                            val request = ++generation
                            waiting = true
                            observer = launch {
                                flow { emitAll(observe(event.session)) }.catch { emit(LatestNoticeState.Unavailable) }
                                    .collect { events.send(Event.Result(request, it)) }
                                events.send(Event.End(request))
                            }
                        }
                    }
                    is Event.Result -> if (event.generation == generation) {
                        current.value = event.state
                        waiting = event.state == LatestNoticeState.Loading || event.state is LatestNoticeState.Generating
                        if (!foreground.value && !waiting) stop()
                    }
                    is Event.End -> if (event.generation == generation) {
                        observer = null
                        if (waiting) current.value = LatestNoticeState.Unavailable
                        waiting = false
                    }
                }
            }
        }
    }
}
