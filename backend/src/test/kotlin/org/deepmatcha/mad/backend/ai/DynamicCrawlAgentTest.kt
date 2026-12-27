package org.deepmatcha.mad.backend.ai

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.CookieHandler
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.deepmatcha.mad.contract.ApiResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicCrawlAgentTest {
    @Test
    fun `reads links returned by the renderer and reports visited sources`() = runBlocking {
        val requests = mutableListOf<JsonObject>()
        val agentServer = PersonalServerClient { uri, _, body ->
            assertEquals("/v1/chat/completions", uri.path)
            requests += JsonParser.parseString(body).asJsonObject
            serverReply(when (requests.size) {
                1 -> call("step-1", "L1")
                2 -> call("step-2", "L2")
                else -> """{"finish_reason":"stop","message":{"content":"Sample date: June 4","tool_calls":[]}}"""
            })
        }
        val visits = mutableListOf<String>()
        val reader = DynamicPageReader { uri ->
            visits += uri.toString()
            ApiResult.Success(when (uri.path) {
                "/start" -> RenderedPage("Dynamically rendered index", listOf(
                    RenderedLink("https://other.example.test/elsewhere", "Offsite"),
                    RenderedLink("#here", "This document"),
                    RenderedLink("detail?sample=example", "Detail"),
                ), finalUrl = URI("$base/docs/index?version=test"))
                "/docs/detail" -> RenderedPage("Sample detail", listOf(RenderedLink("/final", "Final")))
                else -> RenderedPage("Sample date: June 4", emptyList())
            })
        }

        val result = (DynamicCrawlAgent(agentServer, reader).run(config, base + "/start", "Find a date")
            as ApiResult.Success).data
        assertEquals("Sample date: June 4", result.answer)
        assertEquals(listOf("$base/start", "$base/docs/detail?sample=example", "$base/final"), visits)
        assertEquals(listOf("$base/docs/index?version=test", "$base/docs/detail?sample=example", "$base/final"), result.visitedUrls)
        assertEquals(3, requests.size)
        assertEquals("open_link",
            requests[0].getAsJsonArray("tools")[0].asJsonObject.getAsJsonObject("function")["name"].asString)
        assertFalse(requests[0].toString().contains("other.example.test"))
        assertFalse(requests[0].toString().contains("sample=example"))
        assertFalse(requests[0].toString().contains("version=test"))
        val toolMessage = requests[1].getAsJsonArray("messages").last().asJsonObject
        assertEquals("tool", toolMessage["role"].asString)
        assertEquals("step-1", toolMessage["tool_call_id"].asString)
        assertTrue(toolMessage["content"].asString.contains("Sample detail"))
    }

    @Test
    fun `page fetch resolves each Location against its sending URL and bounds the final body`() {
        val paths = CopyOnWriteArrayList<String>()
        withPageServer({ exchange ->
            paths += exchange.requestURI.toString()
            when (exchange.requestURI.toString()) {
                "/start" -> exchange.redirect(302, "docs/index")
                "/docs/index" -> exchange.redirect(307, "?v=2")
                "/docs/index?v=2" -> {
                    exchange.responseHeaders.set("Content-Type", "text/html; charset=UTF-8")
                    exchange.sendResponseHeaders(200, 4)
                    exchange.responseBody.write("page".toByteArray())
                }
                else -> exchange.sendResponseHeaders(404, -1)
            }
        }) { origin ->
            val start = origin.resolve("/start")
            val page = requireNotNull(fetchCrawlResource(origin, start, 4))
            assertEquals(listOf("/start", "/docs/index", "/docs/index?v=2"), paths)
            assertEquals(origin.resolve("/docs/index?v=2"), page.url)
            assertEquals("page", page.bytes.decodeToString())
            assertNull(fetchCrawlResource(origin, start, 3))

            paths.clear()
            var remainingTransfers = 2
            assertNull(fetchCrawlResource(origin, start, 4) { remainingTransfers-- > 0 })
            assertEquals(listOf("/start", "/docs/index"), paths)
        }
    }

    @Test
    fun `page redirects and subresources neither send private headers nor use the global cookie handler`() {
        val paths = CopyOnWriteArrayList<String>()
        val headerNames = CopyOnWriteArrayList<String>()
        val cookieCalls = CopyOnWriteArrayList<String>()
        val handler = object : CookieHandler() {
            override fun get(uri: URI, requestHeaders: Map<String, List<String>>): Map<String, List<String>> {
                cookieCalls += "get ${uri.path}"
                return mapOf("Cookie" to listOf("ui_theme=light"))
            }

            override fun put(uri: URI, responseHeaders: Map<String, List<String>>) {
                cookieCalls += "put ${uri.path}"
            }
        }
        val html = """<link rel="stylesheet" href="/asset.css">"""
        withPageServer({ exchange ->
            val path = exchange.requestURI.path
            paths += path
            headerNames.addAll(exchange.requestHeaders.keys)
            when (path) {
                "/start" -> {
                    exchange.responseHeaders.set("Set-Cookie", "ui_theme=dark; Path=/")
                    exchange.redirect(302, "docs/page")
                }
                "/docs/page", "/asset.css" -> {
                    val page = path == "/docs/page"
                    val body = (if (page) html else "body{}").encodeToByteArray()
                    exchange.responseHeaders.set("Content-Type", if (page) "text/html; charset=UTF-8" else "text/css")
                    exchange.sendResponseHeaders(200, body.size.toLong())
                    exchange.responseBody.write(body)
                }
                else -> exchange.sendResponseHeaders(404, -1)
            }
        }) { origin ->
            val previous = CookieHandler.getDefault()
            var transfers = 0
            val allowTransfer = { ++transfers <= 3 }
            try {
                CookieHandler.setDefault(handler)
                val start = origin.resolve("/start")
                val document = requireNotNull(fetchCrawlResource(start, start, 128, allowTransfer))
                assertEquals(origin.resolve("/docs/page"), document.url)
                assertEquals("text/html", document.mime)
                assertEquals("UTF-8", document.encoding)
                assertEquals(html, document.bytes.decodeToString())
                val asset = requireNotNull(fetchCrawlResource(document.url, document.url.resolve("/asset.css"), 128, allowTransfer))
                assertEquals("text/css", asset.mime)
                assertEquals("body{}", asset.bytes.decodeToString())
            } finally {
                CookieHandler.setDefault(previous)
            }
            assertEquals(listOf("/start", "/docs/page", "/asset.css"), paths)
            assertEquals(3, transfers)
            for (name in listOf("Cookie", "Cookie2", "Authorization", "Proxy-Authorization", "X-Api-Key")) {
                assertFalse(name, headerNames.any { it.equals(name, ignoreCase = true) })
            }
            assertEquals(emptyList<String>(), cookieCalls)
        }
    }

    @Test
    fun `page fetch rejects unsafe hops loops and overlong chains before making the request`() {
        val paths = CopyOnWriteArrayList<String>()
        withPageServer({ exchange ->
            paths += "wrong origin"
            exchange.sendResponseHeaders(200, -1)
        }) { other ->
            withPageServer({ exchange ->
                val path = exchange.requestURI.path
                paths += path
                when (path) {
                    "/start" -> exchange.redirect(301, "/port")
                    "/port" -> exchange.redirect(308, "$other/elsewhere")
                    "/userinfo" -> exchange.redirect(303, "//user@127.0.0.1:${exchange.localAddress.port}/secret")
                    "/loop" -> exchange.redirect(302, "/loop#again")
                    "/4" -> exchange.sendResponseHeaders(200, -1)
                    "/-1", "/0", "/1", "/2", "/3" -> exchange.redirect(302, "/${path.drop(1).toInt() + 1}")
                    else -> exchange.sendResponseHeaders(404, -1)
                }
            }) { origin ->
                for (path in listOf("/start", "/userinfo", "/loop", "/-1")) {
                    assertNull(fetchCrawlResource(origin, origin.resolve(path), 8))
                }
                assertEquals(listOf("/start", "/port", "/userinfo", "/loop", "/-1", "/0", "/1", "/2", "/3"), paths)
                assertEquals(origin.resolve("/4"), fetchCrawlResource(origin, origin.resolve("/0"), 8)?.url)
            }
        }
    }

    private fun withPageServer(handler: (HttpExchange) -> Unit, test: (URI) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { it.use(handler) }
        server.start()
        try {
            test(URI("http://127.0.0.1:${server.address.port}"))
        } finally {
            server.stop(0)
        }
    }

    private fun HttpExchange.redirect(status: Int, location: String) {
        responseHeaders.set("Location", location)
        sendResponseHeaders(status, -1)
    }

    @Test
    fun `never opens undiscovered links and stops after the page and turn budgets`() = runBlocking {
        val paths = mutableListOf<String>()
        var requests = 0
        var toolResult: String? = null
        val agentServer = PersonalServerClient { _, _, body ->
            val messages = JsonParser.parseString(body).asJsonObject.getAsJsonArray("messages")
            if (requests++ > 0) toolResult = messages.last().asJsonObject["content"].asString
            val link = if (requests == 1) "https://other.example.test" else "L${(requests - 1).coerceAtMost(6)}"
            serverReply(call("step-$requests", link))
        }
        val reader = DynamicPageReader { url: URI ->
            paths += url.path
            val next = (url.path.removePrefix("/").toInt() + 1)
            ApiResult.Success(RenderedPage("Page ${url.path}", listOf(RenderedLink("/$next", "Next")),
                finalUrl = url.resolve("/rendered${url.path}")))
        }
        val result = DynamicCrawlAgent(agentServer, reader).run(config, "$base/1", "Read pages")
        assertEquals("crawl_step_limit", (result as ApiResult.Failure).detail)
        assertEquals((1..6).map { "/$it" }, paths)
        assertEquals(8, requests)
        assertTrue(toolResult.orEmpty().contains("crawl_page_limit"))
    }

    private fun call(id: String, link: String) =
        """{"finish_reason":"tool_calls","message":{"content":null,"tool_calls":[{
           "id":"$id","type":"function","function":{"name":"open_link","arguments":"{\"linkId\":\"$link\"}"}
        }]}}"""

    private fun serverReply(choice: String) = ApiResult.Success(PersonalServerResponse(200, """{"choices":[$choice]}"""))

    private val base = "https://docs.example.test"
    private val config = PersonalServerConfig("https://model.example.test/v1", "sample-slm", "")
}
