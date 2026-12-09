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
                        clear("Could not save the sign-in request on this device.")
                        return
                    }
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(result.data.url)).apply {
                            addCategory(Intent.CATEGORY_BROWSABLE)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                        mutableUi.value = SchoolLoginUi(pending = true, message = "Sign in through your browser and approve the connection.")
                    } catch (_: ActivityNotFoundException) {
                        clear("Could not find a browser for school sign-in.")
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
                    clear("The sign-in request expired. Start again.")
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
