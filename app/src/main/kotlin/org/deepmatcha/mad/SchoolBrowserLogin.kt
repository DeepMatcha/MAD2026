package org.deepmatcha.mad

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import org.deepmatcha.mad.backend.CanvasAccountSession
import org.deepmatcha.mad.backend.SchoolOAuthBroker
import org.deepmatcha.mad.contract.ApiResult

internal class SchoolBrowserLogin(
    context: Context,
    private val broker: SchoolOAuthBroker?,
    private val session: () -> CanvasAccountSession,
) {
    private val preferences = context.getSharedPreferences("school_oauth_pending", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val random = SecureRandom()
    val configured: Boolean get() = broker != null
    private val mutableUi = MutableStateFlow(SchoolLoginUi(pending = pendingLogin() != null))
    val ui = mutableUi.asStateFlow()

    private fun pendingLogin() = PendingSchoolLogin.restore(
        configuredBase = broker?.baseUrl,
        savedBase = preferences.getString("origin", null),
        state = preferences.getString("state", null),
        verifier = preferences.getString("verifier", null),
        expiresAt = preferences.getLong("expires", 0L),
        now = System.currentTimeMillis(),
    )

    suspend fun start(context: Context) {
        val service = broker ?: return
        if (!lock.tryLock()) return
        try {
            mutableUi.value = SchoolLoginUi(busy = true)
            val verifier = encode(ByteArray(32).also(random::nextBytes))
            val challenge = encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
            when (val result = service.start(challenge)) {
                is ApiResult.Failure -> mutableUi.value = SchoolLoginUi(pending = pendingLogin() != null, message = result.schoolLoginMessage())
                is ApiResult.Success -> {
                    val saved = preferences.edit().putString("origin", service.baseUrl)
                        .putString("state", result.data.state).putString("verifier", verifier)
                        .putLong("expires", System.currentTimeMillis() + PendingSchoolLogin.LIFETIME_MS).commit()
                    if (!saved) {
                        clear("로그인 요청을 이 기기에 저장할 수 없습니다.")
                        return
                    }
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(result.data.url)).apply {
                            addCategory(Intent.CATEGORY_BROWSABLE)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                        mutableUi.value = SchoolLoginUi(pending = true, message = "학교 브라우저에서 로그인하고 연결을 승인해 주세요.")
                    } catch (_: ActivityNotFoundException) {
                        clear("학교 로그인을 열 브라우저를 찾지 못했습니다.")
                    }
                }
            }
        } finally {
            lock.unlock()
        }
    }

    suspend fun complete(callback: Uri? = null) {
        val service = broker ?: return
        // The returning browser can start the activity before start() has released its lock.
        lock.lock()
        try {
            val pending = pendingLogin()
            if (pending == null) {
                if (callback == null || mutableUi.value.pending) {
                    clear("로그인 요청이 만료되었습니다. 다시 시작해 주세요.")
                }
                return
            }
            if (callback != null && !pending.acceptsCallback(callback.toString())) return
            mutableUi.value = SchoolLoginUi(busy = true, pending = true)
            val result = pending.complete(service::exchange) { tokens -> session().connectOAuth(tokens) }
            if (result.pending) mutableUi.value = result else clear(result.message)
        } finally {
            lock.unlock()
        }
    }

    fun cancel() {
        if (!lock.tryLock()) return
        try { clear(null) } finally { lock.unlock() }
    }

    private fun clear(message: String?) {
        preferences.edit().clear().apply()
        mutableUi.value = SchoolLoginUi(message = message)
    }

    private fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
