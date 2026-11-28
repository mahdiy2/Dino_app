package com.dino.message.chatfeature.presentation.viewmodel

object PrivateAckScope {
    fun ackableMessageId(
        sender: String,
        messageId: String,
        chatId: String,
        currentlyActiveChatId: String?,
    ): String? {
        if (chatId.isBlank()) return null
        if (currentlyActiveChatId != chatId) return null

        if (sender.trim() != chatId) return null

        return messageId.trim().ifBlank { null }
    }
}
