package com.dino.message.corefeature.data.socket

import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.corefeature.domain.socket.RealtimeSocketEvents
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.WebSockets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Owns connection and queued sends for one app lifecycle. Payload objects and arrays use kotlinx JSON. */
class SharedRealtimeGateway internal constructor(
    private val partition: () -> String?,
    private val accessToken: () -> String,
    private val store: SocketOutboundQueueStore,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val managedSession: AuthSessionStore? = null,
    private val preparer: TextPreparer? = null,
    private val loginIdentity: () -> Any? = { managedSession?.loginIdentity() },
    private val createConnection: () -> SocketIoConnection,
) {
    enum class State { DISCONNECTED, CONNECTING, CONNECTED, AUTH_REJECTED }
    enum class SendResult { SENT, QUEUED, ALREADY_QUEUED, QUEUE_FULL, DISCONNECTED, STORAGE_FAILED }

    private val lock = Mutex()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val listeners = mutableMapOf<Pair<String, String>, (List<Any?>) -> Unit>()
    private val state = MutableStateFlow(State.DISCONNECTED)
    private val count = MutableStateFlow(0)
    val connectionState = state.asStateFlow()
    val queuedOutboundCount = count.asStateFlow()

    @OptIn(ExperimentalUuidApi::class)
    private val queue = SocketOutboundRetryQueue(5, 1_000, 15_000, 200, now) { Uuid.random().toString() }
    private var owner: String? = null
    private var login: Any? = null
    private var transportEpoch = 0L
    private var enabled = false
    private val awaitingDeletion = mutableSetOf<String>()
    private val awaitingMessageAcks = mutableMapOf<String, SocketOutboundRetryQueue.QueueItem>()
    private var token: String? = null
    private var connection: SocketIoConnection? = null
    private var connectionJob: Job? = null
    private var queueObserver: Job? = null

    private val inbox = (store as? MessageInboxStore)?.let { storage ->
        MessageInbox(storage, scope) { account, event, payload ->
            lock.withLock {
                owner == account && partition() == account && sendConnected(event, payload)
            }
        }
    }

    init {
        scope.launch {
            for (signal in wake) {
                // Network key lookup and crypto must not block ACKs, disconnects or other enqueues.
                val candidate = lock.withLock {
                    if (enabled && awaitingDeletion.isEmpty() && state.value == State.CONNECTED && owner == partition() && token == currentCredential()) queue.claimReady() else null
                }
                if (candidate != null) {
                    launch {
                        try {
                            val draft = candidate.payload as? JsonObject
                            var temporaryProbe = false
                            val prepared = if (draft?.containsKey(TextSubmission.DRAFT) == true)
                                preparer?.prepare(draft, store, candidate.queueId) { temporaryProbe = true } else null
                            lock.withLock {
                                if (queue.claimed(candidate)) flushLocked(candidate, prepared, temporaryProbe)
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            lock.withLock { if (queue.claimed(candidate)) queue.defer(candidate.queueId, 1_000) }
                        } finally {
                            withContext(NonCancellable) {
                                lock.withLock { queue.release(candidate) }
                                wake.trySend(Unit)
                            }
                        }
                    }
                    wake.trySend(Unit)
                    continue
                }
                val wait = lock.withLock { flushLocked(null, null) } ?: continue
                withTimeoutOrNull(wait) { wake.receive() }
                wake.trySend(Unit)
            }
        }
    }

    val inboxProjection get() = store as? InboxProjection

    fun submissions(account: String, conversation: String) = store.observe(account, conversation)

    suspend fun reviewHeld(account: String, peer: String, item: com.dino.message.corefeature.data.socket.PendingSubmission): String? =
        preparer?.reviewHeld(store, account, peer, item)

    suspend fun resolveSubmission(account: String, id: String, cancel: Boolean) = lock.withLock {
        if (partition() != account || !store.resolve(account, id, cancel)) return@withLock
        retireLocked()
        owner = null
        connectLocked(false)
        wake.trySend(Unit)
    }

    suspend fun registerListener(owner: String, event: String, listener: (List<Any?>) -> Unit) {
        lock.withLock { listeners[owner to event] = listener }
    }

    suspend fun unregisterOwner(owner: String) {
        lock.withLock { listeners.keys.removeAll { it.first == owner } }
    }

    internal suspend fun sendWithoutRetry(event: String, payload: Any?): Boolean =
        lock.withLock {
            if (SocketRetryPolicy.requiresRetry(event)) return@withLock false
            if (event in MessageInbox.receiptEvents && payload is JsonObject && inbox != null) {
                val account = owner?.takeIf { it == partition() } ?: return@withLock false
                val result = storageCall { inbox.legacyRemainder(account, event, payload) }
                if (!result.success) return@withLock false
                return@withLock result.value?.let { sendConnected(event, it) } ?: true
            }
            sendConnected(event, payload)
        }

    suspend fun connect(forceReconnect: Boolean = false): Boolean =
        lock.withLock {
            enabled = true
            connectLocked(forceReconnect)
        }

    suspend fun disconnect(clearListeners: Boolean = false) {
        lock.withLock {
            enabled = false
            queueObserver?.cancel()
            queueObserver = null
            retireLocked()
            if (clearListeners) {
                listeners.clear()

            }
            owner = null
            awaitingDeletion.clear()
            queue.clear()
            count.value = 0
        }
    }

    suspend fun send(event: String, payload: Any? = null, dedupeKey: String? = null): SendResult {
        if (event == SocketRetryPolicy.BOUND_WIRE_EVENT) return SendResult.STORAGE_FAILED
        val expectedLogin = loginIdentity()
        val expectedOwner = partition()
        return lock.withLock {
            if (expectedLogin !== loginIdentity() || expectedOwner != partition()) return@withLock SendResult.DISCONNECTED
            enabled = true
            if (!storageCall { connectLocked(false) }.success) return@withLock SendResult.STORAGE_FAILED
            val account = owner ?: return@withLock SendResult.DISCONNECTED
            if (login !== expectedLogin || account != expectedOwner || login !== loginIdentity() || account != partition() || (token == null && !SocketRetryPolicy.requiresRetry(event))) return@withLock SendResult.DISCONNECTED
            val json = payload as? JsonObject
            if (json != null && !SocketRetryPolicy.matchesOwner(json, account)) return@withLock SendResult.DISCONNECTED
            if (json != null && event in MessageInbox.receiptEvents && inbox != null) {
                val result = storageCall { inbox.legacyRemainder(account, event, json) }
                if (!result.success) return@withLock SendResult.STORAGE_FAILED
                val remainder = result.value ?: return@withLock SendResult.SENT
                return@withLock if (sendConnected(event, remainder)) SendResult.SENT else SendResult.DISCONNECTED
            }
            val session = managedSession
            val outbound = if (session != null && json != null && SocketRetryPolicy.requiresMessagingKey(event, json)) {
                val key = session.getPublicKey()?.takeIf { it.isNotBlank() }
                if (key == null || !session.canSendEncryptedMessages()) return@withLock SendResult.DISCONNECTED
                val bound = SocketRetryPolicy.senderMessagingKey(json)
                if (bound != null && bound != key) return@withLock SendResult.DISCONNECTED
                SocketRetryPolicy.bindMessagingKey(json, key)
            } else payload
            val messageAckKey = messageAckKey(event, outbound)
            if (SocketRetryPolicy.requiresRetry(event) && (managedSession != null || json != null) &&
                (messageAckKey == null || SocketRetryPolicy.conversation(event, json) == null))
                return@withLock SendResult.STORAGE_FAILED
            if (!SocketRetryPolicy.requiresRetry(event) && sendConnected(event, outbound)) return@withLock SendResult.SENT
            val key = messageAckKey ?: dedupeKey ?: SocketRetryPolicy.autoDedupeKey(event, outbound as? JsonObject)
            if (key == null && !SocketRetryPolicy.requiresRetry(event)) return@withLock SendResult.DISCONNECTED
            when (val result = queue.prepare(event, outbound, key)) {
                SocketOutboundRetryQueue.EnqueueResult.AlreadyQueued -> SendResult.ALREADY_QUEUED
                SocketOutboundRetryQueue.EnqueueResult.QueueFull -> SendResult.QUEUE_FULL
                is SocketOutboundRetryQueue.EnqueueResult.Queued -> {
                    val item = result.item
                    val inserted = withContext(NonCancellable) {
                        storageCall {
                            val encoded = SocketOutboundPayloadCodec.encodeValue(outbound)
                            store.insert(SocketOutboundQueueRecord(
                                item.queueId, event, account, encoded.payloadType, encoded.payloadBody,
                                item.dedupeKey?.let { dedupePrefix(account) + it },
                                item.attempts, item.nextAttemptAtMs, now(),
                            ))
                        }
                    }
                    if (inserted.value == true && account == partition() && login === loginIdentity())
                        queue.restoreItem(item)
                    count.value = queue.size
                    wake.trySend(Unit)
                    when {
                        !inserted.success -> SendResult.STORAGE_FAILED
                        inserted.value == true -> SendResult.QUEUED
                        else -> SendResult.ALREADY_QUEUED
                    }
                }
            }
        }

    }

    private fun currentCredential() = accessToken().trim().let {
        if (it.startsWith("Bearer ", ignoreCase = true)) it.drop(7).trim() else it
    }.takeIf { it.isNotEmpty() }

    private suspend fun restoredItems(account: String) = store.restore(account)
        .filter { it.ownerUsername == account && it.nextAttemptAtMs != Long.MAX_VALUE }
        .mapNotNull { row ->
            val payload = storageCall { SocketOutboundPayloadCodec.decodeValue(row.payloadType, row.payloadBody) }
            if (!payload.success) {
                null
            } else SocketOutboundRetryQueue.QueueItem(
                row.queueId, row.event, payload.value,
                row.dedupeKey?.removePrefix(dedupePrefix(account)), row.attempts, row.nextAttemptAtMs,
            )
        }

    private fun watchQueue(account: String, identity: Any?) = scope.launch {
        store.watchActiveIds(account) { ids ->
            lock.withLock {
                fun current() = enabled && owner == account && partition() == account &&
                    login === identity && loginIdentity() === identity
                if (!current() || queue.matchesIds(ids)) return@withLock
                val items = restoredItems(account)
                if (!current()) return@withLock
                queue.reconcile(items)
                val active = items.mapTo(mutableSetOf()) { it.queueId }
                awaitingMessageAcks.entries.removeAll { it.value.queueId !in active }
                awaitingDeletion.retainAll(active)
                count.value = queue.size
                wake.trySend(Unit)
            }
        }
    }

    private suspend fun connectLocked(force: Boolean): Boolean {
        val account = partition()?.trim()?.takeIf { it.isNotEmpty() }
        val credential = currentCredential()
        val identity = loginIdentity()
        val accountChanged = account != owner || identity !== login
        // Recreate the transport when credentials rotate.
        if (accountChanged || credential != token || force) retireLocked()
        if (accountChanged) {
            awaitingDeletion.clear()
            val items = if (account == null) emptyList() else restoredItems(account)
            if (identity !== loginIdentity() || account != partition()?.trim() || credential != currentCredential()) return false
            login = identity
            queue.replaceAll(items)
            owner = account
            queueObserver?.cancel()
            queueObserver = account?.let { watchQueue(it, identity) }
            count.value = queue.size
        }
        if (account == null || credential == null) return false
        if (connectionJob?.isActive == true || state.value == State.AUTH_REJECTED) return true
        val target = createConnection()
        token = credential
        connection = target
        state.value = State.CONNECTING
        val epoch = ++transportEpoch
        connectionJob = scope.launch { maintainConnection(target, credential, epoch) }
        wake.trySend(Unit)
        return true
    }

    private fun retireLocked() {
        inbox?.disconnected()
        transportEpoch++
        resetMessageAckWaits()
        connection = null
        token = null
        connectionJob?.cancel()
        connectionJob = null
        state.value = State.DISCONNECTED
    }

    private suspend fun maintainConnection(target: SocketIoConnection, credential: String, epoch: Long) {
        var backoff = 1_000L
        while (true) {
            var connected = false
            var rejected = false
            var disconnected = false
            try {
                target.run(credential) { packet ->
                    when (packet) {
                        SocketIoPacketCodec.IncomingPacket.Connected -> {
                            connected = true
                            notify(target, epoch, RealtimeSocketEvents.CONNECT, emptyList(), State.CONNECTED)
                        }
                        is SocketIoPacketCodec.IncomingPacket.ConnectError -> {
                            rejected = true
                            notify(target, epoch, RealtimeSocketEvents.CONNECT_ERROR, listOf(packet.payload), State.AUTH_REJECTED)
                        }
                        SocketIoPacketCodec.IncomingPacket.Disconnected -> {
                            disconnected = true
                            notify(target, epoch, RealtimeSocketEvents.DISCONNECT, listOf("io server disconnect"), State.DISCONNECTED)
                        }
                        is SocketIoPacketCodec.IncomingPacket.Event ->
                            notify(target, epoch, packet.name, packet.arguments)
                        else -> Unit
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                // A failed network attempt goes through the same reconnect path as a closed stream.
            }
            if (rejected || disconnected) return
            notify(target, epoch,
                if (connected) RealtimeSocketEvents.DISCONNECT else RealtimeSocketEvents.CONNECT_ERROR,
                listOf(if (connected) "transport close" else "connection failed"), State.CONNECTING)
            if (connected) backoff = 1_000
            delay(kotlin.random.Random.nextLong(backoff / 2, backoff + 1))
            backoff = (backoff * 2).coerceAtMost(10_000)
            if (lock.withLock { epoch != transportEpoch || connection !== target || !connectLocked(false) || connection !== target }) return
        }
    }

    private suspend fun notify(target: SocketIoConnection, epoch: Long, event: String, args: List<Any?>, next: State? = null) {
        fun current() = epoch == transportEpoch && connection === target && login === loginIdentity() &&
            owner == partition() && token == currentCredential()
        val callbacks = lock.withLock {
            if (!current()) return
            next?.let {
                state.value = it
                if (it != State.CONNECTED) resetMessageAckWaits()
            }
            val data = args.firstOrNull() as? JsonObject
            val account = owner
            if (event in MessageInbox.events && data != null && account != null && account == partition()) {
                storageCall { inbox?.receive(account, event, data) }
            }
            if (!current()) return
            val acknowledged = SocketRetryPolicy.acceptanceKey(event, args.firstOrNull() as? JsonObject)?.let {
                awaitingMessageAcks.remove(it)
            }
            if (acknowledged != null) {
                val mid = (data?.get("message_id") as? JsonPrimitive)?.contentOrNull
                if (mid != null && storageCall { store.accept(checkNotNull(account), acknowledged.queueId, mid) }.success) {
                    queue.markSuccess(acknowledged.queueId)
                    count.value = queue.size
                }
            }
            if (event == "message_error" && data != null) {
                SocketRetryPolicy.rejection(data)?.let { (id, code) ->
                    val idField = if ("operation" in data) "message_id" else "client_message_id"
                    val queued = awaitingMessageAcks.entries.singleOrNull {
                        (SocketRetryPolicy.rejectionScope(data)?.let { scope -> scope == it.key } != false) &&
                            ((it.value.payload as? JsonObject)?.get(idField) as? JsonPrimitive)?.contentOrNull == id
                    }
                    if (queued != null && queue.retryBoundRejection(queued.value.queueId, code)) return@let
                    if (queued != null && code == "stale_recipient_key" && store is PreparedTextStore && account != null) {
                        val wireId = (data["wire_id"] as? JsonPrimitive)?.content
                        val invalidated = storageCall { wireId != null && store.invalidateWire(account, queued.value.queueId, wireId) }
                        if (!invalidated.success) return@let
                        if (wireId != null) {
                            queue.defer(queued.value.queueId, 1_000)
                            awaitingMessageAcks.remove(queued.key)
                            return@let
                        }
                    }
                    if (queued != null && storageCall { store.reject(checkNotNull(account), queued.value.queueId, code) }.success) {
                        queue.markSuccess(queued.value.queueId)
                        awaitingMessageAcks.remove(queued.key)
                        count.value = queue.size
                    }
                }
            }
            wake.trySend(Unit)
            listeners.filterKeys { it.second == event }
        }
        callbacks.forEach { (key, callback) ->
            if (lock.withLock { current() && listeners[key] === callback }) runCatching { callback(args) }
        }
    }

    private suspend fun sendConnected(event: String, payload: Any?): Boolean =
        (payload !is JsonObject || payload.keys.none { it.startsWith("_local_") }) &&
            login === loginIdentity() && owner == partition() && token != null && token == currentCredential() &&
            state.value == State.CONNECTED &&
            withTimeoutOrNull(7_000) { connection?.send(event, payload) } == true

    private suspend fun flushLocked(candidate: SocketOutboundRetryQueue.QueueItem?, prepared: JsonObject?, temporaryProbe: Boolean = false): Long? {
        if (!enabled) return null
        if (!storageCall { connectLocked(false) }.success) return 1_000
        awaitingDeletion.firstOrNull()?.let { return removeDeliveredLocked(it) }

        if (state.value != State.CONNECTED) return null
        val item = candidate ?: return queue.millisUntilNextReady()
        if (!queue.claimed(item)) return 1
        val session = managedSession
        var outbound = item.payload
        val json = outbound as? JsonObject
        if (session != null && json != null && SocketRetryPolicy.requiresMessagingKey(item.event, json)) {
            if (!session.canSendEncryptedMessages()) {
                queue.defer(item.queueId, 1_000)
                return 1
            }
            val key = session.getPublicKey()
            val sealed = TextSubmission.DRAFT in json
            if (sealed && prepared != null && SocketRetryPolicy.senderMessagingKey(prepared) != key) {
                queue.defer(item.queueId, 1_000)
                return 1
            }
            if (!SocketRetryPolicy.canReplayWithKey(json, key, session.allowsLegacyEncryptedQueue()) &&
                preparer?.supportsRotation(json) != true) {
                if (!storageCall { store.reject(checkNotNull(owner), item.queueId, "stale_sender_key") }.success) {
                    queue.defer(item.queueId, 1_000)
                    return 1_000
                }
                queue.markSuccess(item.queueId)
                count.value = queue.size
                return 1
            }
            outbound = SocketRetryPolicy.bindMessagingKey(json, checkNotNull(key))
        }
        val ackKey = messageAckKey(item.event, item.payload)
        if (json?.containsKey(TextSubmission.DRAFT) == true) {
            outbound = prepared
        }
        if (outbound is JsonObject) outbound = SocketRetryPolicy.privateWire(item.event, outbound)
        val sent = (json == null || (outbound != null && SocketRetryPolicy.matchesOwner(json, owner.orEmpty()))) &&
            owner == partition() && sendConnected(SocketRetryPolicy.wireEvent(item.event, outbound), outbound)
        if (sent && ackKey != null) {
            queue.notePrivateAttempt(item.queueId, outbound as? JsonObject, temporaryProbe)
            awaitingMessageAcks[ackKey] = item
            queue.restoreItem(item.copy(nextAttemptAtMs = now() + 7_000))
            return 1
        }
        if (sent) {
            awaitingDeletion.add(item.queueId)
            return removeDeliveredLocked(item.queueId)
        } else {
            val persisted = when (val failure = queue.markFailure(item.queueId)) {
                is SocketOutboundRetryQueue.FailureResult.RetryScheduled -> storageCall {
                    store.updateRetryState(item.queueId, failure.item.attempts, failure.item.nextAttemptAtMs)
                }.success
                is SocketOutboundRetryQueue.FailureResult.Dropped -> {
                    if (ackKey != null) {
                        // A transport failure has no server outcome. Keep the durable message pending.
                        val nextAttempt = now() + 15_000
                        queue.restoreItem(item.copy(nextAttemptAtMs = nextAttempt))
                        storageCall { store.updateRetryState(item.queueId, item.attempts, nextAttempt) }.success
                    } else {
                        storageCall { store.deleteByQueueId(item.queueId) }.success
                    }
                }
                null -> true
            }
            if (!persisted) {
                queue.defer(item.queueId, 1_000)
                return 1_000
            }
        }
        count.value = queue.size
        return 1
    }

    private suspend fun removeDeliveredLocked(queueId: String): Long {
        if (!storageCall { store.deleteByQueueId(queueId) }.success) return 1_000
        awaitingDeletion.remove(queueId)
        queue.markSuccess(queueId)
        count.value = queue.size
        return 1
    }

    private fun resetMessageAckWaits() {
        awaitingMessageAcks.values.forEach { queue.restoreItem(it.copy(nextAttemptAtMs = now())) }
        awaitingMessageAcks.clear()
    }

    private fun messageAckKey(event: String, payload: Any?): String? =
        SocketRetryPolicy.autoDedupeKey(event, payload as? JsonObject)

    private fun dedupePrefix(account: String): String = "${account.length}:$account:"

    private data class StorageResult<T>(val success: Boolean, val value: T?)
    private suspend fun <T> storageCall(block: suspend () -> T): StorageResult<T> = try {
        StorageResult(true, block())
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        StorageResult(false, null)
    }
}

fun createSharedRealtimeGateway(
    baseUrl: String,
    session: AuthSessionStore,
    store: SocketOutboundQueueStore,
    scope: CoroutineScope,
    currentTimeMillis: () -> Long,
    browserSession: Boolean = false,
    manageMessagingKey: Boolean = false,
    preparer: TextPreparer? = null,
): SharedRealtimeGateway {
    val lifecycle = checkNotNull(scope.coroutineContext[Job]) { "Realtime requires a lifecycle scope" }
    val client = HttpClient { install(WebSockets) }
    lifecycle.invokeOnCompletion { client.close() }
    val credential = if (browserSession) ({ "browser-session" }) else session::getToken
    return SharedRealtimeGateway(
        session::messagingAccount, credential, store, scope, currentTimeMillis,
        preparer = preparer,
        loginIdentity = session::loginIdentity,
        managedSession = session.takeIf { manageMessagingKey },
    ) {
        KtorSocketIoConnection(client, baseUrl, browserSession = browserSession)
    }
}
