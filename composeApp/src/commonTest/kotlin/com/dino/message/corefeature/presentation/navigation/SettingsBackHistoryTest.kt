package com.dino.message.corefeature.presentation.navigation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SettingsBackHistoryTest {
    private val feed = SettingsHistoryEntry("feed")
    private val profile = SettingsHistoryEntry("profile")
    private val settings = SettingsHistoryEntry("settings")

    @Test
    fun returnsNewestFirstAndStopsAtTheSignedInSessionBoundary() {
        val stack = listOf(
            SettingsHistoryEntry("old-session"),
            SettingsHistoryEntry("login", sessionBoundary = true),
            feed, profile, settings,
        )
        assertEquals(listOf(profile, feed), settingsHistoryAncestors(stack, settings.id))
        assertNull(settingsHistoryPopEntry(stack, settings.id, "old-session"))
    }

    @Test
    fun addressesEachInstanceByEntryIdAndPopsItsSuccessor() {
        val firstProfile = SettingsHistoryEntry("profile-1")
        val secondProfile = SettingsHistoryEntry("profile-2")
        val stack = listOf(feed, firstProfile, secondProfile, settings)
        assertEquals(2, settingsHistoryPopEntry(stack, settings.id, firstProfile.id))
        assertEquals(3, settingsHistoryPopEntry(stack, settings.id, secondProfile.id))
        assertEquals(1, settingsHistoryPopEntry(stack, settings.id, feed.id))
    }

    @Test
    fun rejectsStaleSettingsAndMissingAncestors() {
        val stack = listOf(feed, profile, settings, SettingsHistoryEntry("about"))
        assertTrue(settingsHistoryAncestors(stack, settings.id).isEmpty())
        assertNull(settingsHistoryPopEntry(stack, settings.id, profile.id))
        assertNull(settingsHistoryPopEntry(stack.dropLast(1), settings.id, "removed"))
        assertNull(settingsHistoryPopEntry(listOf(settings), settings.id, settings.id))
    }
}
