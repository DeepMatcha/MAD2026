package org.deepmatcha.mad.backend.ai

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ProtocolException
import java.net.Proxy
import java.net.URI
import java.util.concurrent.TimeUnit
import okhttp3.Authenticator
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal data class CrawlResource(val url: URI, val mime: String, val encoding: String?, val bytes: ByteArray)

private const val MAX_REDIRECTS = 5

private val crawlClient = OkHttpClient.Builder()
    .cookieJar(CookieJar.NO_COOKIES)
    .authenticator(Authenticator.NONE)
    .proxyAuthenticator(Authenticator.NONE)
    .proxy(Proxy.NO_PROXY)
    .followRedirects(false)
    .followSslRedirects(false)
    .retryOnConnectionFailure(false)
    .connectTimeout(5, TimeUnit.SECONDS)
    .readTimeout(5, TimeUnit.SECONDS)
    .writeTimeout(5, TimeUnit.SECONDS)
    .addNetworkInterceptor { chain ->
        chain.proceed(chain.request()).also { response ->
            // Reject errors before OkHttp can replay them (e.g. 503 with Retry-After: 0).
            if (response.code >= 400) {
                response.close()
                throw ProtocolException("Crawl request returned HTTP ${response.code}")
            }
        }
    }
    .build()

internal fun fetchCrawlResource(
    origin: URI,
    uri: URI,
    limit: Int,
    allowRequest: () -> Boolean = { true },
    checkActive: () -> Unit = {},
): CrawlResource? {
    val allowedOrigin = crawlUrl(origin.toString()) ?: return null
    var current = crawlUrl(uri.toString()) ?: return null
    val visited = mutableSetOf<URI>()
    try {
        while (visited.size <= MAX_REDIRECTS && sameCrawlOrigin(allowedOrigin, current) && visited.add(current)) {
            checkActive()
            if (!allowRequest()) return null
            val request = Request.Builder().url(current.toString()).get().build()
            crawlClient.newCall(request).execute().use { response ->
                when (response.code) {
                    301, 302, 303, 307, 308 -> {
                        val location = response.header("Location")?.trim()?.takeIf { it.isNotEmpty() }
                            ?: return null
                        current = resolveCrawlUrl(current, location) ?: return null
                    }
                    in 200..299 -> return response.readResource(current, limit, checkActive)
                    else -> return null
                }
            }
        }
    } catch (_: IOException) {
        return null
    } catch (_: IllegalArgumentException) {
        return null
    }
    return null
}

private fun Response.readResource(url: URI, limit: Int, checkActive: () -> Unit): CrawlResource? {
    val type = header("Content-Type").orEmpty().split(';')
    val mime = type.first().trim().lowercase().ifBlank { "application/octet-stream" }
    val encoding = type.drop(1).firstNotNullOfOrNull {
        it.trim().takeIf { parameter -> parameter.startsWith("charset=", ignoreCase = true) }
            ?.substringAfter('=')?.trim('"')
    }
    val bytes = body.byteStream().use { input ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            checkActive()
            val count = input.read(buffer)
            if (count == -1) break
            if (count > limit - output.size()) return null
            output.write(buffer, 0, count)
        }
        output.toByteArray()
    }
    return CrawlResource(url, mime, encoding, bytes)
}
