package com.dino.message.chatfeature.data

import com.dino.message.chatfeature.presentation.viewmodel.ConversationHistoryStateHolder.Page
import com.dino.message.chatfeature.presentation.viewmodel.ConversationHistoryStateHolder.Row
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalUuidApi::class)
class IndexedDbConversationHistoryCacheTest {
    @Test
    fun persistsCiphertextAcrossInstancesAndIsolatesAccountAndConversation() = runTest {
        val database = "history-test-${Uuid.random()}"
        val encrypted = Row("id", "alice", "timestamp", "ciphertext", "wrapped", false, null)
        val publicRoom = encrypted.copy(id = "public", body = "plaintext", encryptedKey = null, plaintext = true)

        IndexedDbConversationHistoryCache(database).write(
            account = "alice",
            conversation = "group:1",
            page = Page(listOf(encrypted, publicRoom), "older"),
        )

        val reopened = IndexedDbConversationHistoryCache(database)
        assertEquals(Page(listOf(encrypted), "older"), reopened.read("alice", "group:1"))
        assertNull(reopened.read("bob", "group:1"))
        assertNull(reopened.read("alice", "private:1"))

        reopened.write("alice", "group:1", Page(emptyList(), null))
        assertEquals(Page(emptyList(), null), reopened.read("alice", "group:1"))
    }
}
