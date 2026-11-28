package com.dino.message.chatfeature.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Upsert
import com.dino.message.chatfeature.presentation.viewmodel.ConversationHistoryCache
import com.dino.message.chatfeature.presentation.viewmodel.ConversationHistoryStateHolder.Page
import com.dino.message.chatfeature.presentation.viewmodel.forOfflineCache
import kotlinx.serialization.json.Json

@Entity(tableName = "conversation_history_cache", primaryKeys = ["account", "conversation"])
data class ConversationHistoryCacheEntity(
    val account: String,
    val conversation: String,
    val page: String,
)

@Dao
interface ConversationHistoryDao {
    @Query("SELECT page FROM conversation_history_cache WHERE account = :account AND conversation = :conversation")
    suspend fun read(account: String, conversation: String): String?

    @Upsert
    suspend fun write(entry: ConversationHistoryCacheEntity)
}

internal class RoomConversationHistoryCache(private val dao: ConversationHistoryDao) : ConversationHistoryCache {
    override suspend fun read(account: String, conversation: String): Page? =
        dao.read(account, conversation)?.let { Json.decodeFromString<Page>(it) }

    override suspend fun write(account: String, conversation: String, page: Page) {
        dao.write(ConversationHistoryCacheEntity(account, conversation, Json.encodeToString(page.forOfflineCache())))
    }
}
