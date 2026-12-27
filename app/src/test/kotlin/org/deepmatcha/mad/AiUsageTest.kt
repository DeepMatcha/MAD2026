package org.deepmatcha.mad

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AiUsageTest {
    @Test fun quickAndAdvancedChoicesSurviveReopeningPreferencesWhileOff() {
        val preferences = memoryPreferences()
        val first = NoticeSummaryStore(preferences)
        assertEquals(AiUsage(), first.usage())
        first.setUsage(first.usage().select(AiMode.SERVER).select(AiMode.CRAWL).copy(enabled = false))
        val reopened = NoticeSummaryStore(preferences).usage()
        assertFalse(reopened.enabled)
        assertNull(reopened.activeProvider)
        assertEquals(AiMode.CRAWL, reopened.advancedMode)
        assertEquals(SummaryProvider.SERVER, reopened.provider)
        assertEquals(SummaryProvider.SERVER, reopened.copy(enabled = true).activeProvider)
        first.setUsage(reopened.select(AiMode.DEVICE))
        val afterDeviceSelection = NoticeSummaryStore(preferences).usage()
        assertEquals(AiMode.DEVICE, afterDeviceSelection.advancedMode)
        assertNull(afterDeviceSelection.activeProvider)
    }

    @Test fun navigationToResearchKeepsTheChosenSummaryProvider() {
        val device = AiUsage().select(AiMode.CRAWL)
        assertEquals(SummaryProvider.DEVICE, device.activeProvider)
        val server = device.select(AiMode.SERVER).select(AiMode.COMPARE)
        assertEquals(SummaryProvider.SERVER, server.activeProvider)
        assertEquals(AiMode.COMPARE, server.advancedMode)
    }

    @Test fun migratesLegacyUsageAndHandlesAnUnknownPersistedProviderWithoutInference() {
        assertNull(AiUsage.restore(mapOf("ai_enabled" to false)).activeProvider)
        val approved = AiUsage.restore(mapOf("server:synthetic-owner" to "{}"))
        assertEquals(SummaryProvider.SERVER, approved.activeProvider)
        assertNull(AiUsage.restore(mapOf("summary_provider" to "future-provider")).activeProvider)
    }

    @Test fun migratingAnotherOwnersServerPreferenceDoesNotGrantTransferPermission() = runBlocking {
        val store = NoticeSummaryStore(memoryPreferences(mapOf("server:other" to "legacy approval")))
        assertEquals(SummaryProvider.SERVER, store.usage().activeProvider)
        val approved = store.serverFor("current")
        assertNull(approved)
        val actual = noticeSummary("자료", "원문", store.usage().activeProvider,
            remote = approved?.let { { error("Other account's server consent used") } },
            local = { error("Other account's setting triggered E4B") })
        assertEquals(NoticeSummaryOrigin.EXCERPT, actual?.origin)
    }

    @Test fun foregroundCanvasApprovalSurvivesReopenOnlyForItsOwnerUrlAndModel() {
        val prefs = memoryPreferences()
        val destination = org.deepmatcha.mad.backend.ai.PersonalAiSettings("https://models.example.test/v1", "fixture", false)
        val first = NoticeSummaryStore(prefs)
        assertNull(first.canvasServerFor("A", destination))
        first.allowCanvasQuestions("A", destination)
        val reopened = NoticeSummaryStore(prefs)
        assertEquals(destination, reopened.canvasServerFor("A", destination))
        assertNull(reopened.serverFor("A"))
        assertNull(reopened.canvasServerFor("B", destination))
        assertNull(reopened.canvasServerFor("A", destination.copy(modelId = null)))
        assertNull(reopened.canvasServerFor("A", destination.copy(baseUrl = "https://different.example.test/v1")))
        assertEquals(SummaryProvider.DEVICE, reopened.usage().provider)
        reopened.allowCanvasQuestions("A", null)
        assertNull(first.canvasServerFor("A", destination))
    }

    private fun memoryPreferences(initial: Map<String, Any?> = emptyMap()): SharedPreferences {
        val values = initial.toMutableMap()
        val loader = javaClass.classLoader
        val editor = Proxy.newProxyInstance(loader, arrayOf(SharedPreferences.Editor::class.java)) { proxy, method, args ->
            when (method.name) {
                "putString", "putBoolean" -> { values[args[0] as String] = args[1]; proxy }
                "apply" -> null
                else -> error(method.name)
            }
        }
        return Proxy.newProxyInstance(loader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "getAll" -> values.toMap()
                "getString" -> values[args[0]] ?: args[1]
                "edit" -> editor
                else -> error(method.name)
            }
        } as SharedPreferences
    }
}
