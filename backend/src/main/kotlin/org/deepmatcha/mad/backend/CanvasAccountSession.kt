package org.deepmatcha.mad.backend

import android.content.Context
import java.io.File
import java.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.deepmatcha.mad.backend.school.CauTimetable
import org.deepmatcha.mad.backend.school.awaitSchoolSync
import org.deepmatcha.mad.backend.school.canvas.CanvasClient
import org.deepmatcha.mad.backend.school.canvas.CanvasTransport
import org.deepmatcha.mad.backend.school.canvas.UrlConnectionCanvasTransport
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.JobStatus

data class CanvasAccountState(
    val backend: CanvasSchoolBackend? = null,
    val restoring: Boolean = true,
    val syncing: Boolean = false,
    val error: ApiErrorCode? = null,
    /** Opaque storage namespace of the signed-in account, also available during offline use. */
    val authenticatedAccountKey: String? = null,
)

/** Supplies the same process-owned session to foreground screens and Android's periodic job. */
interface CanvasAccountSessionOwner {
    val accountSession: CanvasAccountSession
}

/** One application-owned school session. The cached repositories are available during offline use. */
class CanvasAccountSession internal constructor(
    private val storage: CanvasSessionStorage,
    private val scope: CoroutineScope,
    private val transport: CanvasTransport,
    private val context: Context? = null,
    private val schedule: (Int?) -> Unit = { interval -> context?.let { updateCanvasSchoolSync(it, interval) } },
    private val oauthBrokerId: String? = null,
    private val refreshOAuth: (suspend (String) -> ApiResult<CanvasOAuthTokens>)? = null,
    private val clock: Clock = Clock.systemUTC(),
    private val timetable: CauTimetable? = context?.let { CauTimetable() },
) {
    constructor(
        context: Context,
        scope: CoroutineScope,
        oauthBrokerId: String? = null,
        refreshOAuth: (suspend (String) -> ApiResult<CanvasOAuthTokens>)? = null,
    ) : this(
        CanvasSessionStorage(File(context.noBackupFilesDir, "canvas-accounts")),
        scope, UrlConnectionCanvasTransport, context.applicationContext,
        oauthBrokerId = oauthBrokerId, refreshOAuth = refreshOAuth,
    )

    private class Active(val account: String, val job: Job, @Volatile var credential: CanvasSessionStorage.Credential?) {
        lateinit var backend: CanvasSchoolBackend
        val renewal = Mutex()
        var loginGeneration = 0L
        var refresh: Refresh? = null
        var foregroundRefreshStarted = false
        var refreshError: ApiErrorCode? = null
        var scheduleFailure: ApiResult.Failure? = null
    }

    private class Refresh(val task: Deferred<ApiResult<Unit>>, var foreground: Boolean) {
        var scheduledWaiters = 0
    }

    private val mutex = Mutex()
    // A credential can be needed by a request whose job is cancelled under the session mutex.
    // Keep token rotation and credential-file changes independent of that mutex.
    private val credentialMutex = Mutex()
    private val mutableState = MutableStateFlow(CanvasAccountState())
    val state = mutableState.asStateFlow()
    private var active: Active? = null

    suspend fun restore(refreshOnRestore: Boolean = true) {
        mutex.withLock {
            restoreLocked()
            val current = active
            if (refreshOnRestore && current != null && !current.foregroundRefreshStarted) {
                startRefresh(current, verified = false)
            }
        }
    }

    private suspend fun restoreLocked() {
        if (!state.value.restoring && (active != null || state.value.error != ApiErrorCode.INTERNAL)) return
        withContext(Dispatchers.IO) {
            try {
                val saved = storage.load()
                if (saved == null) {
                    val failure = scheduleFailure(null)?.toScheduleFailure()
                    mutableState.value = CanvasAccountState(restoring = false, error = failure?.code)
                } else {
                    activate(open(saved))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.value = CanvasAccountState(restoring = false, error = ApiErrorCode.INTERNAL)
            }
        }
    }

    suspend fun connectToken(token: String): ApiResult<Unit> = connect(token.trim(), null)

    suspend fun connectOAuth(tokens: CanvasOAuthTokens): ApiResult<Unit> {
        val broker = oauthBrokerId
        if (broker.isNullOrBlank() || refreshOAuth == null) return ApiResult.Failure(ApiErrorCode.UNSUPPORTED, false)
        val oauth = oauthMetadata(tokens, broker, previousRefresh = null)
            ?: return ApiResult.Failure(ApiErrorCode.INVALID_ARGUMENT, false)
        return connect(tokens.accessToken, oauth)
    }

    private fun oauthMetadata(
        tokens: CanvasOAuthTokens, broker: String, previousRefresh: String?, needsProfileCheck: Boolean = false,
    ): CanvasSessionStorage.OAuth? {
        val refresh = tokens.refreshToken ?: previousRefresh ?: return null
        val now = clock.instant().epochSecond
        if (tokens.accessToken.length !in 1..8192 || !bearerPattern.matches(tokens.accessToken) ||
            refresh.length !in 1..8192 || refresh.any { it.code !in 33..126 } ||
            broker.length !in 1..2048 || broker.any { it.isISOControl() } ||
            tokens.expiresInSeconds <= 0L || tokens.expiresInSeconds > Long.MAX_VALUE - now) return null
        return CanvasSessionStorage.OAuth(broker, refresh, now + tokens.expiresInSeconds, needsProfileCheck)
    }

    private suspend fun connect(input: String, oauth: CanvasSessionStorage.OAuth?): ApiResult<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (input.isEmpty() || input.length > 8192) return@withLock failure(ApiErrorCode.INVALID_ARGUMENT)
            val owner = when (val profile = CanvasClient({ input }, transport).accountId()) {
                is ApiResult.Failure -> return@withLock failure(profile.code, profile.retryable)
                is ApiResult.Success -> CanvasSessionStorage.accountKey(profile.data)
            }
            val credential = CanvasSessionStorage.Credential(owner, input, oauth)
            val previous = active
            var candidate: Active? = null
            try {
                if (previous?.account == owner) {
                    credentialMutex.withLock {
                        storage.save(credential)
                        previous.credential = credential
                    }
                    previous.loginGeneration++
                    register(previous, previous.backend.syncIntervalMinutes)
                    startRefresh(previous, verified = true)
                } else {
                    candidate = open(credential)
                    credentialMutex.withLock {
                        storage.save(credential)
                        clearCredential(previous)
                    }
                    withContext(NonCancellable) {
                        closeActive(cancelSchedule = false)
                        activate(candidate)
                        startRefresh(candidate, verified = true)
                    }
                }
                active?.scheduleFailure ?: ApiResult.Success(Unit)
            } catch (cancelled: CancellationException) {
                if (candidate !== active) candidate?.job?.cancel()
                throw cancelled
            } catch (_: Exception) {
                if (candidate !== active) candidate?.job?.cancel()
                failure(ApiErrorCode.INTERNAL, true)
            }
        }
    }

    suspend fun refresh(): ApiResult<Unit> {
        val refresh = mutex.withLock { active?.let { startRefresh(it, verified = false) } }
            ?: return ApiResult.Failure(ApiErrorCode.UNAUTHENTICATED, false)
        return refresh.task.await()
    }

    internal suspend fun runScheduledSync(): ApiResult<Unit> = withContext(Dispatchers.IO) {
        val (owner, refresh) = mutex.withLock {
            restoreLocked()
            val current = active ?: return@withContext ApiResult.Failure(
                state.value.error ?: ApiErrorCode.UNAUTHENTICATED, state.value.error == ApiErrorCode.INTERNAL,
            )
            current to startRefresh(current, verified = false, foreground = false).also { it.scheduledWaiters++ }
        }
        try {
            refresh.task.await()
        } finally {
            withContext(NonCancellable) {
                mutex.withLock {
                    refresh.scheduledWaiters--
                    if (active === owner && owner.refresh === refresh && !refresh.foreground &&
                        refresh.scheduledWaiters == 0 && !refresh.task.isCompleted) {
                        refresh.task.cancelAndJoin()
                        owner.refresh = null
                        publish(owner, syncing = false, error = ApiErrorCode.CANCELLED)
                    }
                }
            }
        }
    }

    suspend fun disconnect(): ApiResult<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                forgetCredential(active)
                withContext(NonCancellable) {
                    val failure = closeActive()
                    mutableState.value = CanvasAccountState(restoring = false, error = failure?.code)
                    failure ?: ApiResult.Success(Unit)
                }
            } catch (_: java.io.IOException) {
                failure(ApiErrorCode.INTERNAL, true)
            }
        }
    }

    private suspend fun open(saved: CanvasSessionStorage.Credential): Active {
        val job = SupervisorJob(scope.coroutineContext[Job])
        val current = Active(saved.account, job, saved)
        try {
            current.backend = CanvasSchoolBackend.open(
                File(storage.directory, "school-" + saved.account + ".json"),
                CoroutineScope(scope.coroutineContext + job + Dispatchers.IO),
                canvasClient(current), context = context,
                ownsProfile = { id -> current.credential?.account == CanvasSessionStorage.accountKey(id) },
                schedule = { interval ->
                    withContext(Dispatchers.IO) {
                        mutex.withLock {
                            if (active === current) register(current, interval)?.let { throw it }
                        }
                    }
                },
            )
            return current
        } catch (error: Throwable) {
            job.cancel()
            throw error
        }
    }

    private fun activate(current: Active) {
        active = current
        register(current, current.backend.syncIntervalMinutes)
    }

    private fun register(current: Active, interval: Int): RuntimeException? {
        val failure = scheduleFailure(interval)
        current.scheduleFailure = failure?.toScheduleFailure()
        publish(current, syncing = state.value.backend === current.backend && state.value.syncing)
        return failure
    }

    private fun publish(current: Active, syncing: Boolean, error: ApiErrorCode? = current.refreshError) {
        current.refreshError = error
        mutableState.value = CanvasAccountState(current.backend, restoring = false, syncing = syncing,
            error = error ?: current.scheduleFailure?.code, authenticatedAccountKey = current.credential?.account)
    }

    private fun scheduleFailure(interval: Int?): RuntimeException? = try {
        schedule(interval)
        null
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (denied: SecurityException) {
        denied
    } catch (unavailable: IllegalStateException) {
        unavailable
    }

    private fun RuntimeException.toScheduleFailure() =
        if (this is SecurityException) ApiResult.Failure(ApiErrorCode.FORBIDDEN, false)
        else ApiResult.Failure(ApiErrorCode.INTERNAL, true)

    private suspend fun closeActive(cancelSchedule: Boolean = true): ApiResult.Failure? {
        val current = active
        active = null
        if (current != null) {
            clearCredential(current)
            current.refresh?.task?.cancelAndJoin()
            current.job.cancelAndJoin()
            current.backend.retire()
            try {
                context?.let { current.backend.dismissNotifications(it) }
            } catch (_: RuntimeException) {
                // Notification service errors must not reactivate a retired account.
            }
        }
        return if (cancelSchedule) scheduleFailure(null)?.toScheduleFailure() else null
    }

    private fun startRefresh(current: Active, verified: Boolean, foreground: Boolean = true): Refresh {
        // A foreground request claims this account's startup refresh even if the job started it.
        if (foreground) current.foregroundRefreshStarted = true
        current.refresh?.takeIf { !it.task.isCompleted }?.let {
            if (foreground) it.foreground = true
            return it
        }
        publish(current, syncing = true, error = null)
        val originalLogin = current.loginGeneration
        val task = scope.async(Dispatchers.IO) {
            val outcome = try {
                sync(current, verified)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ApiResult.Failure(ApiErrorCode.INTERNAL, true)
            }
            mutex.withLock {
                if (active !== current) return@withLock
                val error = (outcome as? ApiResult.Failure)?.code
                val expired = error == ApiErrorCode.UNAUTHENTICATED || error == ApiErrorCode.AUTH_EXPIRED
                if (expired && originalLogin != current.loginGeneration) {
                    // A replacement token for this account was verified while its previous request was running.
                    current.refresh = null
                    startRefresh(current, verified = true)
                } else if (expired) {
                    var status = error
                    try { forgetCredential(current) } catch (_: java.io.IOException) { status = ApiErrorCode.INTERNAL }
                    current.refresh = null
                    val failure = closeActive()
                    mutableState.value = CanvasAccountState(restoring = false, error = failure?.code ?: status)
                } else {
                    publish(current, syncing = false, error = error)
                }
            }
            outcome
        }
        return Refresh(task, foreground).also { current.refresh = it }
    }

    private suspend fun sync(current: Active, verified: Boolean): ApiResult<Unit> {
        if (!verified) {
            when (val result = canvasClient(current).accountId()) {
                is ApiResult.Failure -> return result
                is ApiResult.Success -> if (CanvasSessionStorage.accountKey(result.data) != current.account) {
                    return ApiResult.Failure(ApiErrorCode.UNAUTHENTICATED, false)
                }
            }
        }
        val backend = current.backend
        val courses = when (val result = backend.refreshCourses()) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.data.filter { it.syncEnabled }
        }
        if (courses.isEmpty()) return ApiResult.Success(Unit)
        return coroutineScope {
            timetable?.let { client -> launch { backend.refreshTimetable(client) } }
            syncCourseContent(backend, courses.map { it.id })
        }
    }

    private suspend fun syncCourseContent(backend: CanvasSchoolBackend, courseIds: List<String>): ApiResult<Unit> {
        val completed = when (val result = backend.sync.awaitSchoolSync(courseIds)) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.data
        }
        if (completed.state == JobStatus.CANCELLED) return ApiResult.Failure(ApiErrorCode.CANCELLED, true)
        // The profile was verified for this session. CAU also uses 401 for individual course permissions.
        val courseError = { code: ApiErrorCode -> if (code == ApiErrorCode.UNAUTHENTICATED) ApiErrorCode.FORBIDDEN else code }
        var error = completed.errorCode?.let(courseError)
        for (courseId in courseIds) {
            val notices = backend.refreshNotices(courseId)
            if (notices is ApiResult.Failure && error == null) error = courseError(notices.code)
            val documents = backend.refreshDocuments(courseId)
            if (documents is ApiResult.Failure && error == null) error = courseError(documents.code)
        }
        return if (error == null) ApiResult.Success(Unit) else ApiResult.Failure(error, error != ApiErrorCode.FORBIDDEN)
    }

    private fun failure(code: ApiErrorCode, retryable: Boolean = false): ApiResult.Failure {
        mutableState.value = state.value.copy(restoring = false, error = code)
        return ApiResult.Failure(code, retryable)
    }

    private suspend fun forgetCredential(current: Active?) = credentialMutex.withLock {
        storage.forget()
        clearCredential(current)
    }

    // The previous backend can be finishing cancellation while account-scoped work observes state.
    private fun clearCredential(current: Active?) {
        if (current == null) return
        current.credential = null
        val published = state.value
        if (published.backend === current.backend && published.authenticatedAccountKey != null) {
            mutableState.value = published.copy(authenticatedAccountKey = null)
        }
    }

    private fun canvasClient(current: Active): CanvasClient {
        val profileAware = CanvasTransport { uri, bearer ->
            val reply = transport.get(uri, bearer)
            // A 401 from a single course can mean missing course permissions on CAU.
            // Only the authenticated profile is authoritative for early token invalidation.
            if (reply.status == 401 && uri.path == "/api/v1/users/self/profile" && current.credential?.oauth != null) {
                transport.get(uri, accessToken(current, rejected = bearer))
            } else reply
        }
        return CanvasClient({ accessToken(current) }, profileAware)
    }

    private suspend fun accessToken(current: Active, rejected: String? = null): String = withContext(Dispatchers.IO) {
        current.renewal.withLock {
            var credential = current.credential ?: throw credentialError(ApiErrorCode.UNAUTHENTICATED)
            var oauth = credential.oauth ?: return@withLock credential.token
            val refresh = refreshOAuth
            if (oauth.brokerId != oauthBrokerId || refresh == null) throw credentialError(ApiErrorCode.AUTH_EXPIRED)
            if (oauth.expiresAt <= clock.instant().epochSecond || credential.token == rejected) {
                credential = rotate(current, credential, oauth, refresh)
                oauth = checkNotNull(credential.oauth)
            }
            if (oauth.needsProfileCheck) {
                val id = when (val profile = CanvasClient({ credential.token }, transport).accountId()) {
                    is ApiResult.Failure -> throw CanvasCredentialException(profile)
                    is ApiResult.Success -> profile.data
                }
                if (current.account != CanvasSessionStorage.accountKey(id)) throw credentialError(ApiErrorCode.UNAUTHENTICATED)
                val verified = CanvasSessionStorage.Credential(current.account, credential.token,
                    CanvasSessionStorage.OAuth(oauth.brokerId, oauth.refreshToken, oauth.expiresAt))
                replaceRotated(current, credential, verified)
            }
            credential.token
        }
    }

    private suspend fun rotate(
        current: Active,
        expected: CanvasSessionStorage.Credential,
        oauth: CanvasSessionStorage.OAuth,
        refresh: suspend (String) -> ApiResult<CanvasOAuthTokens>,
    ): CanvasSessionStorage.Credential = withContext(NonCancellable) {
        // A periodic job may be stopped after the broker consumes a single-use refresh token.
        // Finish the bounded exchange and checkpoint before resuming cancellable API requests.
        val response = try {
            refresh(oauth.refreshToken)
        } catch (_: java.io.IOException) {
            throw CanvasCredentialException(ApiResult.Failure(ApiErrorCode.NETWORK, true))
        }
        val grant = when (response) {
            is ApiResult.Failure -> throw CanvasCredentialException(response)
            is ApiResult.Success -> response.data
        }
        val pending = oauthMetadata(grant, oauth.brokerId, oauth.refreshToken, needsProfileCheck = true)
            ?: throw credentialError(ApiErrorCode.PARSE_FAILED)
        CanvasSessionStorage.Credential(current.account, grant.accessToken, pending).also {
            replaceRotated(current, expected, it)
        }
    }

    private suspend fun replaceRotated(
        current: Active, expected: CanvasSessionStorage.Credential, next: CanvasSessionStorage.Credential,
    ) = credentialMutex.withLock {
        // The network call may have completed after a new login or an explicit logout.
        if (current.credential !== expected) throw credentialError(ApiErrorCode.UNAUTHENTICATED)
        if (next.oauth?.needsProfileCheck == true) current.credential = next
        storage.save(next)
        current.credential = next
    }

    private fun credentialError(code: ApiErrorCode) = CanvasCredentialException(ApiResult.Failure(code, false))

    private companion object {
        val bearerPattern = Regex("[A-Za-z0-9._~+/-]+=*")
    }
}
