package com.dino.message.corefeature.data.socket

import com.dino.message.corefeature.data.background.AppLifecycleBackgroundTaskScheduler
import com.dino.message.corefeature.data.background.recoverMessages
import com.dino.message.corefeature.data.spref.SPrefManager
import com.dino.message.corefeature.data.spref.SecureKeyValueStore
import com.dino.message.corefeature.domain.logging.AppLogger
import com.dino.message.corefeature.domain.socket.RealtimeSocketEvents
import com.dino.message.corefeature.domain.socket.RealtimeSocketGateway.EmitWithRetryResult
import com.dino.message.corefeature.domain.system.AppClock
import com.dino.message.crashfeature.data.service.SocketDiagnostics
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AppSocketManagerTest {
    private inline fun <reified T> unused(): T =
        java.lang.reflect.Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            error("Unexpected platform access: ${method.name}")
        } as T

    @Test
    fun productionKoinGraphResolvesMessagingBeforeLoginAndRebindsRepositories() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val platform = org.koin.dsl.module {
            single<SecureKeyValueStore> { MemoryStore() }
            single<SecureKeyValueStore>(org.koin.core.qualifier.named("phoneKeys")) { MemoryStore() }
            single<com.dino.message.corefeature.domain.resource.StringResolver> { unused() }
            single<com.dino.message.corefeature.domain.upload.PlatformMediaMetadataExtractor> { unused() }
            single<com.dino.message.crashfeature.data.service.CrashUiLauncher> { unused() }
            single<com.dino.message.crashfeature.data.local.CrashLogDao> { unused() }
            single<com.dino.message.chatfeature.data.db.MessageDao> { unused() }
            single<com.dino.message.groupfeature.data.db.GroupMessageDao> { unused() }
            single<SocketOutboundQueueDao> { unused() }
            single<RealtimeSocketTransportFactory> { Transport() }
            single<AppLogger> { Diagnostics }
            single { AppLifecycleBackgroundTaskScheduler({}, scope = scope) }
            single<io.ktor.client.HttpClient> {
                com.dino.message.corefeature.data.remote.createAppHttpClient(
                    io.ktor.client.engine.okhttp.OkHttp, "http://127.0.0.1:1/")
            }
        }
        val app = org.koin.dsl.koinApplication {
            modules(com.dino.message.di.appModules + platform)
        }
        try {
            val graph = app.koin
            val prefs = graph.get<SPrefManager>()
            assertSame(prefs, graph.get<com.dino.message.corefeature.domain.session.AuthSessionStore>())
            assertSame(graph.get<RoomSocketOutboundQueueStore>(), graph.get<SocketOutboundQueueStore>())
            val gateway = graph.get<AppSocketManager>()
            assertSame(gateway, graph.get<com.dino.message.corefeature.domain.socket.RealtimeSocketGateway>())
            assertNotNull(graph.get<com.dino.message.threadfeature.data.remote.ThreadApiService>())
            assertNotNull(graph.get<StoryReplyJournal>())
            assertNotNull(graph.get<com.dino.message.corefeature.presentation.navigation.StoredAccountKeyRecovery>())
            fun login() {
                prefs.setUsername("alice")
                prefs.setToken("access")
                prefs.setUserLogIn(true)
            }
            login()
            val chat = graph.get<com.dino.message.chatfeature.domain.repository.ChatRepository>()
            val group = graph.get<com.dino.message.groupfeature.domain.repository.GroupDirectory>()
            prefs.clearAuthSession()
            login()
            assertNotSame(chat, graph.get<com.dino.message.chatfeature.domain.repository.ChatRepository>())
            assertNotSame(group, graph.get<com.dino.message.groupfeature.domain.repository.GroupDirectory>())
            gateway.disconnect(clearListeners = true)
            graph.get<io.ktor.client.HttpClient>().close()
        } finally {
            scope.cancel()
            app.close()
        }
    }

    @Test
    fun durableSendWaitsForCommitAndOnlyMatchingAckRemovesIt() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefs = SPrefManager(MemoryStore()).apply {
            setUsername("alice")
            setToken("access")
            setUserLogIn(true)
            savePublicKey("sender-key")
            setEncryptedMessagingEnabled(true)
        }
        val store = Store()
        val transport = Transport()
        val scheduler = AppLifecycleBackgroundTaskScheduler({}, scope = scope)
        val manager = AppSocketManager(prefs, Diagnostics, store, transport, scheduler,
            Diagnostics, Diagnostics, scheduler, outboundScope = scope)
        val payload = buildJsonObject {
            put("to", "bob")
            put("client_message_id", "op")
            put("message", "cipher")
            put("encrypted_key", "wrapped")
        }
        try {
            withTimeout(10_000) {
                assertTrue(manager.prepareRecovery())
                var callbacks = 0
                manager.registerListener("screen", "test_event") { callbacks++ }
                assertTrue(manager.connect())
                val stale = transport.capture("test_event")
                assertTrue(manager.connect(forceReconnect = true))
                stale.onEvent(emptyArray())
                assertEquals(0, callbacks)
                transport.capture("test_event").onEvent(emptyArray())
                assertEquals(1, callbacks)
                val retired = transport.capture("test_event")
                prefs.clearAuthSession()
                prefs.setUsername("alice")
                prefs.setToken("access")
                prefs.setUserLogIn(true)
                prefs.setEncryptedMessagingEnabled(true)
                assertFalse(manager.isConnected())
                retired.onEvent(emptyArray())
                assertTrue(manager.connect())
                retired.onEvent(emptyArray())
                assertEquals(1, callbacks)
                transport.capture("test_event").onEvent(emptyArray())
                assertEquals(2, callbacks)
                manager.unregisterOwner("screen")
                assertFalse(manager.emit("send_bound_message", payload))
                assertEquals(EmitWithRetryResult.FAILED, manager.queueWithRetry("send_bound_message", payload))
                assertFalse(manager.emit("send_message", payload))
                assertFalse(manager.emitNonRetryable("send_message", payload, "test"))
                assertEquals(EmitWithRetryResult.FAILED, manager.queueWithRetry("send_message", payload))
                assertEquals(0, manager.queuedOutboundCount.value)
                assertTrue(transport.events.tryReceive().isFailure)
                val queued = async { manager.queueWithRetry("send_message", payload) }
                store.inserting.await()
                assertEquals(0, manager.queuedOutboundCount.value)
                assertTrue(transport.events.tryReceive().isFailure)
                store.commit.complete(Unit)
                assertEquals(EmitWithRetryResult.QUEUED, queued.await())
                val wire = transport.bound.receive()
                assertTrue(wire.getBoolean("reconcile_only"))
                assertFalse(wire.has("message"))
                assertFalse(wire.has("encrypted_key"))
                assertTrue(transport.events.tryReceive().isFailure)
                assertEquals("sender-key", wire.getString("sender_public_key"))
                assertEquals("op", wire.getString("client_message_id"))
                assertEquals(1, store.getAll().size)
                assertEquals(EmitWithRetryResult.ALREADY_QUEUED, manager.queueWithRetry("send_message", payload))
                transport.ack("eve")
                assertEquals(1, manager.queuedOutboundCount.value)
                prefs.setToken("rotated")
                transport.ack("bob")
                assertEquals(1, manager.queuedOutboundCount.value)
                prefs.setToken("access")
                transport.ack("bob")
                manager.queuedOutboundCount.first { it == 0 }
                assertTrue(store.getAll().isEmpty())
                val probe = buildJsonObject {
                    put("to", "bob")
                    put("client_message_id", "op")
                    put("reconcile_only", true)
                }
                assertEquals(EmitWithRetryResult.QUEUED, manager.queueWithRetry("send_message", probe))
                assertTrue(transport.bound.receive().getBoolean("reconcile_only"))
                transport.ack("bob")
                manager.queuedOutboundCount.first { it == 0 }
                val deletion = buildJsonObject { put("chat_id", "bob"); put("message_id", "mid") }
                assertEquals(EmitWithRetryResult.QUEUED, manager.queueWithRetry("delete_message", deletion))
                assertEquals("mid", transport.events.receive().getString("message_id"))
                assertEquals(1, store.getAll().size)
                transport.confirmDelete("eve")
                assertEquals(1, manager.queuedOutboundCount.value)
                transport.confirmDelete("bob")
                manager.queuedOutboundCount.first { it == 0 }
                assertTrue(store.getAll().isEmpty())
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun logoutDuringCommitRestoresOnlyForOriginalOwnerAfterRestart() = runBlocking {
        val original = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val restarted = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefs = SPrefManager(MemoryStore())
        fun login(name: String, incarnation: Char = 'a') {
            prefs.setUsername(name)
            val claims = """{"sub":"$name","type":"access","messaging_account":"${incarnation.toString().repeat(64)}"}"""
            prefs.setToken("header." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(claims.toByteArray()) + ".signature")
            prefs.setUserLogIn(true)
            prefs.savePublicKey("$name-key")
            prefs.setEncryptedMessagingEnabled(true)
        }
        val store = Store(fail = false)
        val transport = Transport()
        fun gateway(scope: CoroutineScope): AppSocketManager {
            val scheduler = AppLifecycleBackgroundTaskScheduler({}, scope = scope)
            return AppSocketManager(prefs, Diagnostics, store, transport, scheduler,
                Diagnostics, Diagnostics, scheduler, outboundScope = scope)
        }
        try {
            withTimeout(10_000) {
                login("alice")
                val first = gateway(original)
                val result = async { first.queueWithRetry("send_message", buildJsonObject {
                    put("to", "bob")
                    put("client_message_id", "op")
                    put("message", "cipher")
                }) }
                store.inserting.await()
                prefs.clearAuthSession()
                first.disconnect(clearListeners = true)
                login("alice", 'b')
                store.commit.complete(Unit)
                assertEquals(EmitWithRetryResult.QUEUED, result.await())
                assertEquals("acct:${"a".repeat(64)}:alice", store.getAll().single().ownerUsername)
                original.coroutineContext.job.cancelAndJoin()
                val second = gateway(restarted)
                assertTrue(second.prepareRecovery())
                assertEquals(0, second.queuedOutboundCount.value)
                assertTrue(transport.events.tryReceive().isFailure)
                login("alice")
                assertTrue(second.prepareRecovery())
                val restored = transport.bound.receive()
                assertEquals("op", restored.getString("client_message_id"))
                assertTrue(restored.getBoolean("reconcile_only"))
                assertFalse(restored.has("message"))
                transport.ack("bob")
                second.queuedOutboundCount.first { it == 0 }
                assertTrue(store.getAll().isEmpty())
            }
        } finally {
            original.cancel()
            restarted.cancel()
        }
    }

    @Test
    fun recoveryCancellationAndSchedulerFailureLeaveCommittedWorkActive() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefs = SPrefManager(MemoryStore()).apply {
            setUsername("alice")
            setToken("access")
            setUserLogIn(true)
        }
        val store = Store(fail = false).apply { commit.complete(Unit) }
        val transport = Transport()
        val scheduler = AppLifecycleBackgroundTaskScheduler({}, { error("scheduler unavailable") }, scope)
        val gateway = AppSocketManager(prefs, Diagnostics, store, transport, scheduler,
            Diagnostics, Diagnostics, scheduler, outboundScope = scope)
        try {
            withTimeout(10_000) {
                val deletion = buildJsonObject { put("chat_id", "bob"); put("message_id", "mid") }
                assertEquals(EmitWithRetryResult.QUEUED, gateway.queueWithRetry("delete_message", deletion))
                transport.events.receive()
                val worker = async(start = CoroutineStart.UNDISPATCHED) { recoverMessages(gateway) }
                assertTrue(worker.isActive)
                worker.cancelAndJoin()
                assertTrue(worker.isCancelled)
                assertFalse(recoverMessages(gateway, 25))
                assertEquals(1, store.getAll().size)
                val resumed = async(start = CoroutineStart.UNDISPATCHED) { recoverMessages(gateway) }
                transport.confirmDelete("bob")
                assertTrue(resumed.await())
                assertTrue(store.getAll().isEmpty())
                val previous = com.dino.message.corefeature.data.background.RecoveryWorkName.current
                assertFalse(recoverMessages(gateway) {
                    assertNotEquals(previous, com.dino.message.corefeature.data.background.RecoveryWorkName.current)
                    assertEquals(EmitWithRetryResult.QUEUED, gateway.queueWithRetry("delete_message", deletion))
                })
                assertEquals(1, store.getAll().size)
                transport.events.receive()
                transport.confirmDelete("bob")
                assertTrue(recoverMessages(gateway))
                assertFalse(recoverMessages(gateway, recoverReplies = { false }))
                assertFalse(recoverMessages(gateway, recoverReplies = { error("transient") }))
                assertFalse(recoverMessages(gateway, recoverReplies = {
                    prefs.clearAuthSession()
                    prefs.setUsername("alice")
                    prefs.setToken("access")
                    prefs.setUserLogIn(true)
                    true
                }))
                assertFalse(recoverMessages(gateway, timeoutMs = 25, recoverReplies = { awaitCancellation() }))
                var keysReady = false
                assertTrue(recoverMessages(gateway, prepareKeys = { queued ->
                    assertFalse(queued)
                    keysReady = true
                }, recoverReplies = { keysReady }))
            }
        } finally {
            scope.cancel()
        }
    }

    private class Store(private var fail: Boolean = true) : SocketOutboundQueueStore {
        private val rows = ConcurrentHashMap<String, SocketOutboundQueueRecord>()
        val inserting = CompletableDeferred<Unit>()
        val commit = CompletableDeferred<Unit>()
        override suspend fun getAll() = rows.values.toList()
        override suspend fun insert(item: SocketOutboundQueueRecord): Boolean {
            if (fail) {
                fail = false
                error("disk unavailable")
            }
            inserting.complete(Unit)
            commit.await()
            return rows.putIfAbsent(item.queueId, item) == null
        }
        override suspend fun deleteByQueueId(queueId: String) { rows.remove(queueId) }
        override suspend fun updateRetryState(queueId: String, attempts: Int, nextAttemptAtMs: Long) = Unit
        override suspend fun clearAll() = rows.clear()
    }

    private class Transport : RealtimeSocketTransport, RealtimeSocketTransportFactory {
        private val listeners = ConcurrentHashMap<String, RealtimeSocketListener>()
        val bound = Channel<JSONObject>(Channel.UNLIMITED)
        val events = Channel<JSONObject>(Channel.UNLIMITED)
        @Volatile private var connected = false
        override fun create(token: String) = this
        override fun isConnected() = connected
        override fun connect() {
            connected = true
            listeners.getValue(RealtimeSocketEvents.CONNECT).onEvent(emptyArray())
        }
        override fun disconnect() { connected = false }
        override fun offAll() = listeners.clear()
        override fun on(event: String, listener: RealtimeSocketListener) { listeners[event] = listener }
        override fun off(event: String, listener: RealtimeSocketListener) { listeners.remove(event, listener) }
        override fun emit(event: String, payload: Any?) {
            if (event == "send_bound_message") bound.trySend(payload as JSONObject)
            if (event == "send_message" || event == "delete_message") events.trySend(payload as JSONObject)
        }
        fun capture(event: String) = listeners.getValue(event)
        fun confirmDelete(chat: String) {
            val ack = JSONObject().put("chat_id", chat).put("message_id", "mid")
            listeners.getValue("message_delete_confirmed").onEvent(arrayOf(ack))
        }
        fun ack(to: String) {
            val ack = JSONObject().put("to", to).put("message_id", "mid").put("client_message_id", "op")
            listeners.getValue("message_sent").onEvent(arrayOf(ack))
        }
    }

    private object Diagnostics : AppLogger, AppClock, SocketDiagnostics {
        override fun currentTimeMillis() = System.currentTimeMillis()
        override fun uptimeMillis() = System.nanoTime() / 1_000_000
        override fun debug(tag: String, message: String) = Unit
        override fun warning(tag: String, message: String, throwable: Throwable?) = Unit
        override fun error(tag: String, message: String, throwable: Throwable?) = Unit
        override fun addBreadcrumb(message: String, category: String) = Unit
        override fun reportSocketOutboundQueueIssue(issueType: String, event: String, reason: String,
                                                     attempts: Int, dedupeKey: String?) = Unit
    }

    private class MemoryStore : SecureKeyValueStore {
        private val data = mutableMapOf<String, Any>()
        override fun putString(key: String, value: String) { data[key] = value }
        override fun getString(key: String, defaultValue: String?) = data[key] as? String ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) { data[key] = value }
        override fun getBoolean(key: String, defaultValue: Boolean) = data[key] as? Boolean ?: defaultValue
        override fun putLong(key: String, value: Long) { data[key] = value }
        override fun getLong(key: String, defaultValue: Long) = data[key] as? Long ?: defaultValue
        override fun remove(key: String) = apply { data.remove(key) }
        override fun clear() = data.clear()
        override fun apply() = Unit
    }
}
