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
            ApiResult.Success(RenderedPage("Page ${url.path}", listOf(RenderedLink("/$next", "Next"))))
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
