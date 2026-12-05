package org.deepmatcha.mad

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale
import org.deepmatcha.mad.backend.ai.PersonalAiSettings

internal fun isAllowedPersonalServerUrl(
    baseUrl: String,
    hasApiKey: Boolean,
    allowDebugLoopbackHttp: Boolean = BuildConfig.DEBUG,
): Boolean {
    val parsed = try {
        URI(baseUrl.trim())
    } catch (_: URISyntaxException) {
        return false
    }
    val scheme = parsed.scheme?.lowercase(Locale.ROOT) ?: return false
    val host = parsed.host?.lowercase(Locale.ROOT) ?: return false
    if (parsed.rawUserInfo != null || parsed.rawQuery != null || parsed.rawFragment != null) return false
    if (parsed.port != -1 && parsed.port !in 1..65535) return false
    if (parsed.path.orEmpty().split('/').any { it == "." || it == ".." }) return false
    return when (scheme) {
        "https" -> true
        "http" -> allowDebugLoopbackHttp && !hasApiKey && host == "127.0.0.1"
        else -> false
    }
}

internal fun PersonalAiSettings.isAllowedForBuild(
    allowDebugLoopbackHttp: Boolean = BuildConfig.DEBUG,
): Boolean = isAllowedPersonalServerUrl(baseUrl, hasCredential, allowDebugLoopbackHttp)

internal fun normalizedPersonalServerUrl(baseUrl: String): String? {
    val parsed = try {
        URI(baseUrl.trim())
    } catch (_: URISyntaxException) {
        return null
    }
    val scheme = parsed.scheme?.lowercase(Locale.ROOT) ?: return null
    val authority = parsed.rawAuthority ?: return null
    val path = parsed.rawPath.orEmpty().trimEnd('/')
    val apiPath = if (path.endsWith("/v1")) path else "$path/v1"
    return "$scheme://$authority$apiPath"
}
