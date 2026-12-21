package com.dino.message.corefeature.data.socket

import com.dino.message.corefeature.data.spref.SPrefManager
import com.dino.message.corefeature.domain.background.BackgroundTask
import com.dino.message.corefeature.domain.background.BackgroundTaskRegistry
import com.dino.message.corefeature.domain.background.BackgroundTaskScheduler
import com.dino.message.corefeature.domain.logging.AppLogger
import com.dino.message.corefeature.domain.socket.RealtimeSocketEvents
import com.dino.message.corefeature.domain.socket.RealtimeSocketGateway
import com.dino.message.corefeature.domain.system.AppClock
import com.dino.message.crashfeature.data.service.SocketDiagnostics
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import org.json.JSONObject
import kotlinx.serialization.json.Json
import com.dino.message.corefeature.data.socket.SocketRetryPolicy
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import org.json.JSONArray

private typealias EmitWithRetryResult = RealtimeSocketGateway.EmitWithRetryResult

class AppSocketManager constructor(
    private val sprefManager: SPrefManager,
    private val crashReporter: SocketDiagnostics,
    private val socketOutboundQueueStore: SocketOutboundQueueStore,
    private val transportFactory: RealtimeSocketTransportFactory,
    private val backgroundTaskScheduler: BackgroundTaskScheduler,
    private val appClock: AppClock,
    private val appLogger: AppLogger,
    backgroundTaskRegistry: BackgroundTaskRegistry,
    private val preparer: TextPreparer? = null,
    private val storyCapability: suspend (String, Boolean, () -> Boolean) -> Unit = { _, _, _ -> },
    private val outboundScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : RealtimeSocketGateway {

    companion object {
        private const val TAG = "AppSocketManager"
        private const val DEFAULT_CONNECT_TIMEOUT_MS = 7_000L
        private const val MAX_OUTBOUND_QUEUE_SIZE = 200
        private const val MAX_OUTBOUND_RETRIES = 5
        private const val OUTBOUND_BACKOFF_INITIAL_MS = 1_000L
        private const val OUTBOUND_BACKOFF_MAX_MS = 15_000L
        private const val OUTBOUND_CONNECT_RETRY_IDLE_MS = 1_000L
    }

    private val lock = Any()
    // Never suspend or perform Room I/O inside the transport monitor.
    private val persistence = Mutex()
    private var generation = 0L
    private val listenerBuckets = mutableMapOf<String, MutableMap<String, RealtimeSocketListener>>()
    private val attached = mutableMapOf<RealtimeSocketListener, RealtimeSocketListener>()
    private var storyGeneration = 0L
    private var storyRecovery: kotlinx.coroutines.Job? = null
    private var transportEpoch = 0L
    private val connectWaiters = mutableListOf<CompletableDeferred<Boolean>>()
    private val outboundRetryQueue = SocketOutboundRetryQueue(
        maxRetries = MAX_OUTBOUND_RETRIES,
        initialBackoffMs = OUTBOUND_BACKOFF_INITIAL_MS,
        maxBackoffMs = OUTBOUND_BACKOFF_MAX_MS,
        maxQueueSize = MAX_OUTBOUND_QUEUE_SIZE,
        timeProvider = appClock::currentTimeMillis,
        queueIdProvider = { UUID.randomUUID().toString() },
    )
    private val inbox = (socketOutboundQueueStore as? MessageInboxStore)?.let { storage ->
        MessageInbox(storage, outboundScope) { account, event, payload ->
            synchronized(lock) {
                queueCurrent(account) && currentQueueOwner() == account &&
                    authToken == requestedSocketToken() && emitImmediate(event, payload)
            }
        }
    }
    private val queueWake = Channel<Unit>(Channel.CONFLATED)
    private var outboundQueueJob: Job? = null
    private val _queuedOutboundCount = MutableStateFlow(0)
    override val queuedOutboundCount: StateFlow<Int> = _queuedOutboundCount.asStateFlow()

    private val awaitingAcceptance = mutableMapOf<String, String>()
    private var queueObserver: Job? = null
    private var loadedLogin: Any? = null
    private var loadedOwner: String? = null
    private fun queueCurrent(owner: String) = loadedOwner == owner && loadedLogin === recoveryIdentity()
    private var socket: RealtimeSocketTransport? = null
    private var socketLogin: Any? = null
    private fun currentLogin() = socketLogin === sprefManager.loginIdentity()
    private var authToken: String? = null
    private var isConnecting = false

    init {
        backgroundTaskRegistry.register(BackgroundTask.SOCKET_OUTBOUND_RETRY) {
            synchronized(lock) {
                ensureOutboundQueueWorkerLocked()
            }
        }
        requestRestore()
    }

    override val inboxProjection get() = socketOutboundQueueStore as? InboxProjection

    override fun submissions(account: String, conversation: String) =
        socketOutboundQueueStore.observe(account, conversation)

    private fun requestRestore() {
        outboundScope.launch {
            if (!prepareRecovery() || queuedOutboundCount.value > 0) scheduleOutboundQueueWorker()
        }
    }

    internal fun recoveryIdentity(): Any = sprefManager.loginIdentity()

    suspend fun prepareRecovery(): Boolean = persistence.withLock {
        val owner = currentQueueOwner()
        if (owner.isBlank()) {
            synchronized(lock) { clearLoadedQueueLocked() }
            return@withLock true
        }
        val restored = synchronized(lock) { queueCurrent(owner) } || restorePersistedOutboundQueue(owner)
        if (restored) synchronized(lock) {
            if (loadedOwner == owner && outboundRetryQueue.size > 0) {
                ensureOutboundQueueWorkerLocked()
                queueWake.trySend(Unit)
            }
        }
        restored
    }

    override suspend fun reviewHeld(account: String, peer: String, item: com.dino.message.corefeature.data.socket.PendingSubmission): String? =
        preparer?.reviewHeld(socketOutboundQueueStore, account, peer, item)

    override suspend fun resolveSubmission(account: String, id: String, cancel: Boolean) {
        val login = recoveryIdentity()
        persistence.withLock {
            if (login !== recoveryIdentity() || currentQueueOwner() != account) return
            if (!socketOutboundQueueStore.resolve(account, id, cancel)) return
            synchronized(lock) {
                if (login !== recoveryIdentity() || currentQueueOwner() != account) return
                outboundRetryQueue.markSuccess(id)
                awaitingAcceptance.entries.removeAll { it.value == id }
                loadedOwner = null
                syncOutboundQueueCountLocked()
            }
            if (restorePersistedOutboundQueue(account)) synchronized(lock) { restartOutboundQueueWorkerLocked() }
        }
        scheduleOutboundQueueWorker()
    }

    override fun connect(forceReconnect: Boolean): Boolean {
        val token = requestedSocketToken()
        if (token.isBlank() || currentQueueOwner().isBlank()) {
            appLogger.warning(TAG, "Token is blank; skipping socket connect")
            crashReporter.addBreadcrumb(
                category = "socket",
                message = "Skipping socket connect because auth token is blank"
            )
            return false
        }

        synchronized(lock) {
            if (!queueCurrent(currentQueueOwner())) {
                if (loadedOwner != null) clearLoadedQueueLocked()
                requestRestore()
            }
            val activeSocket = socket
            when (RealtimeSocketConnectionPlanner.plan(
                currentToken = authToken,
                requestedToken = token,
                hasTransport = activeSocket != null,
                isConnected = activeSocket?.isConnected() == true,
                isConnecting = isConnecting,
                forceReconnect = forceReconnect || !currentLogin(),
            )) {
                RealtimeSocketConnectionPlanner.Action.REUSE_CONNECTED,
                RealtimeSocketConnectionPlanner.Action.WAIT_FOR_CURRENT_CONNECTION -> return true
                RealtimeSocketConnectionPlanner.Action.CONNECT_EXISTING -> {
                    isConnecting = true
                    checkNotNull(activeSocket).connect()
                    return true
                }
                RealtimeSocketConnectionPlanner.Action.REPLACE_TRANSPORT -> Unit
            }

            socket = null
            authToken = null
            storyRecovery?.cancel()
            inbox?.disconnected()
            transportEpoch++
            attached.clear()
            activeSocket?.offAll()
            activeSocket?.disconnect()

            val createdSocket = transportFactory.create(token) ?: run {
                completeConnectionWaitersLocked(success = false)
                isConnecting = false
                return false
            }

            socketLogin = sprefManager.loginIdentity()
            val socketOwner = currentQueueOwner()
            val socketEpoch = transportEpoch
            fun currentSocket() = currentLogin() && socketEpoch == transportEpoch && socket === createdSocket && socketOwner == currentQueueOwner() &&
                token == requestedSocketToken() && socketOwner.isNotBlank()
            socket = createdSocket
            authToken = token
            isConnecting = true

            createdSocket.on(RealtimeSocketEvents.CONNECT, RealtimeSocketListener {
                crashReporter.addBreadcrumb(
                    category = "socket",
                    message = "Socket connected"
                )
                val waiters = synchronized(lock) {
                    if (!currentSocket()) return@RealtimeSocketListener
                    isConnecting = false
                    if (outboundRetryQueue.size > 0) scheduleOutboundQueueWorker()
                    drainConnectionWaitersLocked()
                }
                waiters.forEach { waiter ->
                    if (!waiter.isCompleted) waiter.complete(true)
                }
            })

            createdSocket.on(RealtimeSocketEvents.DISCONNECT, RealtimeSocketListener {
                crashReporter.addBreadcrumb(
                    category = "socket",
                    message = "Socket disconnected"
                )
                synchronized(lock) {
                    if (!currentSocket()) return@RealtimeSocketListener
                    isConnecting = false
                    storyRecovery?.cancel()
                    completeConnectionWaitersLocked(success = false)
                }
            })

            createdSocket.on(RealtimeSocketEvents.CONNECT_ERROR, RealtimeSocketListener { args ->
                val error = args.firstOrNull()?.javaClass?.simpleName ?: "unknown"
                crashReporter.addBreadcrumb(
                    category = "socket",
                    message = "Socket connect error=$error"
                )
                synchronized(lock) {
                    if (!currentSocket()) return@RealtimeSocketListener
                    isConnecting = false
                    storyRecovery?.cancel()
                    completeConnectionWaitersLocked(success = false)
                }
            })

            for (event in MessageInbox.events) {
                createdSocket.on(event, RealtimeSocketListener { args ->
                    val data = args.firstOrNull().socketJson() ?: return@RealtimeSocketListener
                    if (synchronized(lock) { currentSocket() }) {
                        stageIncoming(socketOwner, event, data, ::currentSocket)
                    }
                })
            }
            createdSocket.on("message_error", RealtimeSocketListener { args ->
                val data = args.firstOrNull().socketJson() ?: return@RealtimeSocketListener
                val (cid, reason) = SocketRetryPolicy.rejection(data) ?: return@RealtimeSocketListener
                synchronized(lock) {
                    if (!currentSocket() || loadedOwner != socketOwner) return@RealtimeSocketListener
                    val key = SocketRetryPolicy.rejectionScope(data)
                        ?: awaitingAcceptance.keys.singleOrNull { it.substringAfter(':').substringAfter(':') == cid }
                        ?: return@RealtimeSocketListener
                    val id = awaitingAcceptance[key] ?: return@RealtimeSocketListener
                    if (outboundRetryQueue.retryBoundRejection(id, reason)) return@RealtimeSocketListener
                    outboundScope.launch {
                        try {
                            persistence.withLock {
                                if (synchronized(lock) { !currentSocket() ||
                                        awaitingAcceptance[key] != id || loadedOwner != currentQueueOwner() }) return@launch
                                if (reason == "stale_recipient_key" && socketOutboundQueueStore is PreparedTextStore &&
                                    "wire_id" in data) {
                                    socketOutboundQueueStore.invalidateWire(socketOwner, id,
                                        (data["wire_id"] as? JsonPrimitive)?.content.orEmpty())
                                    synchronized(lock) {
                                        if (currentSocket() && awaitingAcceptance[key] == id) {
                                            awaitingAcceptance.remove(key)
                                            outboundRetryQueue.defer(id, 1_000)
                                            queueWake.trySend(Unit)
                                        }
                                    }
                                    return@launch
                                }
                                socketOutboundQueueStore.reject(socketOwner, id, reason)
                            }
                            synchronized(lock) {
                                if (currentSocket() && awaitingAcceptance[key] == id) {
                                    awaitingAcceptance.remove(key)
                                    outboundRetryQueue.markSuccess(id)
                                    syncOutboundQueueCountLocked()
                                    queueWake.trySend(Unit)
                                }
                            }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            appLogger.warning(TAG, "Rejection could not be committed, retrying")
                        }
                    }
                }
            })
            for (event in SocketRetryPolicy.confirmationEvents) {
                createdSocket.on(event, RealtimeSocketListener { args ->
                    val data = args.firstOrNull().socketJson() ?: return@RealtimeSocketListener
                    val mid = (data["message_id"] as? JsonPrimitive)?.content ?: return@RealtimeSocketListener
                    val key = SocketRetryPolicy.acceptanceKey(event, data)
                        ?: return@RealtimeSocketListener
                    synchronized(lock) {
                        if (!currentSocket() || loadedOwner != socketOwner) return@RealtimeSocketListener
                        val id = awaitingAcceptance[key] ?: return@RealtimeSocketListener
                        outboundScope.launch {
                            try {
                                persistence.withLock {
                                    if (synchronized(lock) { !currentSocket() ||
                                            awaitingAcceptance[key] != id || loadedOwner != currentQueueOwner() }) return@launch
                                    socketOutboundQueueStore.accept(socketOwner, id, mid)
                                }
                                synchronized(lock) {
                                    if (!currentSocket() || awaitingAcceptance[key] != id) return@launch
                                    awaitingAcceptance.remove(key)
                                    outboundRetryQueue.markSuccess(id)
                                    syncOutboundQueueCountLocked()
                                    queueWake.trySend(Unit)
                                }
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                appLogger.warning(TAG, "Acceptance could not be committed, retrying")
                            }
                        }
                    }
                })
            }
            attachListenersLocked(createdSocket)
            createdSocket.connect()
            return true
        }
    }

    override suspend fun awaitConnected(timeoutMs: Long): Boolean {
        if (isConnected()) return true
        if (!connect()) return false

        val waiter = CompletableDeferred<Boolean>()
        synchronized(lock) {
            if (isConnected()) {
                return true
            }
            connectWaiters.add(waiter)
        }

        return try {
            withTimeoutOrNull(timeoutMs) { waiter.await() } ?: false
        } finally {
            synchronized(lock) { connectWaiters.remove(waiter) }
        }
    }

    override fun disconnect(clearListeners: Boolean) {
        synchronized(lock) {
            storyRecovery?.cancel()
            inbox?.disconnected()
            transportEpoch++
            attached.clear()
            socket?.offAll()
            socket?.disconnect()
            socket = null
            authToken = null
            isConnecting = false
            completeConnectionWaitersLocked(success = false)
            if (clearListeners) {
                listenerBuckets.clear()
                clearLoadedQueueLocked()
            }
        }

    }

    private fun clearLoadedQueueLocked() {
        generation++
        outboundQueueJob?.cancel()
        outboundQueueJob = null
        queueObserver?.cancel()
        queueObserver = null
        loadedOwner = null
        loadedLogin = null
        awaitingAcceptance.clear()
        outboundRetryQueue.clear()
        syncOutboundQueueCountLocked()
    }

    override fun isConnected(): Boolean = synchronized(lock) {
        currentLogin() && authToken == requestedSocketToken() && socket?.isConnected() == true
    }

    override fun registerListener(
        owner: String,
        event: String,
        listener: (Array<out Any>) -> Unit,
    ) {
        val wrappedListener = RealtimeSocketListener { args -> listener(args) }

        synchronized(lock) {
            val ownerListeners = listenerBuckets.getOrPut(owner) { mutableMapOf() }
            ownerListeners.remove(event)?.let { previous ->
                attached.remove(previous)?.let { socket?.off(event, it) }
            }
            ownerListeners[event] = wrappedListener
            socket?.let { attachLocked(it, event, wrappedListener) }
        }
    }

    override fun unregisterOwner(owner: String) {
        synchronized(lock) {
            val listeners = listenerBuckets.remove(owner) ?: return
            listeners.forEach { (event, listener) ->
                attached.remove(listener)?.let { socket?.off(event, it) }
            }
        }
    }

    private fun stageIncoming(account: String, event: String, data: JsonObject, current: () -> Boolean) {
        // Record capability order on the socket callback, before any suspended inbox write.
        if (event == "connected" && data["username"] == JsonPrimitive(sprefManager.getUsername())) {
            synchronized(lock) {
                if (!current()) return
                val generation = ++storyGeneration
                storyRecovery?.cancel()
                storyRecovery = outboundScope.launch {
                    storyCapability(account, data["story_reply_v2"] == JsonPrimitive(true)) {
                        synchronized(lock) { generation == storyGeneration && current() && socket?.isConnected() == true }
                    }
                }
            }
        }
        outboundScope.launch {
            try {
                if (synchronized(lock) { current() }) inbox?.receive(account, event, data)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                appLogger.warning(TAG, "Incoming storage failed, awaiting server replay")
            }
        }
    }

    override fun emit(event: String, payload: Any?): Boolean {
        if (event in MessageInbox.receiptEvents && inbox != null) {
            val data = payload.socketJson() ?: return false
            val owner = currentQueueOwner().takeIf { it.isNotBlank() } ?: return false
            val epoch = synchronized(lock) { transportEpoch }
            outboundScope.launch {
                try {
                    if (owner != currentQueueOwner() || synchronized(lock) { epoch != transportEpoch || !currentLogin() }) return@launch
                    val remaining = inbox.legacyRemainder(owner, event, data) ?: return@launch
                    synchronized(lock) {
                        if (epoch == transportEpoch && owner == currentQueueOwner() && authToken == requestedSocketToken()) {
                            emitImmediate(event, remaining)
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    appLogger.warning(TAG, "Receipt storage failed, awaiting replay")
                }
            }
            return true
        }
        // A synchronous call cannot attest to a Room commit.
        if (SocketRetryPolicy.requiresRetry(event)) return false
        return emitImmediate(event, payload)
    }

    override fun emitNonRetryable(
        event: String,
        payload: Any?,
        reason: String,
    ): Boolean {
        if (SocketRetryPolicy.requiresRetry(event)) return false
        val normalizedReason = reason.trim().ifBlank { "unspecified" }
        crashReporter.addBreadcrumb(
            category = "socket",
            message = "Non-retryable emit event=$event reason=$normalizedReason"
        )
        val json = payload.socketJson()
        if (json != null && SocketRetryPolicy.requiresMessagingKey(event, json)) {
            val bound = bindPhoneMessage(event, payload) ?: return false
            return emitImmediate(event, bound)
        }
        return emitImmediate(event, payload)
    }

    private fun Any?.socketJson(): JsonObject? = when (this) {
        is JsonObject -> this
        is JSONObject -> Json.parseToJsonElement(toString()) as? JsonObject
        else -> null
    }

    private fun bindPhoneMessage(event: String, payload: Any?): Any? {
        val json = payload.socketJson() ?: return payload
        if (!SocketRetryPolicy.requiresMessagingKey(event, json)) return payload
        val key = sprefManager.getPublicKey()?.takeIf { it.isNotBlank() } ?: return null
        if (!sprefManager.canSendEncryptedMessages()) return null
        val bound = SocketRetryPolicy.senderMessagingKey(json)
        if (bound != null && bound != key) return null
        return SocketRetryPolicy.bindMessagingKey(json, key)
    }

    private fun emitImmediate(event: String, payload: Any? = null): Boolean {
        val activeSocket = synchronized(lock) {
            socket?.takeIf { currentLogin() && currentQueueOwner().isNotBlank() && authToken == requestedSocketToken() }
        }
        if (activeSocket == null || !activeSocket.isConnected()) {
            return false
        }
        if (payload.socketJson()?.keys?.any { it.startsWith("_local_") } == true) return false
        activeSocket.emit(event, payload.toAndroidSocketPayload())
        return true
    }

    override suspend fun queueWithRetry(event: String, payload: Any?, dedupeKey: String?): EmitWithRetryResult {
        val identity = recoveryIdentity()
        val owner = currentQueueOwner()
        return withContext(Dispatchers.IO) {
            storeOutbound(owner, event, payload, dedupeKey, identity = identity)
        }
    }

    suspend fun enqueueUploadedAttachment(
        owner: String, sessionId: String, event: String, payload: JSONObject, dedupeKey: String,
    ): Boolean {
        val login = recoveryIdentity()
        val partition = currentQueueOwner()
        if (owner != sprefManager.getUsername()?.trim() || sessionId != partition)
            return false
        val json = payload.socketJson() ?: return false
        val ready = if (TextSubmission.DRAFT in json && preparer != null) {
            preparer.renewAttachment(json) ?: return false
        } else json
        if (login !== recoveryIdentity() || partition != currentQueueOwner()) return false
        return storeOutbound(partition, event, ready, dedupeKey, sessionId, login).accepted
    }

    private suspend fun storeOutbound(
        owner: String, event: String, payload: Any?, dedupeKey: String?, mediaSession: String? = null,
        identity: Any = recoveryIdentity(),
    ): EmitWithRetryResult {
        val json = payload.socketJson()
        val key = SocketRetryPolicy.autoDedupeKey(event, json)
        if (SocketRetryPolicy.requiresRetry(event) &&
            (key == null || SocketRetryPolicy.conversation(event, json) == null)) return EmitWithRetryResult.FAILED
        val scoped = (key ?: dedupeKey)?.let { "${owner.length}:$owner:$it" }
        val epoch = synchronized(lock) { generation }
        val result = persistence.withLock {
            if (owner.isBlank() || owner != currentQueueOwner()) return EmitWithRetryResult.FAILED
            if (synchronized(lock) { !queueCurrent(owner) } && !restorePersistedOutboundQueue(owner))
                return EmitWithRetryResult.FAILED
            val item = synchronized(lock) {
                if (identity !== recoveryIdentity() || epoch != generation || owner != loadedOwner || currentQueueOwner() != owner ||
                    (json != null && !SocketRetryPolicy.matchesOwner(json, owner)) ||
                    (mediaSession != null && (!sprefManager.getUserLogIn() || mediaSession != owner))
                ) return EmitWithRetryResult.FAILED
                val outbound = if (json != null && SocketRetryPolicy.requiresMessagingKey(event, json)) {
                    if (mediaSession != null && !SocketRetryPolicy.canReplayWithKey(
                            json, sprefManager.getPublicKey(), sprefManager.allowsLegacyEncryptedQueue()
                        )) return EmitWithRetryResult.FAILED
                    bindPhoneMessage(event, payload) ?: return EmitWithRetryResult.FAILED
                } else payload
                when (val planned = outboundRetryQueue.prepare(event, outbound.toAndroidSocketPayload(),
                    scoped, SocketRetryPolicy.conversation(event, json))) {
                    SocketOutboundRetryQueue.EnqueueResult.AlreadyQueued -> return EmitWithRetryResult.ALREADY_QUEUED
                    SocketOutboundRetryQueue.EnqueueResult.QueueFull -> return EmitWithRetryResult.QUEUE_FULL
                    is SocketOutboundRetryQueue.EnqueueResult.Queued -> planned.item
                }
            }
            withContext(NonCancellable) {
                when (persistQueueItem(item, owner)) {
                    PersistQueueResult.PERSISTED -> {
                        synchronized(lock) {
                            if (identity === recoveryIdentity() && generation == epoch && loadedOwner == owner && currentQueueOwner() == owner) {
                                outboundRetryQueue.restoreItem(item)
                                syncOutboundQueueCountLocked()
                            }
                        }
                        scheduleOutboundQueueWorker()
                        EmitWithRetryResult.QUEUED
                    }
                    PersistQueueResult.DUPLICATE -> EmitWithRetryResult.ALREADY_QUEUED
                    PersistQueueResult.FAILED -> EmitWithRetryResult.FAILED
                }
            }
        }
        if (result.accepted && identity === recoveryIdentity() && currentQueueOwner() == owner &&
            synchronized(lock) { generation == epoch }) {
            try {
                connect(forceReconnect = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                appLogger.warning(TAG, "Connection unavailable after queue commit")
            }
        }
        return result
    }

    private fun attachLocked(target: RealtimeSocketTransport, event: String, listener: RealtimeSocketListener) {
        val epoch = transportEpoch
        val owner = currentQueueOwner()
        val guarded = RealtimeSocketListener { args ->
            val current = synchronized(lock) {
                currentLogin() && epoch == transportEpoch && socket === target && listener in attached &&
                    owner.isNotBlank() && owner == currentQueueOwner() && authToken == requestedSocketToken()
            }
            if (current) listener.onEvent(args)
        }
        attached[listener] = guarded
        target.on(event, guarded)
    }

    private fun attachListenersLocked(targetSocket: RealtimeSocketTransport) {
        listenerBuckets.values.forEach { listenerMap ->
            listenerMap.forEach { (event, listener) ->
                attachLocked(targetSocket, event, listener)
            }
        }
    }

    private fun completeConnectionWaitersLocked(success: Boolean) {
        val waiters = drainConnectionWaitersLocked()
        waiters.forEach { waiter ->
            if (!waiter.isCompleted) waiter.complete(success)
        }
    }

    private fun drainConnectionWaitersLocked(): List<CompletableDeferred<Boolean>> {
        if (connectWaiters.isEmpty()) return emptyList()
        val pending = connectWaiters.toList()
        connectWaiters.clear()
        return pending
    }

    private fun scheduleOutboundQueueWorker() {
        queueWake.trySend(Unit)
        synchronized(lock) { ensureOutboundQueueWorkerLocked() }
        try {
            backgroundTaskScheduler.schedule(BackgroundTask.SOCKET_OUTBOUND_RETRY)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            appLogger.warning(TAG, "Persistent scheduling unavailable, keeping application retry active")
        }
    }

    private fun restartOutboundQueueWorkerLocked() {
        outboundQueueJob?.cancel()
        outboundQueueJob = null
        ensureOutboundQueueWorkerLocked()
    }

    private fun ensureOutboundQueueWorkerLocked() {
        if (outboundQueueJob?.isActive == true) {
            return
        }
        outboundQueueJob = outboundScope.launch {
            processOutboundQueue()
        }
    }

    private suspend fun processOutboundQueue() = kotlinx.coroutines.coroutineScope {
        while (true) {
            val readyItem = synchronized(lock) {
                if (loadedOwner == null) null else outboundRetryQueue.claimReady()
            }
            if (readyItem == null) {
                val waitMs = synchronized(lock) {
                    if (loadedOwner == null) null else outboundRetryQueue.millisUntilNextReady()
                }
                if (waitMs == null) {
                    queueWake.receive()
                    continue
                }
                withTimeoutOrNull(waitMs) { queueWake.receive() }
                continue
            }

            launch {
                try {
                    processItem(readyItem)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    handleOutboundFailure(readyItem, "transport unavailable")
                } finally {
                    synchronized(lock) { outboundRetryQueue.release(readyItem) }
                    queueWake.trySend(Unit)
                }
            }
        }
    }

    private suspend fun processItem(readyItem: SocketOutboundRetryQueue.QueueItem) {
        if (synchronized(lock) { !queueCurrent(currentQueueOwner()) }) {
            synchronized(lock) { if (!queueCurrent(currentQueueOwner())) clearLoadedQueueLocked() }
            return
        }
        val payload = readyItem.payload.socketJson()
        val isEncrypted = payload != null && SocketRetryPolicy.requiresMessagingKey(readyItem.event, payload)
        if (isEncrypted && !sprefManager.canSendEncryptedMessages()) {
            synchronized(lock) {
                if (outboundRetryQueue.claimed(readyItem)) {
                    outboundRetryQueue.defer(readyItem.queueId, 1_000)
                }
            }
            return
        }
        val staleKey = isEncrypted && !SocketRetryPolicy.canReplayWithKey(
            checkNotNull(payload), sprefManager.getPublicKey(), sprefManager.allowsLegacyEncryptedQueue(),
        )
        if ((staleKey && preparer?.supportsRotation(checkNotNull(payload)) != true) ||
            !belongsToCurrentMediaSession(readyItem.dedupeKey)) {
            try {
                persistence.withLock {
                    if (synchronized(lock) { loadedOwner != currentQueueOwner() ||
                            !outboundRetryQueue.claimed(readyItem) }) return@withLock
                    if (staleKey) socketOutboundQueueStore.reject(synchronized(lock) { loadedOwner } ?: return@withLock, readyItem.queueId, "stale_sender_key")
                    synchronized(lock) {
                        outboundRetryQueue.markSuccess(readyItem.queueId)
                        syncOutboundQueueCountLocked()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                handleOutboundFailure(readyItem, "unable to save key state")
            }
            return
        }

        if (!isConnected() || synchronized(lock) { authToken != requestedSocketToken() }) {
            val connectRequested = connect(forceReconnect = false)
            if (!connectRequested) {
                delay(OUTBOUND_CONNECT_RETRY_IDLE_MS)
                return
            }
            val connected = awaitConnected(DEFAULT_CONNECT_TIMEOUT_MS)
            if (!connected) {
                handleOutboundFailure(readyItem, "connect timeout")
                return
            }
        }

        var temporaryProbe = false
        val prepared = if (payload?.containsKey(TextSubmission.DRAFT) == true) {
            preparer?.prepare(payload, socketOutboundQueueStore, readyItem.queueId) { temporaryProbe = true } ?: run {
                handleOutboundFailure(readyItem, "awaiting encryption dependencies")
                null
            }
        } else payload
        if (payload != null && prepared == null) return
        val emitted = synchronized(lock) {
            val stillQueued = queueCurrent(currentQueueOwner()) && outboundRetryQueue.claimed(readyItem) &&
                (payload == null || SocketRetryPolicy.matchesOwner(payload, currentQueueOwner()))
            if (stillQueued && loadedOwner == currentQueueOwner() && authToken == requestedSocketToken() && SocketRetryPolicy.requiresRetry(readyItem.event)) {
                SocketRetryPolicy.autoDedupeKey(readyItem.event, payload)?.let {
                    awaitingAcceptance[it] = readyItem.queueId
                }
            }
            stillQueued && loadedOwner == currentQueueOwner() && belongsToCurrentMediaSession(readyItem.dedupeKey) &&
                authToken == requestedSocketToken() &&
                if (isEncrypted) {
                    val json = SocketRetryPolicy.privateWire(readyItem.event, checkNotNull(prepared))
                    outboundRetryQueue.notePrivateAttempt(readyItem.queueId, json, temporaryProbe)
                    val key = sprefManager.getPublicKey()
                    sprefManager.canSendEncryptedMessages() &&
                        SocketRetryPolicy.canReplayWithKey(json, key, sprefManager.allowsLegacyEncryptedQueue()) &&
                        emitImmediate(SocketRetryPolicy.wireEvent(readyItem.event, json), SocketRetryPolicy.bindMessagingKey(json, checkNotNull(key)))
                } else emitImmediate(readyItem.event, readyItem.payload)
        }
        if (emitted && SocketRetryPolicy.requiresRetry(readyItem.event)) {
            synchronized(lock) {
                outboundRetryQueue.defer(readyItem.queueId, 7_000)
            }
            return
        }
        if (emitted) {
            var removedItem: SocketOutboundRetryQueue.QueueItem? = null
            synchronized(lock) {
                removedItem = outboundRetryQueue.markSuccess(readyItem.queueId)
                syncOutboundQueueCountLocked()
            }
            removedItem?.let { deletePersistedQueueItem(it.queueId) }
            appLogger.debug(TAG, "Flushed queued outbound event=${readyItem.event}")
            return
        }

        handleOutboundFailure(readyItem, "socket disconnected before emit")
    }

    private suspend fun handleOutboundFailure(
        item: SocketOutboundRetryQueue.QueueItem,
        reason: String,
    ) {
        val failure = synchronized(lock) {
            if (!outboundRetryQueue.claimed(item) || loadedOwner != currentQueueOwner()) return
            val result = outboundRetryQueue.markFailure(item.queueId)
            syncOutboundQueueCountLocked()
            result
        }

        when (failure) {
            is SocketOutboundRetryQueue.FailureResult.RetryScheduled -> {
                persistence.withLock {
                    if (synchronized(lock) { loadedOwner == currentQueueOwner() && outboundRetryQueue.containsItem(failure.item) })
                        updatePersistedQueueItem(failure.item)
                }
                appLogger.warning(
                    TAG,
                    "Retrying queued event=${item.event} in ${failure.delayMs}ms (attempt=${failure.item.attempts}) due to $reason"
                )
            }
            is SocketOutboundRetryQueue.FailureResult.Dropped -> {
                deletePersistedQueueItem(failure.item.queueId)
                appLogger.error(
                    TAG,
                    "Dropped queued event=${item.event} after ${failure.item.attempts} attempts due to $reason"
                )
                crashReporter.reportSocketOutboundQueueIssue(
                    issueType = "SocketOutboundQueueDropped",
                    event = item.event,
                    reason = reason,
                    attempts = failure.item.attempts,
                    dedupeKey = item.dedupeKey,
                )
            }
            null -> Unit
        }
    }

    private enum class PersistQueueResult {
        PERSISTED,
        DUPLICATE,
        FAILED,
    }

    private fun watchQueue(account: String, login: Any) = outboundScope.launch {
        socketOutboundQueueStore.watchActiveIds(account) { ids ->
            persistence.withLock {
                val changed = synchronized(lock) {
                    login === recoveryIdentity() && queueCurrent(account) && currentQueueOwner() == account &&
                        !outboundRetryQueue.matchesIds(ids)
                }
                if (changed) {
                    check(restorePersistedOutboundQueue(account, reconcile = true))
                    queueWake.trySend(Unit)
                    synchronized(lock) { ensureOutboundQueueWorkerLocked() }
                }
            }
        }
    }

    private suspend fun restorePersistedOutboundQueue(currentOwner: String, reconcile: Boolean = false): Boolean {
        val epoch = synchronized(lock) { generation }
        val identity = recoveryIdentity()
        val restoredItems = try {
            socketOutboundQueueStore.restore(currentOwner)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            appLogger.warning(TAG, "Failed to restore outbound queue from DB")
            return false
        }

        val queueItems = restoredItems.mapNotNull { entity ->
            if (entity.nextAttemptAtMs == Long.MAX_VALUE || currentOwner.isBlank() || entity.ownerUsername != currentOwner ||
                !belongsToCurrentMediaSession(entity.dedupeKey)
            ) {
                return@mapNotNull null
            }

            val payload = runCatching {
                AndroidSocketOutboundPayloadCodec.decode(
                    payloadType = entity.payloadType,
                    payloadBody = entity.payloadBody,
                )
            }.getOrElse { decodeError ->
                appLogger.warning(TAG, "Skipping invalid persisted outbound payload")
                return@mapNotNull null
            }

            SocketOutboundRetryQueue.QueueItem(
                queueId = entity.queueId,
                event = entity.event,
                payload = payload,
                dedupeKey = entity.dedupeKey,
                attempts = entity.attempts,
                nextAttemptAtMs = entity.nextAttemptAtMs,
                conversation = SocketRetryPolicy.conversation(entity.event, payload.socketJson()),
            )
        }

        synchronized(lock) {
            if (identity !== recoveryIdentity() || generation != epoch || currentOwner != currentQueueOwner()) return false
            loadedLogin = identity
            loadedOwner = currentOwner
            if (reconcile) {
                val active = queueItems.mapTo(mutableSetOf()) { it.queueId }
                awaitingAcceptance.entries.removeAll { it.value !in active }
                outboundRetryQueue.reconcile(queueItems)
            } else {
                awaitingAcceptance.clear()
                outboundRetryQueue.replaceAll(queueItems)
                queueObserver?.cancel()
                queueObserver = watchQueue(currentOwner, identity)
            }
            syncOutboundQueueCountLocked()
        }

        crashReporter.addBreadcrumb(
            category = "socket",
            message = "Restored ${queueItems.size} queued outbound socket events from DB"
        )
        return true
    }

    private suspend fun persistQueueItem(
        item: SocketOutboundRetryQueue.QueueItem,
        owner: String = currentQueueOwner(),
    ): PersistQueueResult {
        val encodedPayload = runCatching {
            AndroidSocketOutboundPayloadCodec.encode(item.payload)
        }.getOrElse { error ->
            appLogger.warning(TAG, "Failed to encode outbound payload")
            return PersistQueueResult.FAILED
        }

        return runCatching {
            socketOutboundQueueStore.insert(
                SocketOutboundQueueRecord(
                    queueId = item.queueId,
                    event = item.event,
                    ownerUsername = owner,
                    payloadType = encodedPayload.payloadType,
                    payloadBody = encodedPayload.payloadBody,
                    dedupeKey = item.dedupeKey,
                    attempts = item.attempts,
                    nextAttemptAtMs = item.nextAttemptAtMs,
                    createdAtMs = appClock.currentTimeMillis(),
                )
            )
        }.fold(
            onSuccess = { inserted ->
                if (inserted) PersistQueueResult.PERSISTED else PersistQueueResult.DUPLICATE
            },
            onFailure = { error ->
                if (error is CancellationException) throw error
                appLogger.warning(TAG, "Failed to persist outbound queue item")
                PersistQueueResult.FAILED
            }
        )
    }

    private suspend fun updatePersistedQueueItem(item: SocketOutboundRetryQueue.QueueItem) {
        runCatching {
            socketOutboundQueueStore.updateRetryState(
                queueId = item.queueId,
                attempts = item.attempts,
                nextAttemptAtMs = item.nextAttemptAtMs,
            )
        }.onFailure { error ->
            if (error is CancellationException) throw error
            appLogger.warning(TAG, "Failed to update retry state")
        }
    }

    private suspend fun deletePersistedQueueItem(queueId: String) {
        runCatching {
            socketOutboundQueueStore.deleteByQueueId(queueId)
        }.onFailure { error ->
            if (error is CancellationException) throw error
            appLogger.warning(TAG, "Failed to delete outbound queue item")
        }
    }

    private fun belongsToCurrentMediaSession(dedupeKey: String?): Boolean {
        if (dedupeKey?.startsWith("media-session:") != true) return true
        val expected = dedupeKey.removePrefix("media-session:").substringBefore(':')
        return expected == sprefManager.existingMediaSubmissionSessionId()
    }

    private fun requestedSocketToken(): String = sprefManager.getToken().trim()
        .removePrefix("Bearer ").removePrefix("bearer ").trim()

    private fun currentQueueOwner(): String {
        return if (sprefManager.getUserLogIn()) sprefManager.messagingAccount().orEmpty() else ""
    }

    private fun syncOutboundQueueCountLocked() {
        _queuedOutboundCount.value = outboundRetryQueue.size
    }
}


private fun Any?.toAndroidSocketPayload(): Any? = when (this) {
    is JsonObject -> JSONObject(toString())
    is JsonArray -> JSONArray(toString())
    else -> this
}
