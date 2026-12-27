package org.deepmatcha.mad.ui.login

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult

// 색과 치수는 Figma 'Login Screen – 기본 / 오류' 를 만든 값 그대로다.
private val Ink = Color(0xFF1B1B2F)
private val Mute = Color(0xFF8A8A99)
private val Placeholder = Color(0xFFB0B0BC)
private val Blue = Color(0xFF4F73B5)
private val ErrorRed = Color(0xFFE5484D)
private val InputLine = Color(0xFFE6E6EC)
private val OnBlue = Color(0xFFF5F5F5)

/**
 * 예시 데이터 전용 로그인.
 *
 * @param onLoggedIn 로그인에 성공했을 때 부른다.
 */
@Composable
fun LoginScreen(
    onLoggedIn: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val dependencies = remember(context.applicationContext) {
        (context.applicationContext as MadApplication).demoDependencies
    }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    var userId by rememberSaveable { mutableStateOf("") }
    // 비밀번호는 화면 상태 저장에 남기지 않는다
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    // 아이디·비밀번호가 틀린 경우에만 입력 칸을 빨갛게 표시한다
    var credentialsRejected by remember { mutableStateOf(false) }

    val canSubmit = userId.isNotBlank() && password.isNotEmpty() && !loading

    fun submit() {
        if (!canSubmit) return

        val submittedId = userId.trim()
        val submittedPassword = password
        loading = true
        focusManager.clearFocus()
        scope.launch {
            errorMessage = null
            credentialsRejected = false

            val result = dependencies.integrations.connectSchool(submittedId, submittedPassword)

            loading = false
            when (result) {
                is ApiResult.Success -> onLoggedIn(submittedId)

                is ApiResult.Failure -> {
                    credentialsRejected =
                        result.code == ApiErrorCode.UNAUTHENTICATED
                    errorMessage = loginErrorMessage(result.code)
                }
            }
        }
    }

    ProvideTextStyle(
        LocalTextStyle.current.copy(letterSpacing = 0.sp)
    ) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(Color.White)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 86.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp)
        ) {
            TextButton(onClick = onBack) { Text("학교 계정 연결로 돌아가기") }

            // 로고
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Blue),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.CalendarToday,
                    contentDescription = null,
                    tint = OnBlue,
                    modifier = Modifier.size(32.dp)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "데모 로그인",
                    color = Ink,
                    fontSize = 26.sp,
                    lineHeight = 38.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "예시 시간표와 과제를 둘러보려면 임의의 아이디와 비밀번호를 입력해 주세요.",
                    color = Mute,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                LoginField(
                    label = "아이디",
                    value = userId,
                    onValueChange = {
                        userId = it
                        errorMessage = null
                        credentialsRejected = false
                    },
                    placeholder = "아이디 입력",
                    enabled = !loading,
                    isError = credentialsRejected,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = { focusManager.moveFocus(FocusDirection.Down) }
                    )
                )

                LoginField(
                    label = "비밀번호",
                    value = password,
                    onValueChange = {
                        password = it
                        errorMessage = null
                        credentialsRejected = false
                    },
                    placeholder = "비밀번호 입력",
                    enabled = !loading,
                    isError = credentialsRejected,
                    errorText = errorMessage,
                    visualTransformation = if (passwordVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    trailing = {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable { passwordVisible = !passwordVisible },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (passwordVisible) {
                                    Icons.Outlined.VisibilityOff
                                } else {
                                    Icons.Outlined.Visibility
                                },
                                contentDescription = if (passwordVisible) {
                                    "비밀번호 숨기기"
                                } else {
                                    "비밀번호 보기"
                                },
                                tint = Mute,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                )

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = Mute,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(14.dp)
                    )
                    Text(
                        text = "데모에는 가상의 계정 정보를 사용하세요.",
                        color = Mute,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
            }

            // 입력 전에는 흐리게(45%) 보인다
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .clip(RoundedCornerShape(1000.dp))
                    .background(
                        if (canSubmit || loading) Blue else Blue.copy(alpha = 0.45f)
                    )
                    .clickable(enabled = canSubmit) { submit() },
                contentAlignment = Alignment.Center
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        color = OnBlue,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(22.dp)
                    )
                } else {
                    Text(
                        text = "데모 로그인",
                        color = OnBlue,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

// 계약은 오류 코드만 주므로 문구는 화면에서 정한다
private fun loginErrorMessage(code: ApiErrorCode): String = when (code) {
    ApiErrorCode.UNAUTHENTICATED,
    ApiErrorCode.INVALID_ARGUMENT ->
        "아이디 또는 비밀번호가 올바르지 않아요."

    ApiErrorCode.NETWORK ->
        "인터넷에 연결되어 있지 않아요. 연결을 확인하고 다시 시도해 주세요."

    ApiErrorCode.SOURCE_UNAVAILABLE ->
        "학교 서버에 연결할 수 없어요. 잠시 후 다시 시도해 주세요."

    ApiErrorCode.RATE_LIMIT ->
        "로그인을 너무 여러 번 시도했어요. 잠시 후 다시 시도해 주세요."

    else -> "로그인하지 못했어요. 잠시 후 다시 시도해 주세요."
}

@Composable
private fun LoginField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    enabled: Boolean,
    isError: Boolean,
    keyboardOptions: KeyboardOptions,
    keyboardActions: KeyboardActions,
    errorText: String? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null
) {
    val shape = RoundedCornerShape(16.dp)
    var focused by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            color = Mute,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            fontWeight = FontWeight.Medium
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .clip(shape)
                .background(Color.White)
                .border(
                    width = if (isError || focused) 1.5.dp else 1.dp,
                    color = when {
                        isError -> ErrorRed
                        focused -> Blue
                        else -> InputLine
                    },
                    shape = shape
                )
                .padding(start = 16.dp, end = if (trailing != null) 8.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { focused = it.isFocused },
                enabled = enabled,
                singleLine = true,
                textStyle = TextStyle(
                    color = Ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                ),
                cursorBrush = SolidColor(Blue),
                visualTransformation = visualTransformation,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text(
                                text = placeholder,
                                color = Placeholder,
                                fontSize = 15.sp
                            )
                        }
                        inner()
                    }
                }
            )

            trailing?.invoke()
        }

        if (errorText != null) {
            Text(
                text = errorText,
                color = ErrorRed,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
