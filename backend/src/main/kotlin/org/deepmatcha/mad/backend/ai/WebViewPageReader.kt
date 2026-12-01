package org.deepmatcha.mad.backend.ai

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.json.JSONObject
import org.json.JSONTokener

/** Opens each page without forwarding cookies or model-server credentials. */
class WebViewPageReader(context: Context) : DynamicPageReader {
    private val app = context.applicationContext

    override suspend fun read(url: URI): ApiResult<RenderedPage> {
        val pageUrl = crawlUrl(url.toString())
            ?: return ApiResult.Failure(ApiErrorCode.INVALID_ARGUMENT, false, "invalid_crawl_target")
        val document = withContext(Dispatchers.IO) { fetch(pageUrl, 1024 * 1024) }
        if (document == null || document.mime != "text/html") {
            return ApiResult.Failure(ApiErrorCode.SOURCE_UNAVAILABLE, true, "crawl_document_unavailable")
        }
        return try {
            withContext(Dispatchers.Main.immediate) {
                val page = withTimeoutOrNull(14_000) { render(pageUrl, document) }
                if (page == null) ApiResult.Failure(ApiErrorCode.SOURCE_UNAVAILABLE, true, "crawl_render_timeout")
                else ApiResult.Success(page)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ApiResult.Failure(ApiErrorCode.SOURCE_UNAVAILABLE, true, "crawl_render_failed")
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun render(url: URI, document: Resource): RenderedPage {
        val view = WebView(app)
        val loaded = CompletableDeferred<Unit>()
        val value = CompletableDeferred<String>()
        var rendererGone = false
        val transfers = AtomicInteger()
        val initialRequest = AtomicBoolean(true)
        val origin = "${url.scheme}://${url.rawAuthority}"
        val policy = "default-src 'none'; script-src 'unsafe-inline' $origin; " +
            "connect-src $origin; style-src 'unsafe-inline' $origin; form-action 'none'; base-uri 'none'"
        try {
            view.settings.apply {
                javaScriptEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                javaScriptCanOpenWindowsAutomatically = false
                mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
            view.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

                override fun onPageFinished(view: WebView, page: String) {
                    loaded.complete(Unit)
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) loaded.completeExceptionally(IOException())
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    rendererGone = true
                    view.destroy()
                    val failure = IOException("Page renderer stopped")
                    loaded.completeExceptionally(failure)
                    value.completeExceptionally(failure)
                    return true
                }

                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    val resourceUrl = crawlUrl(request.url.toString())
                    if (request.method != "GET" || resourceUrl == null || !sameCrawlOrigin(url, resourceUrl)) {
                        return blocked()
                    }
                    if (request.isForMainFrame) {
                        if (request.isRedirect || !initialRequest.getAndSet(false)) return blocked()
                        return WebResourceResponse(document.mime, document.encoding, 200, "OK",
                            mapOf("Content-Security-Policy" to policy), ByteArrayInputStream(document.bytes))
                    }
                    if (transfers.incrementAndGet() > 24) return blocked()
                    val resource = fetch(resourceUrl, 512 * 1024) ?: return blocked()
                    return WebResourceResponse(resource.mime, resource.encoding, ByteArrayInputStream(resource.bytes))
                }
            }
            view.loadUrl(url.toString())
            loaded.await()
            // Client-rendered pages commonly fetch their first data after the document load event.
            delay(1_200)
            if (!rendererGone) view.evaluateJavascript(READ_DOCUMENT) { value.complete(it) }
            val json = JSONObject(JSONTokener(value.await()).nextValue() as String)
            val links = json.getJSONArray("links")
            return RenderedPage(json.getString("text"), List(links.length()) { index ->
                val link = links.getJSONArray(index)
                RenderedLink(link.getString(0), link.getString(1))
            })
        } finally {
            if (!rendererGone) {
                view.stopLoading()
                view.destroy()
            }
        }
    }

    private fun fetch(uri: URI, limit: Int): Resource? {
        return try {
            val connection = uri.toURL().openConnection(Proxy.NO_PROXY) as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 5_000
                connection.readTimeout = 5_000
                if (connection.responseCode !in 200..299) return null
                val type = connection.contentType.orEmpty().split(';')
                val mime = type.first().trim().lowercase().ifBlank { "application/octet-stream" }
                val encoding = type.drop(1).firstNotNullOfOrNull {
                    it.trim().takeIf { parameter -> parameter.startsWith("charset=", ignoreCase = true) }
                        ?.substringAfter('=')?.trim('"')
                }
                val bytes = connection.inputStream.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count == -1) break
                        if (count > limit - output.size()) return null
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                Resource(mime, encoding, bytes)
            } finally {
                connection.disconnect()
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private data class Resource(val mime: String, val encoding: String?, val bytes: ByteArray)

    private fun blocked() = WebResourceResponse(
        "text/plain", "UTF-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(ByteArray(0)),
    )

    private companion object {
        val READ_DOCUMENT = """
            (() => JSON.stringify({
                text: (document.body?.innerText || '').slice(0, 7000),
                links: Array.from(document.querySelectorAll('a[href]')).slice(0, 100)
                    .map(link => [link.href.slice(0, 2048), link.innerText.trim().slice(0, 160)])
            }))()
        """.trimIndent()
    }
}
