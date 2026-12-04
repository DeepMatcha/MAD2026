package org.deepmatcha.mad.backend.ai

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.Closeable
import java.net.CookieHandler
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class CrawlResourceTest {
    @Test fun resolvesEachRedirectWithoutUsingTheGlobalCookieHandler() {
        val headers = CopyOnWriteArrayList<String>()
        Loopback { exchange ->
            headers.addAll(exchange.requestHeaders.keys)
            exchange.responseHeaders.set("Set-Cookie", "fixture=received; Path=/")
            when (exchange.requestURI.toString()) {
                "/course/start" -> exchange.reply(301, "../materials/")
                "/materials/" -> exchange.reply(307, "week1/notice")
                "/materials/week1/notice" -> exchange.reply(302, "?version=2")
                "/materials/week1/notice?version=2" -> exchange.reply(200, body = "fixture document")
                else -> exchange.reply(404)
            }
        }.use { site ->
            val reads = AtomicInteger()
            val writes = AtomicInteger()
            val handler = object : CookieHandler() {
                override fun get(uri: URI, requestHeaders: Map<String, List<String>>): Map<String, List<String>> {
                    reads.incrementAndGet()
                    return mapOf("Cookie" to listOf("fixture=stored"), "Cookie2" to listOf("\$Version=\"1\""))
                }

                override fun put(uri: URI, responseHeaders: Map<String, List<String>>) {
                    writes.incrementAndGet()
                }
            }
            val previous = CookieHandler.getDefault()
            val result = try {
                CookieHandler.setDefault(handler)
                fetchCrawlResource(site.start, site.start, 32)
            } finally {
                CookieHandler.setDefault(previous)
            }
            val final = "/materials/week1/notice?version=2"
            assertEquals(listOf("/course/start", "/materials/", "/materials/week1/notice", final), site.requests)
            assertEquals(site.start.resolve(final), result?.url)
            assertEquals("text/html", result?.mime)
            assertEquals("UTF-8", result?.encoding)
            assertEquals("fixture document", result?.bytes?.decodeToString())
            for (name in listOf("Cookie", "Cookie2", "Authorization", "Proxy-Authorization")) {
                assertFalse(name, headers.any { it.equals(name, ignoreCase = true) })
            }
            assertEquals(0, reads.get())
            assertEquals(0, writes.get())
        }
    }

    @Test fun invalidOffOriginAndLoopingDestinationsAreNotOpened() {
        Loopback { it.reply(200, body = "other origin") }.use { other ->
            Loopback { exchange ->
                val port = exchange.localAddress.port
                val location = when (exchange.requestURI.path) {
                    "/invalid" -> "not a uri"
                    "/host" -> "//localhost:$port/page"
                    "/port" -> other.start.toString()
                    "/scheme" -> "https://127.0.0.1:$port/page"
                    "/userinfo" -> "http://user@127.0.0.1:$port/page"
                    "/loop" -> "/loop"
                    else -> null
                }
                exchange.reply(302, location)
            }.use { site ->
                val paths = listOf("/missing", "/invalid", "/host", "/port", "/scheme", "/userinfo", "/loop")
                for (path in paths) {
                    var attempts = 0
                    assertNull(path, fetchCrawlResource(site.start, site.start.resolve(path), 32,
                        allowRequest = { ++attempts == 1 }))
                    assertEquals(path, 1, attempts)
                }
                assertEquals(paths, site.requests)
                assertEquals(emptyList<String>(), other.requests)
            }
        }
    }

    @Test fun redirectsCannotBypassTheHopLimit() {
        Loopback { exchange ->
            val hop = exchange.requestURI.path.removePrefix("/").toInt()
            if (hop < 6) exchange.reply(308, "/${hop + 1}") else exchange.reply(200, body = "late")
        }.use { site ->
            assertNull(fetchCrawlResource(site.start, site.start.resolve("/0"), 32))
            assertEquals((0..5).map { "/$it" }, site.requests)
        }
    }

    @Test fun byteLimitAppliesToTheRedirectedBody() {
        Loopback { exchange ->
            if (exchange.requestURI.path == "/course/start") exchange.reply(303, "final")
            else exchange.reply(200, body = "four")
        }.use { site ->
            assertNull(fetchCrawlResource(site.start, site.start, 3))
            assertEquals("four", fetchCrawlResource(site.start, site.start, 4)?.bytes?.decodeToString())
        }
    }

    @Test fun aRedirectConsumesTheSameRequestBudgetAsTheOriginalUrl() {
        Loopback { it.reply(302, "final") }.use { site ->
            var remaining = 1
            assertNull(fetchCrawlResource(site.start, site.start, 32, allowRequest = { remaining-- > 0 }))
            assertEquals(listOf("/course/start"), site.requests)
        }
    }

    @Test fun nonRedirectStatusesIgnoreLocationAndAreNotRetried() {
        for (status in listOf(304, 401, 503)) {
            Loopback { exchange ->
                if (status == 401) exchange.responseHeaders.set("WWW-Authenticate", "Basic realm=\"fixture\"")
                if (status == 503) exchange.responseHeaders.set("Retry-After", "0")
                exchange.reply(status, "next", body = if (status == 304) "" else "not a document")
            }.use { site ->
                assertNull(fetchCrawlResource(site.start, site.start, 32))
                assertEquals(listOf("/course/start"), site.requests)
            }
        }
    }

    @Test fun cancellationAfterRedirectPropagatesWithoutOpeningAnotherConnection() {
        Loopback { it.reply(302, "next") }.use { site ->
            val stopped = CancellationException("fixture stopped")
            val thrown = assertThrows(CancellationException::class.java) {
                fetchCrawlResource(site.start, site.start, 32, checkActive = {
                    if (site.requests.isNotEmpty()) throw stopped
                })
            }
            assertSame(stopped, thrown)
            assertEquals(listOf("/course/start"), site.requests)
        }
    }

    @Test fun cancellationWhileReadingTheBodyPropagates() {
        Loopback { it.reply(200, body = "x".repeat(9000)) }.use { site ->
            val stopped = CancellationException("fixture stopped")
            var checksDuringRead = 0
            val thrown = assertThrows(CancellationException::class.java) {
                fetchCrawlResource(site.start, site.start, 9000, checkActive = {
                    if (site.requests.isNotEmpty() && ++checksDuringRead == 2) throw stopped
                })
            }
            assertSame(stopped, thrown)
        }
    }

    private class Loopback(handle: (HttpExchange) -> Unit) : Closeable {
        val requests = CopyOnWriteArrayList<String>()
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                exchange.use {
                    requests.add(it.requestURI.toString())
                    handle(it)
                }
            }
            start()
        }
        val start = URI("http://127.0.0.1:${server.address.port}/course/start")

        override fun close() = server.stop(0)
    }

    private fun HttpExchange.reply(status: Int, location: String? = null, body: String = "") {
        if (location != null) responseHeaders.set("Location", location)
        responseHeaders.set("Content-Type", "text/html; charset=UTF-8")
        val bytes = body.encodeToByteArray()
        sendResponseHeaders(status, if (bytes.isEmpty()) -1L else bytes.size.toLong())
        if (bytes.isNotEmpty()) responseBody.write(bytes)
    }
}
