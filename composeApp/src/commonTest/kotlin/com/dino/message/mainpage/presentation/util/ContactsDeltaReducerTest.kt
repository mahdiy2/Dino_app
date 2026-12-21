package com.dino.message.mainpage.presentation.util

import com.dino.message.mainpage.domain.model.MessageList
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.Test

class ContactsDeltaReducerTest {
    @Test
    fun readingAnOlderConversationDoesNotChangeRecencyDuringRefresh() {
        val recent = MessageList("alice", "Alice", time = "2026-04-20T12:00:00+01:00")
        val old = MessageList("bob", "Bob", time = "2026-04-20T10:00:00Z", newMessage = true)
        val read = ContactsDeltaReducer.apply(listOf(recent, old), "bob", false, old.time, "text")
        assertEquals(listOf("alice", "bob"), read.contacts.map { it?.username })
        assertFalse(read.contacts.last()!!.newMessage)
        val refreshed = ContactsDeltaReducer.mergePage(
            read.contacts, listOf(recent, old), true, setOf("bob"), emptySet(),
        )
        assertEquals(read.contacts, refreshed)
    }


    @Test
    fun overlappingOffsetPageCannotDuplicateOrRewindLiveContacts() {
        val live = MessageList("alice", "Alice", time = "new", newMessage = true)
        val next = MessageList("bob", "Bob", time = "older")
        val merged = ContactsDeltaReducer.mergePage(
            listOf(live), listOf(live.copy(time = "old", newMessage = false), next, next),
            false, emptySet(), emptySet(),
        )
        assertEquals(listOf(live, next), merged)
    }

    @Test
    fun refreshKeepsNewArrivalAndReadDuringFetchButDropsUnrelatedOldRows() {
        val live = MessageList("alice", "alice", time = "new", newMessage = true, lastMessageType = "image")
        val opened = MessageList("bob", "Bob", time = "earlier")
        val page = listOf(opened.copy(newMessage = true), MessageList("alice", "Alice", time = "old"))
        val merged = ContactsDeltaReducer.mergePage(
            listOf(live, opened, MessageList("gone", "Gone", time = "")), page,
            true, setOf("alice"), setOf("bob"),
        )
        assertEquals(listOf(live.copy(displayName = "Alice"), opened), merged)
        assertEquals(page, ContactsDeltaReducer.mergePage(merged, page, true, emptySet(), emptySet()))
    }

    @Test
    fun apply_updatesExistingContact_movesItToTop_andUsesDeltaValues() {
        val contacts = listOf(
            MessageList(
                username = "alice",
                displayName = "alice",
                time = "2026-04-20T10:00:00.000000Z",
                newMessage = false,
                lastMessageType = "text",
            ),
            MessageList(
                username = "bob",
                displayName = "bob",
                time = "2026-04-20T09:00:00.000000Z",
                newMessage = true,
                lastMessageType = "text",
            ),
        )

        val result = ContactsDeltaReducer.apply(
            currentContacts = contacts,
            contactUsername = "bob",
            hasUnread = false,
            messageTimestamp = "2026-04-21T08:00:00.000000Z",
            messageType = "image",
        )

        assertFalse(result.insertedNewContact)
        assertEquals("bob", result.contacts.first()?.username)
        assertFalse(result.contacts.first()?.newMessage ?: true)
        assertEquals("image", result.contacts.first()?.lastMessageType)
    }

    @Test
    fun apply_insertsMissingContact_atTopWithFallbackDisplayName() {
        val contacts = listOf<MessageList?>(
            null,
            MessageList(
                username = "alice",
                displayName = "alice",
                time = "",
                newMessage = false,
            ),
        )

        val result = ContactsDeltaReducer.apply(
            currentContacts = contacts,
            contactUsername = "bob",
            hasUnread = true,
            messageTimestamp = "2026-04-21T09:00:00.000000Z",
            messageType = "text",
        )

        assertTrue(result.insertedNewContact)
        assertEquals("bob", result.contacts.first()?.username)
        assertEquals("bob", result.contacts.first()?.displayName)
        assertTrue(result.contacts.first()?.newMessage ?: false)
    }

    @Test
    fun apply_keepsExistingTimestampWhenDeltaTimestampIsBlank() {
        val contacts = listOf(
            MessageList(
                username = "alice",
                displayName = "alice",
                time = "2026-04-20T10:00:00.000000Z",
                newMessage = false,
                lastMessageType = "audio",
            ),
        )

        val result = ContactsDeltaReducer.apply(
            currentContacts = contacts,
            contactUsername = "alice",
            hasUnread = true,
            messageTimestamp = "",
            messageType = null,
        )

        assertFalse(result.insertedNewContact)
        assertEquals("2026-04-20T10:00:00.000000Z", result.contacts.first()?.time)
        assertEquals("audio", result.contacts.first()?.lastMessageType)
        assertTrue(result.contacts.first()?.newMessage ?: false)
    }
}
