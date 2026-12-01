package org.deepmatcha.mad.backend

import android.content.Context
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
)

/** One application-owned school session. The cached repositories are available during offline use. */
class CanvasAccountSession internal constructor(
    private val storage: CanvasSessionStorage,
    private val scope: CoroutineScope,
    private val transport: CanvasTransport,
    private val context: Context? = null,
) {
    constructor(context: Context, scope: CoroutineScope) : this(
        CanvasSessionStorage(File(context.noBackupFilesDir, "canvas-accounts")),
        scope, UrlConnectionCanvasTransport, context.applicationContext,
    )

    private class Active(val account: String, val job: Job, @Volatile var token: String?) {
        lateinit var backend: CanvasSchoolBackend
        var refresh: Deferred<ApiResult<Unit>>? = null
    }

    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(CanvasAccountState())
    val state = mutableState.asStateFlow()
    private var active: Active? = null

    suspend fun restore() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!state.value.restoring) return@withLock
            try {
                val saved = storage.load()
                if (saved == null) mutableState.value = CanvasAccountState(restoring = false)
                else activate(open(saved), verified = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.value = CanvasAccountState(restoring = false, error = ApiErrorCode.INTERNAL)
            }
        }
    }

    suspend fun connectToken(token: String): ApiResult<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val input = token.trim()
            if (input.isEmpty() || input.length > 8192) return@withLock failure(ApiErrorCode.INVALID_ARGUMENT)
            val owner = when (val profile = CanvasClient({ input }, transport).accountId()) {
                is ApiResult.Failure -> return@withLock failure(profile.code, profile.retryable)
                is ApiResult.Success -> CanvasSessionStorage.accountKey(profile.data)
            }
            val credential = CanvasSessionStorage.Credential(owner, input)
            val previous = active
            var candidate: Active? = null
            try {
                if (previous?.account == owner) {
                    storage.save(credential)
                    previous.token = input
                    startRefresh(previous, verified = true)
                } else {
                    candidate = open(credential)
                    storage.save(credential)
                    withContext(NonCancellable) {
                        closeActive()
                        activate(candidate, verified = true)
                    }
                }
                ApiResult.Success(Unit)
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
        val task = mutex.withLock { active?.let { startRefresh(it, verified = false) } }
            ?: return ApiResult.Failure(ApiErrorCode.UNAUTHENTICATED, false)
        return task.await()
    }

    suspend fun disconnect(): ApiResult<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                storage.forget()
                withContext(NonCancellable) { closeActive() }
                mutableState.value = CanvasAccountState(restoring = false)
                ApiResult.Success(Unit)
            } catch (_: java.io.IOException) {
                failure(ApiErrorCode.INTERNAL, true)
            }
        }
    }

    private suspend fun open(saved: CanvasSessionStorage.Credential): Active {
        val job = SupervisorJob(scope.coroutineContext[Job])
        val current = Active(saved.account, job, saved.token)
        try {
            current.backend = CanvasSchoolBackend.open(
                File(storage.directory, "school-" + saved.account + ".json"),
                CoroutineScope(scope.coroutineContext + job + Dispatchers.IO),
                CanvasClient({ current.token }, transport), context = context,
            )
            return current
        } catch (error: Throwable) {
            job.cancel()
            throw error
        }
    }

    private fun activate(current: Active, verified: Boolean) {
        active = current
        mutableState.value = CanvasAccountState(backend = current.backend, restoring = false)
        startRefresh(current, verified)
    }

    private suspend fun closeActive() {
        val current = active ?: return
        active = null
        current.token = null
        current.refresh?.cancelAndJoin()
        current.job.cancelAndJoin()
        // Notification service errors must not reactivate a retired account.
        try {
            context?.let { current.backend.dismissNotifications(it) }
        } catch (_: RuntimeException) {
            // The account scope and its credential have already been retired.
        }
    }

    private fun startRefresh(current: Active, verified: Boolean): Deferred<ApiResult<Unit>> {
        current.refresh?.takeIf { !it.isCompleted }?.let { return it }
        mutableState.value = state.value.copy(syncing = true, error = null)
        val originalToken = current.token
        return scope.async(Dispatchers.IO) {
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
                if (error == ApiErrorCode.UNAUTHENTICATED && originalToken != current.token) {
                    // A replacement token for this account was verified while its previous request was running.
                    current.refresh = null
                    startRefresh(current, verified = true)
                } else if (error == ApiErrorCode.UNAUTHENTICATED) {
                    var status = error
                    try { storage.forget() } catch (_: java.io.IOException) { status = ApiErrorCode.INTERNAL }
                    current.refresh = null
                    closeActive()
                    mutableState.value = CanvasAccountState(restoring = false, error = status)
                } else {
                    mutableState.value = state.value.copy(syncing = false, error = error)
                }
            }
            outcome
        }.also { current.refresh = it }
    }

    private suspend fun sync(current: Active, verified: Boolean): ApiResult<Unit> {
        if (!verified) {
            when (val result = CanvasClient({ current.token }, transport).accountId()) {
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
        val job = when (val result = backend.sync.startSync(courseIds = courses.map { it.id })) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.data
        }
        val completed = backend.sync.observeSyncJob(job).first {
            it.state != JobStatus.QUEUED && it.state != JobStatus.RUNNING
        }
        // The profile was verified for this session. CAU also uses 401 for individual course permissions.
        val courseError = { code: ApiErrorCode -> if (code == ApiErrorCode.UNAUTHENTICATED) ApiErrorCode.FORBIDDEN else code }
        var error = completed.errorCode?.let(courseError)
        for (course in courses) {
            val notices = backend.refreshNotices(course.id)
            if (notices is ApiResult.Failure && error == null) error = courseError(notices.code)
            val documents = backend.refreshDocuments(course.id)
            if (documents is ApiResult.Failure && error == null) error = courseError(documents.code)
        }
        return if (error == null) ApiResult.Success(Unit) else ApiResult.Failure(error, error != ApiErrorCode.FORBIDDEN)
    }

    private fun failure(code: ApiErrorCode, retryable: Boolean = false): ApiResult.Failure {
        mutableState.value = state.value.copy(restoring = false, error = code)
        return ApiResult.Failure(code, retryable)
    }
}
