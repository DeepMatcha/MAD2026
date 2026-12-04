package org.deepmatcha.mad.backend.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticeServerApprovalTest {
    @Test fun approvalIsBoundToWholeDestinationAndModel() {
        val approved = PersonalAiSettings("https://example.com/team/v1", "classroom", true)
        assertTrue(approved.matchesDestination(approved.copy(hasCredential = false)))
        assertFalse(approved.matchesDestination(approved.copy(baseUrl = "https://example.com/other/v1")))
        assertFalse(approved.matchesDestination(approved.copy(baseUrl = "https://other.example/team/v1")))
        assertFalse(approved.matchesDestination(approved.copy(modelId = null)))
        assertFalse(approved.matchesDestination(approved.copy(modelId = "another")))
    }
}
