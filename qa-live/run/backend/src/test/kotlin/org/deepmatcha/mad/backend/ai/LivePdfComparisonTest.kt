package org.deepmatcha.mad.backend.ai

import java.io.File
import com.google.gson.JsonParser
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.deepmatcha.mad.contract.*
import org.deepmatcha.mad.demo.DemoMadDependencies
import org.junit.Assert.*
import org.junit.Test

class LivePdfComparisonTest {
    @Test fun discoverNewAssignment() = runBlocking {
        val qa = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "workbook.pdf").isFile }
        val notice = File(qa, "notice.txt").readText().trim()
        val course = Course("qa", "현장실습", SourceRef(Provider.SCHOOL, "qa", null, null), true,
            SyncStatus(SyncState.IDLE, null, null, null))
        val doc = SchoolDocumentRef("qa-notice", course.id, "실습실 알림", ResourceKind.NOTICE)
        val reads = mutableSetOf<String>()
        val school = object : SchoolRepository by DemoMadDependencies.create().school {
            override fun observeCourses() = flowOf(listOf(course))
            override suspend fun listDocuments(courseId: String) = ApiResult.Success(listOf(doc))
            override suspend fun readDocument(id: String): ApiResult<List<DocumentSection>> {
                assertEquals(doc.id, id)
                println("readDocument($id): $notice")
                reads += id
                return ApiResult.Success(listOf(DocumentSection(null, notice)))
            }
        }
        var pageTwo = ""
        val pdf = ComparisonPdf("실습 안내") {
            val p = ProcessBuilder("pdftotext", "-layout", File(qa, "workbook.pdf").path, "-").start()
            val pages = p.inputStream.bufferedReader().readText().trimEnd().split('\u000c')
            assertEquals(0, p.waitFor())
            assertEquals(2, pages.size)
            pageTwo = pages[1].trim().replace(Regex("\\s+"), " ")
            reads += "pdf"
            println("PDF page 2: $pageTwo")
            ApiResult.Success(pages.mapIndexed { i, text -> DocumentSection(i + 1, text.trim()) })
        }
        val model = "test-model"
        // Observe responses without replacing the production HTTP implementation.
        val real = PersonalServerClient::class.java.getDeclaredField("transport").apply { isAccessible = true }
            .get(PersonalServerClient()) as PersonalServerTransport
        val client = PersonalServerClient { uri, key, body ->
            assertEquals("https://model.example.invalid/v1/chat/completions", uri.toString())
            assertEquals("", key)
            assertEquals(model, JsonParser.parseString(body).asJsonObject["model"].asString)
            println("${java.time.Instant.now()} POST $uri model=$model")
            real.execute(uri, key, body).also { r ->
                if (r is ApiResult.Success) {
                    val json = JsonParser.parseString(r.data.body).asJsonObject
                    val choice = json.getAsJsonArray("choices")?.firstOrNull()?.asJsonObject
                    val message = choice?.getAsJsonObject("message")
                    println("HTTP ${r.data.status} model=${json["model"]} finish=${choice?.get("finish_reason")} calls=${message?.get("tool_calls")} content=${message?.get("content")}")
                } else println(r)
            }
        }
        val result = runSchoolScheduleComparison(client, PersonalServerConfig("https://model.example.invalid/v1", model, ""),
            "공지와 첨부 문서를 비교해 새로 공개된 과제인지, 정확한 과제명(원문), 마감 일시와 시간대, 제출 형식과 수량, 해야 할 일의 요점을 알려줘.", school, listOf(pdf))
        println("RESULT $result")
        assertEquals(setOf(doc.id, "pdf"), reads)
        assertTrue("unverified: $result", result is ApiResult.Success)
        val data = (result as ApiResult.Success).data
        fun cited(label: String, text: String) = data.sources.any { it.contains(label) &&
            it.substringAfter(" — “", "").removeSuffix("”").let { q -> q.length >= 4 && text.contains(q) } }
        assertTrue(cited("공지 · 실습실 알림", notice))
        assertTrue(cited("실습 안내 · 2쪽", pageTwo))
        val a = data.answer
        for (pat in listOf("새|신규", "Cobalt Finch 73", "2026\\D+12\\D+19", "18[:시]\\s*40|오후\\s*6[:시]\\s*40", "KST|한국\\s*(표준)?\\s*시", "TSV",
            "한\\s*(개|파일)|1\\s*(개|파일)|하나|단일|한\\s*건|1부", "파란|파랑|청색|푸른|blue", "타일|tile", "세[어고기]|개수|수량|갯수|센|계수|count", "너비|폭|width", "중앙|중위|중간값|median")) {
            assertTrue("missing $pat: $a", Regex(pat, RegexOption.IGNORE_CASE).containsMatchIn(a))
        }
    }
}
