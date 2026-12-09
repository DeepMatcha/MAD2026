package org.deepmatcha.mad.ui.login

import android.app.Activity
import android.content.ClipboardManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult

// Colors and sizing match the existing MOA LoginScreen Figma tokens.
private val Ink = Color(0xFF1B1B2F)
private val BodyInk = Color(0xFF4B4E63)
private val Mute = Color(0xFF8A8A99)
private val Placeholder = Color(0xFFB0B0BC)
private val Blue = Color(0xFF4F73B5)
private val BlueTint = Color(0xFFEEF3FA)
private val BlueBadgeBg = Color(0xFFE4ECF8)
private val ErrorRed = Color(0xFFE5484D)
private val BannerErrorBg = Color(0xFFFFF4F4)
private val BannerErrorBorder = Color(0xFFF6CACA)
private val BannerErrorText = Color(0xFFB4232C)
private val InputLine = Color(0xFFE6E6EC)
private val SurfaceTint = Color(0xFFF8F9FB)
private val SurfaceBorder = Color(0xFFECEEF3)
private val OnBlue = Color(0xFFF5F5F5)

/**
 * eClass access-token login screen.
 * Holds only UI state (token input, visibility, guide expansion, loading, error)
 * and delegates connection and demo-entry actions through callbacks.
 */
@Composable
fun TokenLoginScreen(
    onSubmitToken: suspend (token: String) -> ApiResult<Unit>,
    onLoggedIn: () -> Unit,
    modifier: Modifier = Modifier,
    onContinueDemo: (() -> Unit)? = null,
    onOpenEClassSettings: (() -> Unit)? = null,
    onConnectionOptions: (() -> Unit)? = null,
    connectionError: ApiErrorCode? = null
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    DisposableEffect(context) {
        val window = (context as? Activity)?.window
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val alreadySecure = window?.let { it.attributes.flags and flag != 0 } == true
        window?.addFlags(flag)
        onDispose { if (!alreadySecure) window?.clearFlags(flag) }
    }

    // Keep the token only in memory (not rememberSaveable) and never log it.
    var token by remember { mutableStateOf("") }
    var tokenVisible by remember { mutableStateOf(false) }
    var guideExpanded by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<TokenLoginError?>(null) }
    var submitJob by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(connectionError) {
        if (connectionError != null && !loading) error = mapTokenLoginError(connectionError)
    }

    val sanitizedToken = sanitizeAccessToken(token)
    val fieldError = error as? TokenLoginError.FieldError
    val bannerError = error as? TokenLoginError.BannerError
    val canSubmit = sanitizedToken.isNotEmpty() && !loading && fieldError == null

    // Back press while verifying cancels the in-flight request and unlocks the form.
    BackHandler(enabled = loading) {
        submitJob?.cancel()
        submitJob = null
        loading = false
    }

    fun updateToken(next: String) {
        token = next
        error = null
    }

    fun pasteFromClipboard() {
        if (loading) return
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val raw = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(context)
            ?.toString()
            .orEmpty()
        val cleaned = sanitizeAccessToken(raw)
        if (cleaned.isNotEmpty()) {
            updateToken(cleaned)
        }
    }

    fun openEClass() {
        if (loading) return
        if (onOpenEClassSettings != null) {
            onOpenEClassSettings()
            return
        }
        runCatching { uriHandler.openUri(ECLASS_SETTINGS_URL) }
    }

    fun submit() {
        if (!canSubmit) return
        val submitted = sanitizedToken
        loading = true
        focusManager.clearFocus()

        val job = scope.launch {
            error = null
            try {
                when (val result = onSubmitToken(submitted)) {
                    is ApiResult.Success -> {
                        token = ""
                        loading = false
                        onLoggedIn()
                    }

                    is ApiResult.Failure -> {
                        loading = false
                        error = mapTokenLoginError(result.code)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = mapTokenLoginError(ApiErrorCode.INTERNAL)
            } finally {
                loading = false
                submitJob = null
            }
        }
        if (job.isActive) {
            submitJob = job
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
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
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
                    text = "Connect your eClass",
                    color = Ink,
                    fontSize = 26.sp,
                    lineHeight = 34.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Paste your eClass access token to sync your courses and assignments.",
                    color = Mute,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                TokenField(
                    value = token,
                    onValueChange = ::updateToken,
                    enabled = !loading,
                    visible = tokenVisible,
                    onToggleVisible = { tokenVisible = !tokenVisible },
                    onPaste = ::pasteFromClipboard,
                    onClear = { updateToken("") },
                    fieldError = fieldError?.message,
                    onSubmit = ::submit
                )

                TokenGuideCard(
                    expanded = guideExpanded,
                    enabled = !loading,
                    onToggle = { guideExpanded = !guideExpanded },
                    onOpenEClass = ::openEClass
                )

                if (bannerError != null) {
                    BannerErrorCard(message = bannerError.message)
                }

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
                        text = "Sent only to eClass to sync your courses.",
                        color = Mute,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val ctaLabel = if (bannerError != null) "Try again" else "Connect"
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .clip(RoundedCornerShape(1000.dp))
                        .background(
                            if (canSubmit || loading) Blue else Blue.copy(alpha = 0.45f)
                        )
                        .clickable(
                            enabled = canSubmit,
                            role = Role.Button,
                            onClick = ::submit
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (loading) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.semantics(mergeDescendants = true) {
                                contentDescription = "Connecting to eClass"
                            }
                        ) {
                            CircularProgressIndicator(
                                color = OnBlue,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Connecting…",
                                color = OnBlue,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        Text(
                            text = ctaLabel,
                            color = OnBlue,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (onContinueDemo != null) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .alpha(if (loading) 0.4f else 1f)
                            .clickable(
                                enabled = !loading,
                                role = Role.Button,
                                onClick = onContinueDemo
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Continue with demo data",
                            color = Mute,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                if (onConnectionOptions != null) {
                    TextButton(onClick = onConnectionOptions, enabled = !loading) {
                        Text("School account options")
                    }
                }
            }
        }
    }
}

@Composable
private fun TokenField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    visible: Boolean,
    onToggleVisible: () -> Unit,
    onPaste: () -> Unit,
    onClear: () -> Unit,
    fieldError: String?,
    onSubmit: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    var focused by remember { mutableStateOf(false) }
    val isError = fieldError != null

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Access token",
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
                .background(if (enabled) Color.White else SurfaceTint)
                .border(
                    width = if (isError || focused) 1.5.dp else 1.dp,
                    color = when {
                        isError -> ErrorRed
                        focused && enabled -> Blue
                        !enabled -> SurfaceBorder
                        else -> InputLine
                    },
                    shape = shape
                )
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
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
                    color = if (enabled) Ink else Ink.copy(alpha = 0.6f),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                ),
                cursorBrush = SolidColor(Blue),
                visualTransformation = if (visible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { onSubmit() }),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text(
                                text = "Paste your access token",
                                color = Placeholder,
                                fontSize = 15.sp
                            )
                        }
                        inner()
                    }
                }
            )

            if (value.isEmpty()) {
                // 48dp minimum touch target around the visual Paste pill.
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(
                            enabled = enabled,
                            role = Role.Button,
                            onClick = onPaste
                        )
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(BlueTint)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Paste",
                            color = Blue,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            } else if (enabled) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClick = onClear
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Clear token",
                        tint = Mute,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .alpha(if (enabled) 1f else 0.4f)
                    .clickable(
                        enabled = enabled,
                        role = Role.Button,
                        onClick = onToggleVisible
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (visible) {
                        Icons.Outlined.VisibilityOff
                    } else {
                        Icons.Outlined.Visibility
                    },
                    contentDescription = if (visible) {
                        "Hide token"
                    } else {
                        "Show token"
                    },
                    tint = Mute,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (fieldError != null) {
            Text(
                text = fieldError,
                color = ErrorRed,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.semantics {
                    liveRegion = LiveRegionMode.Polite
                }
            )
        }
    }
}

@Composable
private fun TokenGuideCard(
    expanded: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    onOpenEClass: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .alpha(if (enabled) 1f else 0.55f)
            .background(SurfaceTint)
            .border(1.dp, SurfaceBorder, shape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onToggle
                )
                .semantics {
                    stateDescription = if (expanded) "Expanded" else "Collapsed"
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.HelpOutline,
                    contentDescription = null,
                    tint = Blue,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "How to get your token",
                    color = Ink,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Icon(
                imageVector = if (expanded) {
                    Icons.Outlined.KeyboardArrowUp
                } else {
                    Icons.Outlined.KeyboardArrowDown
                },
                contentDescription = null,
                tint = Mute,
                modifier = Modifier.size(18.dp)
            )
        }

        if (expanded) {
            Column(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GuideStep(
                    number = 1,
                    text = buildAnnotatedString {
                        append("Sign in to ")
                        withStyle(SpanStyle(color = Ink, fontWeight = FontWeight.SemiBold)) {
                            append("eClass")
                        }
                        append(" in your browser.")
                    }
                )
                GuideStep(
                    number = 2,
                    text = buildAnnotatedString {
                        append("Open ")
                        withStyle(SpanStyle(color = Ink, fontWeight = FontWeight.SemiBold)) {
                            append("Account → Settings → New Access Token")
                        }
                        append(" and set a purpose & expiry.")
                    }
                )
                GuideStep(
                    number = 3,
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = Ink, fontWeight = FontWeight.SemiBold)) {
                            append("Copy it right away")
                        }
                        append(" — it's shown only once — then tap ")
                        withStyle(SpanStyle(color = Ink, fontWeight = FontWeight.SemiBold)) {
                            append("Paste")
                        }
                        append(" above.")
                    }
                )

                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(
                            enabled = enabled,
                            role = Role.Button,
                            onClick = onOpenEClass
                        )
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Open eClass settings",
                        color = Blue,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Icon(
                        imageVector = Icons.Outlined.OpenInNew,
                        contentDescription = null,
                        tint = Blue,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun GuideStep(
    number: Int,
    text: AnnotatedString
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = 1.dp)
                .size(18.dp)
                .clip(CircleShape)
                .background(BlueBadgeBg),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = number.toString(),
                color = Blue,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = text,
            color = BodyInk,
            fontSize = 12.5.sp,
            lineHeight = 18.sp
        )
    }
}

@Composable
private fun BannerErrorCard(message: String) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(BannerErrorBg)
            .border(1.dp, BannerErrorBorder, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
            },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = BannerErrorText,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(16.dp)
        )
        Text(
            text = message,
            color = BannerErrorText,
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
