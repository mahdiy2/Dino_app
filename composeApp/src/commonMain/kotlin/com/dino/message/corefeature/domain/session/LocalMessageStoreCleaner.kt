package com.dino.message.corefeature.domain.session

interface LocalMessageStoreCleaner {
    suspend fun clearConversationCache(account: String)
}
