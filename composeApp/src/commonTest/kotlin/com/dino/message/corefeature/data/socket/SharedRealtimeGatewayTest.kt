package com.dino.message.corefeature.data.socket

import com.dino.message.corefeature.data.socket.SocketIoPacketCodec.IncomingPacket
import com.dino.message.corefeature.data.socket.SharedRealtimeGateway.SendResult
import com.dino.message.corefeature.domain.lifecycle.AppLifecycleDispatcher
import com.dino.message.corefeature.domain.lifecycle.AppLifecycleEvent
import kotlinx.coroutines.async
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SharedRealtimeGatewayTest {
    @Test
    fun transientAndAmbiguousErrorsKeepPrivateAckCorrelation() {
        fun failed(code: String) = SocketRetryPolicy.definitivePrivateFailure(
            kotlinx.serialization.json.buildJsonObject {
                put("client_message_id", kotlinx.serialization.json.JsonPrimitive("op"))
                put("code", kotlinx.serialization.json.JsonPrimitive(code))
            })
        for (code in listOf("bound_messaging_unavailable", "recipient_unverified", "stale_recipient_key",
                "database_unavailable", "receipts_busy", "unknown")) {
            assertEquals(false, failed(code), code)
        }
        assertTrue(failed("recipient_changed"))
        assertTrue(failed("invalid_content"))
    }

    @Test
    fun mapsSocketIoEventsAndRoundTripsDurablePayloads() {
        val payload = Json.parseToJsonElement("""{"list":[1,null,true],"text":"quoted"}""")
        assertEquals("""40{"token":"a\"b"}""", SocketIoPacketCodec.connectPacket("a\"b"))
        assertEquals("3probe", SocketIoPacketCodec.pongPacket("probe"))
        assertEquals(IncomingPacket.Event("pending_messages", listOf(payload, null)),
            SocketIoPacketCodec.decode("""42["pending_messages",$payload,null]"""))
        assertEquals(IncomingPacket.Ignore, SocketIoPacketCodec.decode("42[1]"))
        for (value in listOf(null, payload, true, 123L, "text")) {
            val encoded = SocketOutboundPayloadCodec.encodeValue(value)
            assertEquals(value, SocketOutboundPayloadCodec.decodeValue(encoded.payloadType, encoded.payloadBody))
        }
    }

    @Test
    fun boundTransportPreservesOriginalAckScope() = runTest {
        val store = MemoryStore()
        val connection = FakeConnection()
        val gateway = SharedRealtimeGateway({ "alice" }, { "token" }, store, backgroundScope,
            { testScheduler.currentTime }) { connection }
        val payload = Json.parseToJsonElement("""{"to":"bob","client_message_id":"id","reconcile_only":true}""")
        assertEquals(SendResult.STORAGE_FAILED, gateway.send("send_bound_message", payload))
        assertTrue(!gateway.sendWithoutRetry("send_bound_message", payload))
        assertEquals(SendResult.QUEUED, gateway.send("send_message", payload))
        gateway.connect()
        runCurrent()
        connection.packets.send(IncomingPacket.Connected)
        runCurrent()
        assertEquals("send_bound_message", connection.sent.single().first)
        val ack = Json.parseToJsonElement("""{"to":"bob","client_message_id":"id","message_id":"saved"}""")
        connection.packets.send(IncomingPacket.Event("message_sent", listOf(ack)))
        runCurrent()
        assertTrue(store.rows.isEmpty())
    }

    @Test
    fun legacyAttachmentAndMalformedBindingsNeverLeaveTheQueueInAProbe() {
        val raw = Json.parseToJsonElement("""{"to":"bob","client_message_id":"id","message":"sealed","attachment":{"url":"fixture"},"recipient_binding":"bad","recipient_public_key":"key"}""") as kotlinx.serialization.json.JsonObject
        val probe = SocketRetryPolicy.privateWire("send_message", raw)
        assertEquals(setOf("to", "client_message_id", "reconcile_only"), probe.keys)
        assertEquals("send_bound_message", SocketRetryPolicy.wireEvent("send_message", probe))
        val bound = kotlinx.serialization.json.JsonObject(raw +
            ("recipient_binding" to kotlinx.serialization.json.JsonPrimitive("a".repeat(64))))
        assertEquals(bound, SocketRetryPolicy.privateWire("send_message", bound))
        assertEquals(raw, SocketRetryPolicy.privateWire("send_group_message", raw))
    }

    @Test
    fun restoresQueuedMessagesAndWaitsForFreshAuth() = runTest {
        val store = MemoryStore()
        var token = "old"
        val connections = mutableListOf<FakeConnection>()
        fun gateway() = SharedRealtimeGateway({ "alice" }, { token }, store, backgroundScope,
            { testScheduler.currentTime }) { FakeConnection().also(connections::add) }
        val payload = Json.parseToJsonElement("""{"to":"bob","client_message_id":"id"}""")
        val original = gateway()
        assertEquals(SendResult.QUEUED, original.send("send_message", payload))
        assertEquals(SendResult.ALREADY_QUEUED, original.send("send_message", payload))
        original.disconnect()
        assertEquals(1, store.rows.size)

        val restored = gateway()
        val received = mutableListOf<List<Any?>>()
        restored.registerListener("chat", "new_message", received::add)
        assertTrue(restored.connect())
        runCurrent()
        val rejected = connections.last()
        rejected.packets.send(IncomingPacket.ConnectError("expired"))
        runCurrent()
        advanceTimeBy(20_000)
        assertEquals(SharedRealtimeGateway.State.AUTH_REJECTED, restored.connectionState.value)
        token = "new"
        restored.connect()
        runCurrent()
        val active = connections.last()
        assertEquals("new", active.tokens.single())
        active.packets.send(IncomingPacket.Connected)
        active.packets.send(IncomingPacket.Event("new_message", listOf(payload)))
        runCurrent()
        assertEquals(listOf<List<Any?>>(listOf(payload)), received)
        val probe = Json.parseToJsonElement("""{"to":"bob","client_message_id":"id","reconcile_only":true}""")
        assertEquals(listOf<Pair<String, Any?>>("send_bound_message" to probe), active.sent)
        assertEquals(1, store.rows.size)
        advanceTimeBy(7_000)
        runCurrent()
        assertEquals(listOf<Pair<String, Any?>>("send_bound_message" to probe, "send_bound_message" to probe), active.sent)
        val wrongAck = Json.parseToJsonElement("""{"to":"carol","client_message_id":"id","message_id":"saved"}""")
        active.packets.send(IncomingPacket.Event("message_sent", listOf(wrongAck)))
        runCurrent()
        assertEquals(1, store.rows.size)
        val ack = Json.parseToJsonElement("""{"to":"bob","client_message_id":"id","message_id":"saved"}""")
        active.packets.send(IncomingPacket.Event("message_sent", listOf(ack)))
        runCurrent()
        assertTrue(store.rows.isEmpty())

        active.packets.send(IncomingPacket.EngineClose)
        runCurrent()
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(listOf("new", "new"), active.tokens)
    }

    @Test
    fun rejectWrongOwnerAndIgnoreErrorsFromAnotherConversation() = runTest {
        val store = MemoryStore()
        val connection = FakeConnection()
        val gateway = SharedRealtimeGateway({ "alice" }, { "token" }, store, backgroundScope,
            { testScheduler.currentTime }) { connection }
        val foreign = Json.parseToJsonElement("""{"to":"bob","client_message_id":"id","_local_owner":"eve","_local_ciphertext":"sealed"}""")
        assertEquals(SendResult.DISCONNECTED, gateway.send("send_message", foreign))
        assertTrue(store.rows.isEmpty())
        gateway.connect()
        runCurrent()
        connection.packets.send(IncomingPacket.Connected)
        val message = Json.parseToJsonElement("""{"to":"bob","client_message_id":"id"}""")
        assertEquals(SendResult.QUEUED, gateway.send("send_message", message))
        runCurrent()
        val error = Json.parseToJsonElement("""{"to":"eve","client_message_id":"id","code":"blocked"}""")
        connection.packets.send(IncomingPacket.Event("message_error", listOf(error)))
        runCurrent()
        assertEquals(1, gateway.queuedOutboundCount.value)
        val probe = Json.parseToJsonElement("""{"to":"bob","client_message_id":"id","reconcile_only":true}""")
        assertEquals(listOf<Pair<String, Any?>>("send_bound_message" to probe), connection.sent)
    }

    @Test
    fun connectedGroupSendsRemainDurableAndCanBeAcknowledgedOutOfOrder() = runTest {
        val store = MemoryStore()
        val connection = FakeConnection()
        val gateway = SharedRealtimeGateway({ "alice" }, { "token" }, store, backgroundScope,
            { testScheduler.currentTime }) { connection }
        gateway.connect()
        runCurrent()
        connection.packets.send(IncomingPacket.Connected)
        runCurrent()

        val first = Json.parseToJsonElement("""{"group_id":1,"client_message_id":"first"}""")
        val second = Json.parseToJsonElement("""{"group_id":2,"client_message_id":"second"}""")
        assertEquals(SendResult.QUEUED, gateway.send("send_group_message", first))
        assertEquals(SendResult.QUEUED, gateway.send("send_group_message", second))
        assertEquals(2, store.rows.size)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf<Pair<String, Any?>>(
            "send_group_message" to first, "send_group_message" to second,
        ), connection.sent)
        assertEquals(2, store.rows.size)

        val ack = Json.parseToJsonElement("""{"group_id":2,"client_message_id":"second","message_id":"saved"}""")
        connection.packets.send(IncomingPacket.Event("group_message_sent", listOf(ack)))
        runCurrent()
        assertEquals(1, store.rows.size)
        assertEquals(first, SocketOutboundPayloadCodec.decodeValue(
            store.rows.values.single().payloadType, store.rows.values.single().payloadBody,
        ))
    }

    @Test
    fun groupDeleteRequiresScopedAckAndRetriesAfterLostConfirmation() = runTest {
        val store = MemoryStore()
        val connection = FakeConnection()
        val gateway = SharedRealtimeGateway({ "alice" }, { "token" }, store, backgroundScope,
            { testScheduler.currentTime }) { connection }
        val payload = Json.parseToJsonElement("""{"group_id":4,"message_id":"mid"}""")
        assertEquals(SendResult.QUEUED, gateway.send("delete_group_message_for_me", payload))
        runCurrent()
        connection.packets.send(IncomingPacket.Connected)
        runCurrent()
        assertEquals(1, connection.sent.size)
        connection.packets.send(IncomingPacket.Event("group_message_delete_confirmed", listOf(payload)))
        advanceTimeBy(7_001)
        runCurrent()
        assertEquals(2, connection.sent.size)
        assertEquals(1, store.rows.size)
        connection.packets.send(IncomingPacket.Event("group_message_delete_for_me_confirmed", listOf(payload)))
        runCurrent()
        assertTrue(store.rows.isEmpty())
    }

    @Test
    fun onlyExactDeletionRejectionPausesPendingOperation() = runTest {
        val store = MemoryStore()
        val connection = FakeConnection()
        val gateway = SharedRealtimeGateway({ "alice" }, { "token" }, store, backgroundScope,
            { testScheduler.currentTime }) { connection }
        val body = Json.parseToJsonElement("""{"group_id":4,"message_id":"mid"}""")
        assertEquals(SendResult.QUEUED, gateway.send("delete_group_message", body))
        runCurrent()
        connection.packets.send(IncomingPacket.Connected)
        runCurrent()
        suspend fun reject(op: String, group: Int, code: String) {
            val error = Json.parseToJsonElement(
                """{"operation":"$op","group_id":$group,"message_id":"mid","code":"$code"}""")
            connection.packets.send(IncomingPacket.Event("message_error", listOf(error)))
            runCurrent()
        }
        reject("delete_group_message_for_me", 4, "delete_forbidden")
        reject("delete_group_message", 5, "delete_forbidden")
        reject("delete_group_message", 4, "database_unavailable")
        assertEquals(1, gateway.queuedOutboundCount.value)
        reject("delete_group_message", 4, "delete_forbidden")
        assertEquals(0, gateway.queuedOutboundCount.value)
        assertEquals(Long.MAX_VALUE, store.rows.values.single().nextAttemptAtMs)
    }

    @Test
    fun accountSwitchKeepsOtherAccountsQueueIsolated() = runTest {
        val store = MemoryStore()
        var owner = "alice"
        val gateway = SharedRealtimeGateway({ owner }, { "token" }, store, backgroundScope,
            { testScheduler.currentTime }) { FakeConnection() }
        assertEquals(SendResult.QUEUED, gateway.send("send_message", "alice payload", "same-id"))
        owner = "bob"
        assertEquals(SendResult.QUEUED, gateway.send("send_message", "bob payload", "same-id"))
        assertEquals(1, gateway.queuedOutboundCount.value)
        gateway.disconnect(clearListeners = true)
        assertEquals(setOf("alice", "bob"), store.getAll().map { it.ownerUsername }.toSet())
    }

    @Test
    fun foregroundRestoresQueuedSendsAfterBackgroundSuspension() = runTest {
        val store = MemoryStore()
        val connections = mutableListOf<FakeConnection>()
        val gateway = SharedRealtimeGateway({ "alice" }, { "token" }, store, backgroundScope,
            { testScheduler.currentTime }) { FakeConnection().also(connections::add) }
        val dispatcher = AppLifecycleDispatcher()
        val binding = RealtimeRetryLifecycle(dispatcher, backgroundScope, gateway, suspendInBackground = true)
        try {
            dispatcher.dispatch(AppLifecycleEvent.ApplicationStarted)
            runCurrent()
            assertEquals(SendResult.QUEUED, gateway.send("send_message", "pending", "one"))
            dispatcher.dispatch(AppLifecycleEvent.EnteredBackground)
            runCurrent()
            assertEquals(SharedRealtimeGateway.State.DISCONNECTED, gateway.connectionState.value)
            binding.networkAvailable()
            runCurrent()
            assertEquals(1, connections.size)
            assertEquals(1, store.rows.size)

            dispatcher.dispatch(AppLifecycleEvent.ScreenStarted("chat", activeScreenCount = 1))
            runCurrent()
            assertEquals(2, connections.size)
            connections.last().packets.send(IncomingPacket.Connected)
            runCurrent()
            assertEquals(listOf<Pair<String, Any?>>("send_message" to "pending"), connections.last().sent)
            assertTrue(store.rows.isEmpty())
        } finally {
            binding.close()
        }
    }

    @Test
    fun reusedConnectionCannotDispatchRetiredLoginPackets() = runTest {
        val connection = FakeConnection()
        var identity = Any()
        val gateway = SharedRealtimeGateway({ "alice" }, { "same" }, MemoryStore(), backgroundScope,
            { testScheduler.currentTime }, loginIdentity = { identity }) { connection }
        var events = 0
        gateway.registerListener("screen", "event") { events++ }
        gateway.connect()
        runCurrent()
        val stale = connection.callback
        val packet = IncomingPacket.Event("event", emptyList())
        identity = Any()
        stale(packet)
        gateway.connect()
        runCurrent()
        stale(IncomingPacket.Connected)
        stale(packet)
        assertEquals(SharedRealtimeGateway.State.CONNECTING, gateway.connectionState.value)
        assertEquals(0, events)
        connection.callback(packet)
        assertEquals(1, events)
    }

    @Test
    fun blockedCommitAndWaitingSendCannotCrossRecreatedAccount() = runTest {
        val rows = MemoryStore()
        val blocked = CompletableDeferred<Unit>()
        val store = object : SocketOutboundQueueStore by rows {
            override suspend fun insert(item: SocketOutboundQueueRecord): Boolean {
                blocked.await()
                return rows.insert(item)
            }
        }
        var owner = "acct:old:alice"
        var login = Any()
        val gateway = SharedRealtimeGateway({ owner }, { "token" }, store, backgroundScope,
            { testScheduler.currentTime }, loginIdentity = { login }) { FakeConnection() }
        val payload = Json.parseToJsonElement("""{"chat_id":"bob","message_id":"one"}""")
        val first = async { gateway.send("delete_message", payload) }
        runCurrent()
        val waiting = async { gateway.send("delete_message", payload) }
        runCurrent()
        owner = "acct:new:alice"
        login = Any()
        blocked.complete(Unit)
        assertEquals(SendResult.QUEUED, first.await())
        assertEquals(SendResult.DISCONNECTED, waiting.await())
        assertEquals(0, gateway.queuedOutboundCount.value)
        assertEquals("acct:old:alice", rows.getAll().single().ownerUsername)
        assertEquals(SendResult.QUEUED, gateway.send("delete_message", payload))
        assertEquals(2, rows.getAll().size)
    }

    private class FakeConnection : SocketIoConnection {
        val packets = Channel<IncomingPacket>(Channel.UNLIMITED)
        lateinit var callback: suspend (IncomingPacket) -> Unit
        val tokens = mutableListOf<String>()
        val sent = mutableListOf<Pair<String, Any?>>()

        override suspend fun run(token: String, onPacket: suspend (IncomingPacket) -> Unit) {
            callback = onPacket
            tokens += token
            for (packet in packets) {
                if (packet == IncomingPacket.EngineClose) return
                onPacket(packet)
                if (packet is IncomingPacket.ConnectError) return
            }
        }

        override suspend fun send(event: String, payload: Any?): Boolean {
            sent += event to payload
            return true
        }
    }

    private class MemoryStore : SocketOutboundQueueStore {
        val rows = mutableMapOf<String, SocketOutboundQueueRecord>()
        override suspend fun getAll() = rows.values.toList()
        override suspend fun insert(item: SocketOutboundQueueRecord): Boolean {
            if (rows.containsKey(item.queueId) ||
                (item.dedupeKey != null && rows.values.any { it.dedupeKey == item.dedupeKey })
            ) return false
            rows[item.queueId] = item
            return true
        }
        override suspend fun deleteByQueueId(queueId: String) { rows.remove(queueId) }
        override suspend fun updateRetryState(queueId: String, attempts: Int, nextAttemptAtMs: Long) {
            rows[queueId]?.let { rows[queueId] = it.copy(attempts = attempts, nextAttemptAtMs = nextAttemptAtMs) }
        }
        override suspend fun clearAll() { rows.clear() }
    }
}
