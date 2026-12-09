package org.deepmatcha.mad.backend.ai

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import kotlinx.coroutines.runBlocking
import org.deepmatcha.mad.contract.ApiResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
                    RenderedLink("detail?sample=example", "Detail"),
                ), finalUrl = URI("$base/materials/index"))
                "/materials/detail" -> RenderedPage("Sample detail", listOf(RenderedLink("/final", "Final")))
                else -> RenderedPage("Sample date: June 4", emptyList())
            })
        }

        val result = (DynamicCrawlAgent(agentServer, reader).run(config, base + "/start", "Find a date")
            as ApiResult.Success).data
        assertEquals("Sample date: June 4", result.answer)
        assertEquals(listOf("$base/start", "$base/materials/detail?sample=example", "$base/final"), visits)
        assertEquals(listOf("$base/materials/index", "$base/materials/detail?sample=example", "$base/final"),
            result.visitedUrls)
        assertEquals(3, requests.size)
        assertEquals("open_link",
            requests[0].getAsJsonArray("tools")[0].asJsonObject.getAsJsonObject("function")["name"].asString)
        assertFalse(requests[0].toString().contains("other.example.test"))
        assertFalse(requests[0].toString().contains("sample=example"))
        val toolMessage = requests[1].getAsJsonArray("messages").last().asJsonObject
        assertEquals("tool", toolMessage["role"].asString)
        assertEquals("step-1", toolMessage["tool_call_id"].asString)
        assertTrue(toolMessage["content"].asString.contains("Sample detail"))
    }

    @Test
    fun `wide parallel batch returns every tool result and a final answer within the read limit`() = runBlocking {
        val ids = (3..13).map { "parallel-$it" }
        fun toolCall(id: String, link: Int) = JsonParser.parseString(call(id, "L$link")).asJsonObject
                .getAsJsonObject("message").getAsJsonArray("tool_calls")[0].toString()
        fun batch(calls: List<String>) =
            """{"finish_reason":"tool_calls","message":{"tool_calls":[${calls.joinToString()}]}}"""
        val first = listOf(toolCall("first-1", 1), toolCall("first-2", 2))
        val calls = ids.mapIndexed { index, id -> toolCall(id, index + 3) }
        var requests = 0
        val agentServer = PersonalServerClient { _, _, body ->
            val sent = JsonParser.parseString(body).asJsonObject
            when (requests++) {
                0 -> serverReply(batch(first))
                1 -> {
                    assertTrue(sent.has("tools"))
                    serverReply(batch(calls))
                }
                else -> {
                    assertFalse(sent.has("tools"))
                    val messages = sent.getAsJsonArray("messages").map { it.asJsonObject }
                    val outcomes = messages.filter { it["role"].asString == "tool" }
                    assertEquals(listOf("first-1", "first-2") + ids, outcomes.map { it["tool_call_id"].asString })
                    assertEquals(5, outcomes.count { it["content"].asString.contains("Document") })
                    assertEquals(8, outcomes.count { it["content"].asString.contains("crawl_page_limit") })
                    serverReply("""{"finish_reason":"stop","message":{"content":"Read five documents"}}""")
                }
            }
        }
        val visited = mutableListOf<String>()
        val reader = DynamicPageReader { uri ->
            visited += uri.path
            ApiResult.Success(if (uri.path == "/index") {
                RenderedPage("Index", (1..13).map { RenderedLink("/$it", "Document $it") })
            } else RenderedPage("Document ${uri.path}", emptyList()))
        }
        val result = DynamicCrawlAgent(agentServer, reader).run(config, "$base/index", "Find a deadline") as ApiResult.Success
        assertEquals(listOf("/index", "/1", "/2", "/3", "/4", "/5"), visited)
        assertEquals("Read five documents", result.data.answer)
        assertEquals(3, requests)
    }

    @Test
    fun `never opens undiscovered links and stops after the page and turn budgets`() = runBlocking {
        val paths = mutableListOf<String>()
        var requests = 0
        var denied: String? = null
        var finalHasTools = true
        val agentServer = PersonalServerClient { _, _, body ->
            val sent = JsonParser.parseString(body).asJsonObject
            val messages = sent.getAsJsonArray("messages")
            finalHasTools = sent.has("tools")
            if (requests++ == 1) denied = messages.last().asJsonObject["content"].asString
            val link = if (requests == 1) "https://other.example.test" else "L${(requests - 1).coerceAtMost(6)}"
            serverReply(call("step-$requests", link))
        }
        val reader = DynamicPageReader { url: URI ->
            paths += url.path
            val next = (url.path.removePrefix("/").toInt() + 1)
            ApiResult.Success(RenderedPage("Page ${url.path}", listOf(RenderedLink("/$next", "Next"))))
        }
        val result = DynamicCrawlAgent(agentServer, reader).run(config, "$base/1", "Read pages")
        assertEquals("crawl_step_limit", (result as ApiResult.Failure).detail)
        assertEquals((1..6).map { "/$it" }, paths)
        assertEquals(7, requests)
        assertTrue(denied.orEmpty().contains("crawl_link_not_listed"))
        assertFalse(finalHasTools)
    }

    private fun call(id: String, link: String) =
        """{"finish_reason":"tool_calls","message":{"content":null,"tool_calls":[{
           "id":"$id","type":"function","function":{"name":"open_link","arguments":"{\"linkId\":\"$link\"}"}
        }]}}"""

    private fun serverReply(choice: String) = ApiResult.Success(PersonalServerResponse(200, """{"choices":[$choice]}"""))

    private val base = "https://docs.example.test"
    private val config = PersonalServerConfig("https://model.example.test/v1", "sample-slm", "")
}
