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

private const val ECLASS_PROFILE = "https://eclass3.cau.ac.kr/profile/settings"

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
            TextButton(onClick = onBack) { Text("홈으로 돌아가기") }
        }
        Text(
            when {
                inDemo -> "데모 계정"
                connected -> "학교 계정"
                else -> "학교 계정 연결"
            },
            style = MaterialTheme.typography.headlineMedium
        )
        when {
            inDemo -> {
                Text("예시 과목과 과제를 사용 중입니다.")
                OutlinedButton(onClick = onExitDemo) { Text("데모 종료") }
            }
            else -> {
                if (connected) {
                    Text(if (account.syncing) "학교 자료를 동기화하고 있습니다." else "이 기기에 eClass 계정이 연결되어 있습니다.")
                    Button(onClick = {
                        runAction("학교 자료를 동기화했습니다.") { app.accountSession.refresh() }
                    }, enabled = !busy) { Text("학교 자료 동기화") }
                } else if (app.schoolLogin.configured) {
                    Text("중앙대학교 포털 로그인 화면에서 ID와 비밀번호를 입력하고 eClass 연결을 승인해 주세요.")
                } else {
                    Text("이 빌드에는 학교 ID·비밀번호 연동 서버가 설정되어 있지 않습니다.")
                }
                if (app.schoolLogin.configured) {
                    if (browserLogin.pending) {
                        Button(onClick = { app.applicationScope.launch { app.schoolLogin.complete() } },
                            enabled = !busy) { Text("학교 로그인 연결 확인") }
                        TextButton(onClick = { app.schoolLogin.cancel() }, enabled = !busy) { Text("로그인 요청 취소") }
                    } else {
                        Button(onClick = { app.applicationScope.launch { app.schoolLogin.start(context.applicationContext) } },
                            enabled = !busy) {
                            Text(if (connected) "학교 ID·비밀번호로 다시 연결" else "학교 ID·비밀번호로 로그인")
                        }
                    }
                    browserLogin.message?.let { Text(it) }
                }
                OutlinedButton(onClick = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ECLASS_PROFILE)).apply {
                            addCategory(Intent.CATEGORY_BROWSABLE)
                        })
                    } catch (_: ActivityNotFoundException) {
                        feedback = "eClass를 열 브라우저를 찾지 못했습니다."
                    }
                }) { Text("학교 공식 eClass 열기") }
                if (BuildConfig.DEBUG && !browserLogin.pending) {
                    if (!connected && !tokenForm) Text("개인 액세스 토큰이 있다면 이 기기에서 직접 연결할 수도 있습니다.")
                    if (tokenForm) {
                        PersonalTokenForm(
                            enabled = !busy,
                            onSubmit = { token ->
                                runAction("학교 계정을 연결했습니다.", onSuccess = {
                                    tokenForm = false
                                    onAccountChanged()
                                }) { app.accountSession.connectToken(token) }
                            },
                            onDismiss = { tokenForm = false }
                        )
                    } else {
                        OutlinedButton(onClick = { tokenForm = true }, enabled = !busy) {
                            Text(if (connected) "새 토큰으로 다시 연결" else "본인 테스트용 토큰 입력")
                        }
                    }
                }
                if ((connected || account.error != null) && !browserLogin.pending) {
                    TextButton(onClick = {
                        runAction("이 기기의 계정 연결을 해제했습니다.", onAccountChanged) {
                            app.accountSession.disconnect()
                        }
                    }, enabled = !busy) { Text("이 기기에서 로그아웃") }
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
                                feedback = "로컬 예시 데이터를 열지 못했습니다. 다시 시도해 주세요."
                            } finally {
                                pending = false
                            }
                        }
                    }
                }, enabled = !busy) { Text("기기에 저장되는 로컬 데모 열기") }
            }
            TextButton(onClick = onDemoLogin, enabled = !busy) { Text("예시 데이터로 데모 로그인") }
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

    Text("Canvas 액세스 토큰", style = MaterialTheme.typography.titleMedium)
    Text("본인 테스트용 토큰은 이 기기에 암호화해 보관합니다.")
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
                hint = "Canvas 액세스 토큰 입력"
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
    }, enabled = enabled && hasText) { Text("이 기기에 계정 연결") }
    TextButton(onClick = onDismiss, enabled = enabled) { Text("토큰 입력 닫기") }
}

private fun connectionError(code: ApiErrorCode): String = when (code) {
    ApiErrorCode.UNAUTHENTICATED, ApiErrorCode.AUTH_EXPIRED -> "학교에서 토큰을 확인하지 못했습니다. 만료 여부를 확인하고 다시 연결해 주세요."
    ApiErrorCode.FORBIDDEN -> "이 토큰에는 학교 자료를 읽을 권한이 없습니다."
    ApiErrorCode.NETWORK, ApiErrorCode.SOURCE_UNAVAILABLE -> "eClass에 연결할 수 없습니다. 네트워크를 확인한 뒤 다시 시도해 주세요."
    ApiErrorCode.RATE_LIMIT -> "eClass 요청이 많습니다. 잠시 후 다시 시도해 주세요."
    ApiErrorCode.INVALID_ARGUMENT -> "입력한 Canvas 액세스 토큰을 확인해 주세요."
    else -> "학교 계정 작업을 완료하지 못했습니다. 잠시 후 다시 시도해 주세요."
}
