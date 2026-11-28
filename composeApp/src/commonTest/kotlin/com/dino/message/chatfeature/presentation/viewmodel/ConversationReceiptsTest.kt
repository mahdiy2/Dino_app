package com.dino.message.chatfeature.presentation.viewmodel

import com.dino.message.chatfeature.domain.model.MessageDeliveryStatus
import com.dino.message.corefeature.data.socket.SharedRealtimeGateway
import com.dino.message.corefeature.data.socket.SocketIoConnection
import com.dino.message.corefeature.data.socket.SocketIoPacketCodec.IncomingPacket
import com.dino.message.corefeature.data.socket.SocketOutboundQueueRecord
import com.dino.message.corefeature.data.socket.SocketOutboundQueueStore
import com.dino.message.corefeature.presentation.navigation.AppRoute
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationReceiptsTest {
    @Test
    fun onlyRequestsReceiptsForOwnMessagesAndReadsIncomingOncePerConnection() = runTest {
        val transmissions = mutableListOf<Pair<String, JsonObject>>()
        val transport = object : SocketIoConnection {
            override suspend fun run(token: String, onPacket: suspend (IncomingPacket) -> Unit) {
                onPacket(IncomingPacket.Connected)
                awaitCancellation()
            }

            override suspend fun send(event: String, payload: Any?): Boolean {
                transmissions.add(event to (payload as JsonObject))
                return true
            }
        }
        val gateway = SharedRealtimeGateway(
            { "alice" }, { "token" }, EmptyQueue, backgroundScope, { testScheduler.currentTime },
        ) { transport }
        gateway.connect()
        runCurrent()
        val receipts = ConversationReceipts(AppRoute.Chat("bob"), "alice", gateway)
        val outgoing = ConversationHistoryStateHolder.Row("out", "alice", "", null, null, false, null)
        val incoming = outgoing.copy(id = "in", sender = "bob")
        val rows = listOf(outgoing, incoming)
        receipts.synchronize(rows, readable = false)
        assertEquals(listOf("get_delivered_messages", "get_seen_messages"), transmissions.map { it.first })
        receipts.synchronize(rows, readable = true)
        receipts.synchronize(rows, readable = true)
        assertEquals(
            listOf("get_delivered_messages", "get_seen_messages", "ack_messages", "mark_read_messages"),
            transmissions.map { it.first },
        )
        assertEquals(listOf("out", "out", "in", "in"), transmissions.map { (_, payload) ->
            payload.getValue("message_ids").jsonArray.single().jsonPrimitive.content
        })
        assertEquals(listOf("bob"), transmissions.map { it.second.getValue("chat_id").jsonPrimitive.content }.distinct())
        receipts.resetConnection()
        receipts.synchronize(rows, readable = true)
        assertEquals(8, transmissions.size)
    }

    @Test
    fun ignoresReceiptFromAnotherConversation() = runTest {
        val gateway = SharedRealtimeGateway(
            { "alice" }, { "" }, EmptyQueue, backgroundScope, { testScheduler.currentTime },
        ) { error("No connection needed") }
        val receipts = ConversationReceipts(AppRoute.GroupChat(42), "alice", gateway)
        val other = Json.parseToJsonElement("""{"group_id":43,"message_id":"out"}""")
        val matching = Json.parseToJsonElement("""{"group_id":42,"message_ids":["out"]}""")
        assertNull(receipts.decode("group_message_seen", other))
        assertEquals(MessageDeliveryStatus.SEEN to listOf("out"), receipts.decode("group_seen_messages_status", matching))
    }

    private object EmptyQueue : SocketOutboundQueueStore {
        override suspend fun getAll() = emptyList<SocketOutboundQueueRecord>()
        override suspend fun insert(item: SocketOutboundQueueRecord) = error("No queue operation expected")
        override suspend fun deleteByQueueId(queueId: String) = Unit
        override suspend fun updateRetryState(queueId: String, attempts: Int, nextAttemptAtMs: Long) = Unit
        override suspend fun clearAll() = Unit
    }
}
