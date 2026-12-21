@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.dino.message.mainpage.presentation.util

import com.dino.message.mainpage.domain.model.MessageList

data class ContactsDeltaApplyResult(
    val contacts: List<MessageList?>,
    val insertedNewContact: Boolean,
)

object ContactsDeltaReducer {
    private fun instant(value: String?) = value?.takeIf { it.isNotBlank() }?.let {
        runCatching { kotlin.time.Instant.parse(it) }.getOrNull()
    }

    // Read confirmations carry the latest visible message time, which can be
    // much older than the notification itself. Preserve server order for ties.
    internal fun <T> byLatest(items: List<T>, time: (T) -> String?): List<T> =
        items.map { it to instant(time(it)) }.sortedByDescending { it.second }.map { it.first }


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
        return if (live.isEmpty()) result.values.toList() else byLatest(result.values.toList()) { it.time }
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

        if (existingItem != null && existingItem.time == mergedItem.time) {
            currentItems.add(existingIndex, mergedItem)
        } else {
            val stamp = instant(mergedItem.time)
            val index = if (stamp == null) 0 else currentItems.indexOfFirst { item ->
                instant(item?.time)?.let { it <= stamp } ?: true
            }.let { if (it < 0) currentItems.size else it }
            currentItems.add(index, mergedItem)
        }
        return ContactsDeltaApplyResult(
            contacts = currentItems,
            insertedNewContact = existingItem == null,
        )
    }
}
