package com.dino.message.mainpage.presentation.util

import com.dino.message.mainpage.domain.model.MessageList

data class ContactsDeltaApplyResult(
    val contacts: List<MessageList?>,
    val insertedNewContact: Boolean,
)

object ContactsDeltaReducer {

    /** Offset pages can overlap after a live insertion. Only changes received
     * during this refresh have precedence over its server snapshot. */
    fun mergePage(
        current: List<MessageList?>,
        page: List<MessageList>,
        refresh: Boolean,
        live: Set<String>,
        opened: Set<String>,
    ): List<MessageList> {
        val retained = current.filterNotNull().filter { !refresh || it.username in live }
        val result = retained.associateByTo(linkedMapOf()) { it.username }
        for (incoming in page) {
            val name = incoming.username
            val existing = result[name]
            if (existing != null && !refresh) continue
            val item = if (existing == null) incoming else incoming.copy(
                time = existing.time,
                lastMessageType = existing.lastMessageType,
                newMessage = existing.newMessage,
            )
            result[name] = if (name in opened) item.copy(newMessage = false) else item
        }
        return result.values.toList()
    }

    fun apply(
        currentContacts: List<MessageList?>,
        contactUsername: String,
        hasUnread: Boolean,
        messageTimestamp: String,
        messageType: String?,
    ): ContactsDeltaApplyResult {
        val currentItems = currentContacts.toMutableList()
        val existingIndex = currentItems.indexOfFirst { it?.username == contactUsername }
        val existingItem = if (existingIndex >= 0) currentItems.removeAt(existingIndex) else null

        val mergedItem = if (existingItem != null) {
            existingItem.copy(
                time = messageTimestamp.ifBlank { existingItem.time },
                newMessage = hasUnread,
                lastMessageType = messageType ?: existingItem.lastMessageType,
            )
        } else {
            MessageList(
                username = contactUsername,
                displayName = contactUsername,
                time = messageTimestamp,
                newMessage = hasUnread,
                lastMessageType = messageType,
            )
        }

        currentItems.add(0, mergedItem)
        return ContactsDeltaApplyResult(
            contacts = currentItems,
            insertedNewContact = existingItem == null,
        )
    }
}
