package com.dino.message.chatfeature.presentation.viewmodel

internal interface ConversationHistoryCache {
    suspend fun read(account: String, conversation: String): ConversationHistoryStateHolder.Page?
    suspend fun write(account: String, conversation: String, page: ConversationHistoryStateHolder.Page)
}
