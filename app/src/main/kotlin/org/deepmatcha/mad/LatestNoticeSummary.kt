package org.deepmatcha.mad

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.text.Normalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.deepmatcha.mad.contract.Resource
import org.deepmatcha.mad.contract.ResourceKind
import org.deepmatcha.mad.contract.SchoolRepository
import org.deepmatcha.mad.contract.visibleDocumentText

internal enum class NoticeSummaryOrigin { ON_DEVICE, PERSONAL_SERVER, EXCERPT }

internal data class NoticeSummaryLine(
    val text: String,
    val origin: NoticeSummaryOrigin,
    val cacheable: Boolean = true,
    val evidence: IntRange? = null,
)

internal data class LatestNoticeBrief(
    val noticeId: String,
    val courseId: String,
    val title: String,
    val line: NoticeSummaryLine,
    val body: String = "",
    val fromCache: Boolean = false,
)

internal sealed interface LatestNoticeState {
    data object Loading : LatestNoticeState
    data class Generating(val owner: String, val courseId: String, val title: String, val provider: SummaryProvider) : LatestNoticeState
    data object Empty : LatestNoticeState
    data object Unavailable : LatestNoticeState
    data class Ready(val owner: String, val brief: LatestNoticeBrief) : LatestNoticeState
}

internal interface LatestNoticeCache {
    suspend fun read(owner: String, noticeId: String, fingerprint: String): NoticeSummaryLine?
    suspend fun write(owner: String, noticeId: String, fingerprint: String, line: NoticeSummaryLine)
}

/** Construct with the repository belonging to this session. No observation starts a school sync. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class LatestNoticeSummary(
    private val school: SchoolRepository,
    private val cache: LatestNoticeCache,
    private val generate: suspend (Resource) -> NoticeSummaryLine?,
    private val profile: String = "v1",
    private val activeProvider: SummaryProvider? = null,
) {
    fun observe(owner: String, foreground: StateFlow<Boolean>? = null, syncIdle: Flow<Boolean> = flowOf(true)): Flow<LatestNoticeState> {
        require(owner.isNotBlank())
        val latest = school.observeCourses()
            .map { courses -> courses.map { it.id }.distinct().sorted() }
            .distinctUntilChanged()
            .flatMapLatest { courseIds ->
                if (courseIds.isEmpty()) return@flatMapLatest flowOf(null)
                val notices = courseIds.map { id -> school.observeResources(id, setOf(ResourceKind.NOTICE)) }
                combine(notices) { groups ->
                    groups.asSequence().flatten().filter { it.kind == ResourceKind.NOTICE }.maxWithOrNull(
                        compareBy<Resource>({ it.publishedAt ?: it.source.remoteUpdatedAt }, { it.id })
                    )
                }
            }
        // Subscribe to the current snapshot only after foreground entry and school sync completion.
        val selected = if (foreground == null) latest else {
            foreground.combine(syncIdle) { visible, idle -> visible && idle }.distinctUntilChanged()
                .flatMapLatest { eligible -> if (eligible) latest else emptyFlow() }
                .filter { foreground.value }
        }
        return selected
            .map { notice -> notice?.copy(
                title = visibleDocumentText(notice.title).trim(),
                contentText = Normalizer.normalize(visibleDocumentText(notice.contentText.orEmpty()).trim(), Normalizer.Form.NFC),
            ) }
            .distinctUntilChanged { old, new ->
                old?.id == new?.id && old?.courseId == new?.courseId &&
                    old?.title == new?.title && old?.contentText == new?.contentText
            }
            .flatMapLatest { notice ->
                if (notice == null) return@flatMapLatest flowOf<LatestNoticeState>(LatestNoticeState.Empty)
                flow<LatestNoticeState> {
                    val body = notice.contentText.orEmpty()
                    val key = fingerprint(profile, notice.title, body)
                    val cached = try {
                        cache.read(owner, notice.id, key)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                    val line = cached ?: run {
                        if (activeProvider != null && body.isNotBlank()) {
                            emit(LatestNoticeState.Generating(owner, notice.courseId, notice.title, activeProvider))
                        } else emit(LatestNoticeState.Loading)
                        generate(notice)?.also { generated ->
                            currentCoroutineContext().ensureActive()
                            if (generated.cacheable) {
                                try {
                                    cache.write(owner, notice.id, key, generated)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    // This session can still display the generated text.
                                }
                            }
                        }
                    }
                    emit(if (line == null) LatestNoticeState.Unavailable else LatestNoticeState.Ready(
                        owner,
                        LatestNoticeBrief(notice.id, notice.courseId, notice.title, line, body, fromCache = cached != null)
                    ))
                }.catch { emit(LatestNoticeState.Unavailable) }
            }
            .catch { emit(LatestNoticeState.Unavailable) }
            .flowOn(Dispatchers.Default)
            .buffer(0)
    }

    private fun fingerprint(vararg fields: String): String {
        val hash = MessageDigest.getInstance("SHA-256")
        for (field in fields) {
            val bytes = field.toByteArray(Charsets.UTF_8)
            hash.update(ByteBuffer.allocate(Int.SIZE_BYTES).putInt(bytes.size).array())
            hash.update(bytes)
        }
        return hash.digest().joinToString("") { "%02x".format(it) }
    }
}
