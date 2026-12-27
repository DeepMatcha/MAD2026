package org.deepmatcha.mad

import org.deepmatcha.mad.backend.ai.PersonalAiSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalServerPolicyTest {
    @Test fun allowsHttpsInDebugAndReleaseWithOrWithoutApiKey() {
        for (debug in listOf(false, true)) {
            for (hasKey in listOf(false, true)) {
                assertTrue(isAllowedPersonalServerUrl("https://ai.example.edu", hasKey, debug))
                assertTrue(isAllowedPersonalServerUrl(" https://ai.example.edu:8443/proxy/v1/ ", hasKey, debug))
                assertTrue(isAllowedPersonalServerUrl("HTTPS://127.0.0.1:8443", hasKey, debug))
            }
        }
    }

    @Test fun allowsHttpOnlyForKeylessLoopback127001InDebugBuild() {
        assertTrue(isAllowedPersonalServerUrl("http://127.0.0.1", hasApiKey = false, allowDebugLoopbackHttp = true))
        assertTrue(isAllowedPersonalServerUrl("http://127.0.0.1:8000/v1", hasApiKey = false, allowDebugLoopbackHttp = true))
        assertFalse(isAllowedPersonalServerUrl("http://127.0.0.1:8000", hasApiKey = true, allowDebugLoopbackHttp = true))
        assertFalse(isAllowedPersonalServerUrl("http://127.0.0.1:8000", hasApiKey = false, allowDebugLoopbackHttp = false))
    }

    @Test fun rejectsNon127001HttpAndMalformedUrlsInAllBuilds() {
        val disallowed = listOf(
            "http://localhost:8000",
            "http://[::1]:8000",
            "http://192.168.0.10:8000",
            "http://10.0.0.5:8000",
            "http://172.16.0.5:8000",
            "http://127.0.0.2:8000",
            "http://127.0.0.1.evil.test:8000",
            "http://ai.example.edu",
            "http://user@127.0.0.1:8000",
            "http://127.0.0.1:8000?key=1",
            "http://127.0.0.1:8000#frag",
            "http://127.0.0.1:8000/v1/%2e%2e",
            "http://127.0.0.1:0",
            "https:///v1",
            "ftp://127.0.0.1",
            "",
        )
        for (url in disallowed) {
            assertFalse("debug should reject $url", isAllowedPersonalServerUrl(url, hasApiKey = false, allowDebugLoopbackHttp = true))
            assertFalse("release should reject $url", isAllowedPersonalServerUrl(url, hasApiKey = false, allowDebugLoopbackHttp = false))
        }
    }

    @Test fun savedSettingsPolicyRespectsCredentialAndBuildMode() {
        val debugLoopback = PersonalAiSettings("http://127.0.0.1:11434/v1", "llama", hasCredential = false)
        assertTrue(debugLoopback.isAllowedForBuild(allowDebugLoopbackHttp = true))
        assertFalse(debugLoopback.isAllowedForBuild(allowDebugLoopbackHttp = false))
        assertFalse(debugLoopback.copy(hasCredential = true).isAllowedForBuild(allowDebugLoopbackHttp = true))
        assertEquals("http://127.0.0.1:11434/v1", normalizedPersonalServerUrl(" http://127.0.0.1:11434/ "))
        assertEquals("https://ai.example.edu/v1", normalizedPersonalServerUrl("HTTPS://ai.example.edu/v1/"))
    }
}
