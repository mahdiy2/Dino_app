package com.dino.message.chatfeature.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dino.message.chatfeature.data.local.MessageLocalEntity
import com.dino.message.corefeature.data.db.MessageDatabase
import com.dino.message.groupfeature.data.db.GroupMessageDao
import com.dino.message.groupfeature.data.local.GroupMessageLocalEntity
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import com.dino.message.corefeature.data.socket.RoomSocketOutboundQueueStore
import com.dino.message.corefeature.data.socket.SealedStoryReply
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject
import java.time.Instant
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ChatStorageRegressionTest {

    private lateinit var database: MessageDatabase
    private lateinit var messageDao: MessageDao
    private lateinit var groupMessageDao: GroupMessageDao

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(context, MessageDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        messageDao = database.messageDao()
        groupMessageDao = database.groupMessageDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun fileBackedInstancesObserveIndependentStoryAdmissions() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "invalidation-${UUID.randomUUID()}.db"
        fun open() = MessageDatabase.configure(
            Room.databaseBuilder(context, MessageDatabase::class.java, name).enableMultiInstanceInvalidation())
        val reader = open()
        try {
            val writer = open()
            try {
                val account = "login:fixture:alice"
                val observed = RoomSocketOutboundQueueStore(reader.socketOutboundQueueDao())
                val external = RoomSocketOutboundQueueStore(writer.socketOutboundQueueDao())
                assertTrue(observed.savedReplies(account).first().isEmpty())
                withTimeout(10_000) {
                    val notification = async { observed.savedReplies(account).first { it.isNotEmpty() } }
                    // Binding the invalidation service is asynchronous on cold start.
                    var sequence = 0L
                    while (!notification.isCompleted) {
                        delay(100)
                        sequence++
                        external.remember(account, sequence, "fixture",
                            SealedStoryReply("probe-$sequence", "sealed", "wrapped"))
                    }
                    assertTrue(notification.await().all { it.operationId.startsWith("probe-") })
                }
            } finally {
                writer.close()
            }
        } finally {
            reader.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun privateMessageQuery_isPaginatedAndNewestFirst() = runBlocking {
        for (index in 0 until 160) {
            messageDao.insertMessage(
                MessageLocalEntity(
                    messageId = "private-$index",
                    chatId = "chat-a",
                    senderOrReceiver = "user-a",
                    content = "message-$index",
                    timestamp = Instant.ofEpochSecond(index.toLong()).toString(),
                )
            )
        }
        for (index in 0 until 10) {
            messageDao.insertMessage(
                MessageLocalEntity(
                    messageId = "other-$index",
                    chatId = "chat-b",
                    senderOrReceiver = "user-b",
                    content = "other-$index",
                    timestamp = Instant.ofEpochSecond(index.toLong()).toString(),
                )
            )
        }

        val firstPage = messageDao.getMessagesByChatId(chatId = "chat-a", limit = 50, offset = 0)
        val secondPage = messageDao.getMessagesByChatId(chatId = "chat-a", limit = 50, offset = 50)

        assertEquals(50, firstPage.size)
        assertEquals(50, secondPage.size)
        assertEquals("private-159", firstPage.first().messageId)
        assertEquals("private-110", firstPage.last().messageId)
        assertEquals("private-109", secondPage.first().messageId)
        assertEquals("private-60", secondPage.last().messageId)
        assertTrue(firstPage.all { it.chatId == "chat-a" })
        assertTrue(secondPage.all { it.chatId == "chat-a" })
    }

    @Test
    fun groupMessageQuery_isPaginatedAndNewestFirst() = runBlocking {
        for (index in 0 until 140) {
            groupMessageDao.insertMessage(
                GroupMessageLocalEntity(
                    messageId = "group-$index",
                    groupId = 7,
                    sender = "sender-a",
                    content = "group-message-$index",
                    timestamp = Instant.ofEpochSecond(index.toLong()).toString(),
                )
            )
        }
        for (index in 0 until 8) {
            groupMessageDao.insertMessage(
                GroupMessageLocalEntity(
                    messageId = "group-other-$index",
                    groupId = 9,
                    sender = "sender-b",
                    content = "other-group-message-$index",
                    timestamp = Instant.ofEpochSecond(index.toLong()).toString(),
                )
            )
        }

        val firstPage = groupMessageDao.getMessagesByGroupId(groupId = 7, limit = 40, offset = 0)
        val secondPage = groupMessageDao.getMessagesByGroupId(groupId = 7, limit = 40, offset = 40)

        assertEquals(40, firstPage.size)
        assertEquals(40, secondPage.size)
        assertEquals("group-139", firstPage.first().messageId)
        assertEquals("group-100", firstPage.last().messageId)
        assertEquals("group-99", secondPage.first().messageId)
        assertEquals("group-60", secondPage.last().messageId)
        assertTrue(firstPage.all { it.groupId == 7 })
        assertTrue(secondPage.all { it.groupId == 7 })
    }

    @Test
    fun messageTables_keepCompositeIndexesForHistoryQueries() {
        assertIndexExists(tableName = "messages", expectedIndex = "index_messages_chatId_timestamp_id")
        assertIndexExists(tableName = "group_messages", expectedIndex = "index_group_messages_groupId_timestamp_id")
    }

    private fun installSchema(old: android.database.sqlite.SQLiteDatabase, version: Int) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val schema = instrumentation.context.assets
            .open("${MessageDatabase::class.java.name}/$version.json")
            .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }

        val entities = schema.getJSONArray("entities")
        for (index in 0 until entities.length()) {
            val entity = entities.getJSONObject(index)
            val table = entity.getString("tableName")
            old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = entity.optJSONArray("indices") ?: continue
            for (indexPosition in 0 until indices.length()) {
                old.execSQL(indices.getJSONObject(indexPosition).getString("createSql").replace("\${TABLE_NAME}", table))
            }
        }
        val setup = schema.getJSONArray("setupQueries")
        for (index in 0 until setup.length()) old.execSQL(setup.getString(index))
        old.version = schema.getInt("version")
    }

    @Test
    fun upgradeFrom19_preservesPendingReadAndBindsHistoryOnlyAfterProof() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "peer-upgrade-${UUID.randomUUID()}.db"
        val owner = "acct:fixture:alice"
        val peer = "a".repeat(64)
        fun open() = MessageDatabase.configure(Room.databaseBuilder(context, MessageDatabase::class.java, name))
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
                installSchema(old, 19)
                old.execSQL("""
                    INSERT INTO messages (account, messageId, chatId, senderOrReceiver, content, timestamp, messageType, isSeen)
                    VALUES (?, 'm19', 'bob', 'bob', 'fixture', '2099-01-01T00:00:00Z', 'text', 1)
                """.trimIndent(), arrayOf(owner))
                old.execSQL("""
                    INSERT INTO encrypted_inbox (account,messageId,conversation,ciphertext,pending,projected)
                    VALUES (?, 'm19', 'private:bob', '{}', 2, 1)
                """.trimIndent(), arrayOf(owner))
            }
            val migrated = open()
            try {
                val dao = migrated.messageDao()
                val original = checkNotNull(dao.getMessageByMessageId("m19", owner))
                assertNull(original.peerBinding)
                assertNull(dao.getMessageByMessageId("m19", "acct:other:alice"))
                dao.upsertMessagesByMessageId(listOf(original.copy(peerBinding = peer)))
                dao.upsertMessagesByMessageId(listOf(original))
                val conflict = runCatching {
                    dao.upsertMessagesByMessageId(listOf(original.copy(peerBinding = "b".repeat(64))))
                }.exceptionOrNull()
                assertTrue(conflict is IllegalStateException)
            } finally { migrated.close() }
            val reopened = open()
            try {
                assertEquals(peer, reopened.messageDao().getMessageByMessageId("m19", owner)?.peerBinding)
                val receipt = reopened.socketOutboundQueueDao().pending(owner).single()
                assertEquals("m19", receipt.messageId)
                assertEquals(2, receipt.pending)
            } finally { reopened.close() }
        } finally { context.deleteDatabase(name) }
    }

    @Test
    fun upgradeFromVersion13_preservesMessagesAndQueues() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val name = "migration-${UUID.randomUUID()}.db"
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
                installSchema(old, 13)
                old.execSQL("""
                    INSERT INTO messages (messageId, chatId, senderOrReceiver, content, timestamp, messageType, isSeen)
                    VALUES ('private-13', 'chat-a', 'alice', 'private payload', '2025-01-01T00:00:00Z', 'text', 0)
                """.trimIndent())
                old.execSQL("""
                    INSERT INTO group_messages (messageId, groupId, sender, content, timestamp, messageType, isSeen)
                    VALUES ('group-13', 7, 'alice', 'group payload', '2025-01-01T00:00:00Z', 'text', 0)
                """.trimIndent())
                old.execSQL("""
                    INSERT INTO socket_outbound_queue (queueId, event, ownerUsername, payloadType, attempts, nextAttemptAtMs, createdAtMs)
                    VALUES ('queued-13', 'send_message', 'alice', 'json', 2, 100, 50)
                """.trimIndent())
                old.execSQL("""
                    INSERT INTO crash_logs_queue
                    (eventId, appVersion, appVersionCode, threadName, exceptionType, stackTrace, occurredAtEpochMillis,
                    createdAtEpochMillis, deviceModel, deviceManufacturer, osVersion, sdkInt, buildType, sendAttempts)
                    VALUES ('crash-13', '1', 1, 'main', 'TestCrash', 'test stack', 50, 50, 'test', 'test', 'test', 37, 'debug', 1)
                """.trimIndent())
            }

            val migrated = MessageDatabase.configure(Room.databaseBuilder(context, MessageDatabase::class.java, name))
            try {
                assertEquals("private payload", migrated.messageDao().getMessagesByChatId("chat-a", 1, 0).single().content)
                assertEquals("group payload", migrated.groupMessageDao().getMessagesByGroupId(7, 1, 0).single().content)
                val queued = migrated.socketOutboundQueueDao().getAll().single()
                assertEquals("queued-13", queued.queueId)
                assertEquals(2, queued.attempts)
                assertEquals("crash-13", migrated.crashLogDao().getOldestPending(1).single().eventId)
                val history = migrated.conversationHistoryDao()
                history.write(ConversationHistoryCacheEntity("alice", "chat-a", "[]"))
                assertEquals("[]", history.read("alice", "chat-a"))
            } finally {
                migrated.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private fun assertIndexExists(tableName: String, expectedIndex: String) {
        val query = "PRAGMA index_list('$tableName')"
        database.openHelper.readableDatabase.query(query).use { cursor ->
            val nameColumn = cursor.getColumnIndexOrThrow("name")
            var found = false
            while (cursor.moveToNext()) {
                if (cursor.getString(nameColumn) == expectedIndex) {
                    found = true
                    break
                }
            }
            assertTrue("Expected index $expectedIndex on $tableName", found)
        }
    }
}
