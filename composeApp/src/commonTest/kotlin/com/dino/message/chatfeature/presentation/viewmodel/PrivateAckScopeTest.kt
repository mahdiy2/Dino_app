package com.dino.message.chatfeature.presentation.viewmodel

import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.Test

class PrivateAckScopeTest {

    @Test
    fun `ackableMessageId returns id for active chat sender`() {
        val result = PrivateAckScope.ackableMessageId(
            sender = "alice",
            messageId = "msg-1",
            chatId = "alice",
            currentlyActiveChatId = "alice",
        )

        assertEquals("msg-1", result)
    }

    @Test
    fun `ackableMessageId returns null for different sender`() {
        val result = PrivateAckScope.ackableMessageId(
            sender = "bob",
            messageId = "msg-2",
            chatId = "alice",
            currentlyActiveChatId = "alice",
        )

        assertNull(result)
    }

    @Test
    fun `ackableMessageId returns null for blank message id`() {
        val result = PrivateAckScope.ackableMessageId(
            sender = "alice",
            messageId = "   ",
            chatId = "alice",
            currentlyActiveChatId = "alice",
        )

        assertNull(result)
    }

    @Test
    fun `ackableMessageId returns null when view model chat is no longer active`() {
        val result = PrivateAckScope.ackableMessageId(
            sender = "alice",
            messageId = "msg-stale",
            chatId = "alice",
            currentlyActiveChatId = "bob",
        )

        assertNull(result)
    }
}
