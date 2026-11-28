package com.dino.message.chatfeature.presentation.viewmodel

internal interface ConversationHistoryCache {
    suspend fun read(account: String, conversation: String): ConversationHistoryStateHolder.Page?
    suspend fun write(account: String, conversation: String, page: ConversationHistoryStateHolder.Page)
}

internal fun ConversationHistoryStateHolder.Page.forOfflineCache(): ConversationHistoryStateHolder.Page {
    val encryptedRows = rows.filterNot { it.plaintext }
    return copy(
        rows = encryptedRows.sortedBy { it.timestamp }.takeLast(200),
        nextCursor = nextCursor.takeIf { encryptedRows.size <= 200 },
    )
}
