package com.dino.message.chatfeature.presentation.viewmodel

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PrivateHistoryWindowTest {
    @Test fun offlineRequiresExactPeerEvenWithClockSkew() {
        val peer = "a".repeat(64)
        val offline = PrivateHistoryWindow(peer, null, cachedOnly = true)
        offline.confirm(listOf("legacy"))
        assertTrue(offline.acceptsPending(peer))
        assertFalse(offline.acceptsPending(null))
        assertFalse(offline.acceptsPending("b".repeat(64)))
        assertTrue(offline.visible("id", "", peer))
        assertFalse(offline.visible("id", "2099-01-01T00:00:00Z", "b".repeat(64)))
        assertFalse(offline.visible("legacy", "2099-01-01T00:00:00Z"))
        assertFalse(offline.visible(null, "", peer))
    }

    @Test
    fun replacementHidesOlderRowsEvenAfterLateConfirmation() {
        val floor = "2026-12-20T08:00:00.123456Z"
        val current = PrivateHistoryWindow("a".repeat(64), floor)
        current.confirm(listOf("old"))
        assertFalse(current.visible("old", "2026-12-20T08:00:00.123455Z"))
        assertFalse(current.visible("undated", ""))
        assertFalse(current.visible(null, floor))
        assertTrue(current.visible("first", floor))
        assertTrue(current.visible("next", "2026-12-20T08:00:01Z"))
    }

    @Test
    fun missingEvidenceRequiresCurrentVisitConfirmation() {
        for (window in listOf(PrivateHistoryWindow(null, null),
                PrivateHistoryWindow("bad", "2025-01-01T00:00:00Z"),
                PrivateHistoryWindow("a".repeat(64), "malformed"))) {
            assertFalse(window.visible("id", "2026-01-01T00:00:00Z"))
            window.confirm(listOf("id"))
            assertTrue(window.visible("id", "2026-01-01T00:00:00Z"))
            assertFalse(window.visible("other", "2026-01-01T00:00:00Z"))
        }
    }
}
