package org.deepmatcha.mad.ui.login

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.widget.doAfterTextChanged
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.deepmatcha.mad.BuildConfig
import androidx.compose.ui.res.stringResource
import org.deepmatcha.mad.R
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.backend.CanvasAccountState
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult


@Composable
internal fun SchoolConnectionScreen(
    app: MadApplication,
    account: CanvasAccountState,
    inDemo: Boolean,
    onDemoLogin: () -> Unit,
    onOpenAi: () -> Unit,
    onBack: (() -> Unit)?,
    onExitDemo: () -> Unit,
    onAccountChanged: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tokenForm by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    val connected = account.backend != null
    val browserLogin by app.schoolLogin.ui.collectAsState()
    val busy = pending || account.syncing || browserLogin.busy

    fun runAction(
        success: String,
        onSuccess: () -> Unit = {},
        operation: suspend () -> ApiResult<Unit>
    ) {
        if (busy) return
        pending = true
        feedback = null
        // A rotation or a successful login can replace this screen during synchronization.
        val request = app.applicationScope.async { operation() }
        scope.launch {
            try {
                when (val result = request.await()) {
                    is ApiResult.Success -> {
                        feedback = success
                        onSuccess()
                    }
                    is ApiResult.Failure -> feedback = connectionError(result.code)
                }
            } finally {
                pending = false
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (onBack != null) {
            TextButton(onClick = onBack) { Text("Back to Home") }
        }
        Text(
            when {
                inDemo -> "Demo account"
                connected -> "School account"
                else -> "Connect school account"
            },
            style = MaterialTheme.typography.headlineMedium
        )
        when {
            inDemo -> {
                Text("You are using sample courses and assignments.")
                OutlinedButton(onClick = onExitDemo) { Text("Exit demo") }
            }
            else -> {
                if (connected) {
                    Text(if (account.syncing) "Syncing school materials…" else "An eClass account is connected on this device.")
                    Button(onClick = {
                        runAction("School materials synced.") { app.accountSession.refresh() }
                    }, enabled = !busy) { Text("Sync school materials") }
                } else if (app.schoolLogin.configured) {
                    Text("Sign in to the CAU portal in your browser and approve the eClass connection.")
                } else {
                    Text("Connect with an access token issued in your eClass account settings.")
                }
                if (app.schoolLogin.configured) {
                    if (browserLogin.pending) {
                        Button(onClick = { app.applicationScope.launch { app.schoolLogin.complete() } },
                            enabled = !busy) { Text("Check sign-in status") }
                        TextButton(onClick = { app.schoolLogin.cancel() }, enabled = !busy) { Text("Cancel sign-in") }
                    } else {
                        Button(onClick = { app.applicationScope.launch { app.schoolLogin.start(context.applicationContext) } },
                            enabled = !busy) {
                            Text(if (connected) "Reconnect with your school ID and password" else "Sign in with your school ID and password")
                        }
                    }
                    browserLogin.message?.let { Text(it) }
                }
                OutlinedButton(onClick = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ECLASS_SETTINGS_URL)).apply {
                            addCategory(Intent.CATEGORY_BROWSABLE)
                        })
                    } catch (_: ActivityNotFoundException) {
                        feedback = "Could not find a browser to open eClass."
                    }
                }) { Text("Open eClass website") }
                if (!browserLogin.pending) {
                    if (!connected && !tokenForm) Text("You can also connect directly with a personal access token.")
                    if (tokenForm) {
                        PersonalTokenForm(
                            enabled = !busy,
                            onSubmit = { token ->
                                runAction("School account connected.", onSuccess = {
                                    tokenForm = false
                                    onAccountChanged()
                                }) { app.accountSession.connectToken(token) }
                            },
                            onDismiss = { tokenForm = false }
                        )
                    } else {
                        OutlinedButton(onClick = { tokenForm = true }, enabled = !busy) {
                            Text(if (connected) "Reconnect with a new token" else "Enter eClass access token")
                        }
                    }
                }
                if ((connected || account.error != null) && !browserLogin.pending) {
                    TextButton(onClick = {
                        runAction("School account disconnected on this device.", onAccountChanged) {
                            app.accountSession.disconnect()
                        }
                    }, enabled = !busy) { Text("Sign out on this device") }
                }
            }
        }
        if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        (feedback ?: account.error?.let(::connectionError))?.let { Text(it) }
        OutlinedButton(onClick = onOpenAi) { Text(stringResource(R.string.summary_title)) }
        if (!inDemo && !connected && !browserLogin.pending) {
            if (BuildConfig.DEBUG) {
                OutlinedButton(onClick = {
                    if (!busy) {
                        pending = true
                        scope.launch {
                            try {
                                app.enterLocalDemo()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                feedback = "Could not open the local demo. Try again."
                            } finally {
                                pending = false
                            }
                        }
                    }
                }, enabled = !busy) { Text("Open local demo") }
            }
            TextButton(onClick = onDemoLogin, enabled = !busy) { Text("Continue with sample data") }
        }
    }
}

@Composable
private fun PersonalTokenForm(enabled: Boolean, onSubmit: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var field by remember { mutableStateOf<EditText?>(null) }
    var hasText by remember { mutableStateOf(false) }

    DisposableEffect(context) {
        val window = (context as? Activity)?.window
        val secureFlag = WindowManager.LayoutParams.FLAG_SECURE
        val previouslySecure = window?.attributes?.flags?.and(secureFlag) == secureFlag
        window?.addFlags(secureFlag)
        onDispose {
            field?.text?.clear()
            if (!previouslySecure) window?.clearFlags(secureFlag)
        }
    }

    Text("Canvas access token", style = MaterialTheme.typography.titleMedium)
    Text("Your personal test token is encrypted and stored on this device.")
    AndroidView(
        modifier = Modifier.fillMaxWidth(),
        factory = { viewContext ->
            EditText(viewContext).apply {
                setSingleLine(true)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or
                    InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or
                    EditorInfo.IME_FLAG_NO_EXTRACT_UI
                isSaveEnabled = false
                isSaveFromParentEnabled = false
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                hint = "Enter Canvas access token"
                doAfterTextChanged { hasText = !it.isNullOrBlank() }
                field = this
            }
        },
        update = { it.isEnabled = enabled }
    )
    Button(onClick = {
        val token = field?.text?.toString()?.trim().orEmpty()
        if (token.isNotEmpty()) {
            field?.text?.clear()
            onSubmit(token)
        }
    }, enabled = enabled && hasText) { Text("Connect account on this device") }
    TextButton(onClick = onDismiss, enabled = enabled) { Text("Close token form") }
}

private fun connectionError(code: ApiErrorCode): String = when (code) {
    ApiErrorCode.UNAUTHENTICATED, ApiErrorCode.AUTH_EXPIRED -> "eClass rejected the token. Check its expiration and reconnect."
    ApiErrorCode.FORBIDDEN -> "This token does not have permission to read school materials."
    ApiErrorCode.NETWORK, ApiErrorCode.SOURCE_UNAVAILABLE -> "Could not reach eClass. Check your connection and try again."
    ApiErrorCode.RATE_LIMIT -> "eClass is receiving too many requests. Try again shortly."
    ApiErrorCode.INVALID_ARGUMENT -> "Check the Canvas access token you entered."
    else -> "Could not complete the school account request. Try again shortly."
}
