package com.dino.message.corefeature.data.socket

import com.dino.message.corefeature.data.spref.SPrefManager
import com.dino.message.corefeature.domain.background.BackgroundTask
import com.dino.message.corefeature.domain.background.BackgroundTaskRegistry
import com.dino.message.corefeature.domain.background.BackgroundTaskScheduler
import com.dino.message.corefeature.domain.logging.AppLogger
import com.dino.message.corefeature.domain.socket.RealtimeSocketEvents
import com.dino.message.corefeature.domain.socket.RealtimeSocketGateway
import com.dino.message.corefeature.domain.system.AppClock
import com.dino.message.crashfeature.data.service.CrashReporter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import org.json.JSONObject
import kotlinx.serialization.json.Json
import com.dino.message.corefeature.data.socket.SocketRetryPolicy
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import org.json.JSONArray

private typealias EmitWithRetryResult = RealtimeSocketGateway.EmitWithRetryResult

class AppSocketManager constructor(
    private val sprefManager: SPrefManager,
    private val crashReporter: CrashReporter,
    private val socketOutboundQueueStore: SocketOutboundQueueStore,
    private val transportFactory: RealtimeSocketTransportFactory,
    private val backgroundTaskScheduler: BackgroundTaskScheduler,
    private val appClock: AppClock,
    private val appLogger: AppLogger,
    backgroundTaskRegistry: BackgroundTaskRegistry,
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
    private val listenerBuckets = mutableMapOf<String, MutableMap<String, RealtimeSocketListener>>()
    private val connectWaiters = mutableListOf<CompletableDeferred<Boolean>>()
    private val outboundRetryQueue = SocketOutboundRetryQueue(
        maxRetries = MAX_OUTBOUND_RETRIES,
        initialBackoffMs = OUTBOUND_BACKOFF_INITIAL_MS,
        maxBackoffMs = OUTBOUND_BACKOFF_MAX_MS,
        maxQueueSize = MAX_OUTBOUND_QUEUE_SIZE,
        timeProvider = appClock::currentTimeMillis,
        queueIdProvider = { UUID.randomUUID().toString() },
    )
    private val outboundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var outboundQueueJob: Job? = null
    private val _queuedOutboundCount = MutableStateFlow(0)
    override val queuedOutboundCount: StateFlow<Int> = _queuedOutboundCount.asStateFlow()

    private var socket: RealtimeSocketTransport? = null
    private var authToken: String? = null
    private var isConnecting = false

    init {
        backgroundTaskRegistry.register(BackgroundTask.SOCKET_OUTBOUND_RETRY) {
            synchronized(lock) {
                restartOutboundQueueWorkerLocked()
            }
        }
        restorePersistedOutboundQueue()
    }

    override fun connect(forceReconnect: Boolean): Boolean {
        val token = requestedSocketToken()
        if (token.isBlank()) {
            appLogger.warning(TAG, "Token is blank; skipping socket connect")
            crashReporter.addBreadcrumb(
                category = "socket",
                message = "Skipping socket connect because auth token is blank"
            )
            return false
        }

        synchronized(lock) {
            val activeSocket = socket
            when (RealtimeSocketConnectionPlanner.plan(
                currentToken = authToken,
                requestedToken = token,
                hasTransport = activeSocket != null,
                isConnected = activeSocket?.isConnected() == true,
                isConnecting = isConnecting,
                forceReconnect = forceReconnect,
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
            activeSocket?.offAll()
            activeSocket?.disconnect()

            val createdSocket = transportFactory.create(token) ?: run {
                completeConnectionWaitersLocked(success = false)
                isConnecting = false
                return false
            }

            socket = createdSocket
            authToken = token
            isConnecting = true

            createdSocket.on(RealtimeSocketEvents.CONNECT, RealtimeSocketListener {
                crashReporter.addBreadcrumb(
                    category = "socket",
                    message = "Socket connected"
                )
                val waiters = synchronized(lock) {
                    if (socket !== createdSocket) return@RealtimeSocketListener
                    isConnecting = false
                    scheduleOutboundQueueWorker()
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
                    if (socket !== createdSocket) return@RealtimeSocketListener
                    isConnecting = false
                    completeConnectionWaitersLocked(success = false)
                }
            })

            createdSocket.on(RealtimeSocketEvents.CONNECT_ERROR, RealtimeSocketListener { args ->
                val error = args.firstOrNull()?.toString()?.take(160) ?: "unknown"
                crashReporter.addBreadcrumb(
                    category = "socket",
                    message = "Socket connect error=$error"
                )
                synchronized(lock) {
                    if (socket !== createdSocket) return@RealtimeSocketListener
                    isConnecting = false
                    completeConnectionWaitersLocked(success = false)
                }
            })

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
            if (socket?.isConnected() == true) {
                return true
            }
            connectWaiters.add(waiter)
        }

        return withTimeoutOrNull(timeoutMs) {
            waiter.await()
        } ?: false
    }

    override fun disconnect(clearListeners: Boolean) {
        synchronized(lock) {
            socket?.offAll()
            socket?.disconnect()
            socket = null
            authToken = null
            isConnecting = false
            completeConnectionWaitersLocked(success = false)
            if (clearListeners) {
                listenerBuckets.clear()
                outboundRetryQueue.clear()
                syncOutboundQueueCountLocked()
            }
        }
        if (clearListeners) {
            clearPersistedOutboundQueue()
        }
    }

    override fun isConnected(): Boolean = synchronized(lock) {
        socket?.isConnected() == true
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
                socket?.off(event, previous)
            }
            ownerListeners[event] = wrappedListener
            socket?.on(event, wrappedListener)
        }
    }

    override fun unregisterOwner(owner: String) {
        synchronized(lock) {
            val listeners = listenerBuckets.remove(owner) ?: return
            listeners.forEach { (event, listener) ->
                socket?.off(event, listener)
            }
        }
    }

    override fun emit(event: String, payload: Any?): Boolean {
        if (AndroidSocketRetryPolicy.requiresRetry(event)) {
            val dedupeKey = AndroidSocketRetryPolicy.autoDedupeKey(event, payload)
            crashReporter.addBreadcrumb(
                category = "socket",
                message = "Direct emit rerouted to retry queue for event=$event"
            )
            return when (emitWithRetry(event = event, payload = payload, dedupeKey = dedupeKey)) {
                EmitWithRetryResult.QUEUE_FULL, EmitWithRetryResult.FAILED -> false
                EmitWithRetryResult.EMITTED,
                EmitWithRetryResult.QUEUED,
                EmitWithRetryResult.ALREADY_QUEUED -> true
            }
        }
        return emitImmediate(event, payload)
    }

    override fun emitNonRetryable(
        event: String,
        payload: Any?,
        reason: String,
    ): Boolean {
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
        val activeSocket = synchronized(lock) { socket }
        if (activeSocket == null || !activeSocket.isConnected()) {
            return false
        }
        activeSocket.emit(event, payload.toAndroidSocketPayload())
        return true
    }

    override suspend fun queueWithRetry(event: String, payload: Any?, dedupeKey: String?): EmitWithRetryResult =
        emitWithRetry(event, payload, dedupeKey)

    private fun emitWithRetry(
        event: String,
        payload: Any?,
        dedupeKey: String?,
    ): EmitWithRetryResult {
        val json = payload.socketJson()
        val outbound = if (json != null && SocketRetryPolicy.requiresMessagingKey(event, json)) {
            bindPhoneMessage(event, payload) ?: return EmitWithRetryResult.FAILED
        } else payload
        if (emitImmediate(event, outbound)) {
            return EmitWithRetryResult.EMITTED
        }

        val enqueueResult = synchronized(lock) {
            val result = outboundRetryQueue.enqueue(
                event = event,
                payload = outbound.toAndroidSocketPayload(),
                dedupeKey = dedupeKey,
            )
            when (result) {
                is SocketOutboundRetryQueue.EnqueueResult.Queued -> {
                    syncOutboundQueueCountLocked()
                    scheduleOutboundQueueWorker()
                }
                SocketOutboundRetryQueue.EnqueueResult.AlreadyQueued,
                SocketOutboundRetryQueue.EnqueueResult.QueueFull -> Unit
            }
            result
        }

        val finalResult = when (enqueueResult) {
            is SocketOutboundRetryQueue.EnqueueResult.Queued -> {
                when (persistQueueItem(enqueueResult.item)) {
                    PersistQueueResult.PERSISTED -> Unit
                    PersistQueueResult.DUPLICATE -> {
                        synchronized(lock) {
                            outboundRetryQueue.markSuccess(enqueueResult.item.queueId)
                            syncOutboundQueueCountLocked()
                        }
                        return EmitWithRetryResult.ALREADY_QUEUED
                    }
                    PersistQueueResult.FAILED -> {
                        crashReporter.reportSocketOutboundQueueIssue(
                            issueType = "SocketOutboundQueuePersistenceFailed",
                            event = event,
                            reason = "db_insert_failed",
                            attempts = enqueueResult.item.attempts,
                            dedupeKey = dedupeKey,
                        )
                    }
                }
                appLogger.warning(
                    TAG,
                    "Queued outbound emit event=$event dedupeKey=${dedupeKey ?: enqueueResult.item.queueId}"
                )
                EmitWithRetryResult.QUEUED
            }
            SocketOutboundRetryQueue.EnqueueResult.AlreadyQueued -> EmitWithRetryResult.ALREADY_QUEUED
            SocketOutboundRetryQueue.EnqueueResult.QueueFull -> {
                appLogger.error(TAG, "Outbound queue full; dropping event=$event")
                crashReporter.reportSocketOutboundQueueIssue(
                    issueType = "SocketOutboundQueueFull",
                    event = event,
                    reason = "queue_full",
                    attempts = 0,
                    dedupeKey = dedupeKey,
                )
                EmitWithRetryResult.QUEUE_FULL
            }
        }

        connect(forceReconnect = false)
        return finalResult
    }

    /** Persist before sending so an upload worker can safely mark its handoff complete. */
    fun enqueueUploadedAttachment(
        owner: String,
        sessionId: String,
        event: String,
        payload: JSONObject,
        dedupeKey: String,
    ): Boolean {
        val stored = synchronized(lock) {
            if (!sprefManager.getUserLogIn() || currentQueueOwner() != owner ||
                sprefManager.existingMediaSubmissionSessionId() != sessionId
            ) return false
            val json = payload.socketJson() ?: return false
            val encrypted = SocketRetryPolicy.requiresMessagingKey(event, json)
            if (encrypted && (!sprefManager.canSendEncryptedMessages() || !SocketRetryPolicy.canReplayWithKey(
                    json, sprefManager.getPublicKey(), sprefManager.allowsLegacyEncryptedQueue(),
                ))
            ) return false
            val outbound = if (encrypted) SocketRetryPolicy.bindMessagingKey(json, checkNotNull(sprefManager.getPublicKey())) else json
            val scopedKey = "media-session:$sessionId:$dedupeKey"
            when (val result = outboundRetryQueue.enqueue(event, outbound.toAndroidSocketPayload(), scopedKey)) {
                is SocketOutboundRetryQueue.EnqueueResult.Queued -> {
                    val item = result.item
                    when (persistQueueItem(item, owner)) {
                        PersistQueueResult.PERSISTED -> {
                            syncOutboundQueueCountLocked()
                            true
                        }
                        PersistQueueResult.DUPLICATE -> {
                            outboundRetryQueue.markSuccess(item.queueId)
                            true
                        }
                        PersistQueueResult.FAILED -> {
                            outboundRetryQueue.markSuccess(item.queueId)
                            false
                        }
                    }
                }
                SocketOutboundRetryQueue.EnqueueResult.AlreadyQueued -> true
                SocketOutboundRetryQueue.EnqueueResult.QueueFull -> false
            }
        }
        if (stored) {
            connect(forceReconnect = false)
            scheduleOutboundQueueWorker()
        }
        return stored
    }

    private fun attachListenersLocked(targetSocket: RealtimeSocketTransport) {
        listenerBuckets.values.forEach { listenerMap ->
            listenerMap.forEach { (event, listener) ->
                targetSocket.on(event, listener)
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
        backgroundTaskScheduler.schedule(BackgroundTask.SOCKET_OUTBOUND_RETRY)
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

    private suspend fun processOutboundQueue() {
        while (true) {
            val readyItem = synchronized(lock) {
                outboundRetryQueue.peekReady()
            }
            if (readyItem == null) {
                val waitMs = synchronized(lock) {
                    outboundRetryQueue.millisUntilNextReady()
                }
                if (waitMs == null) {
                    return
                }
                delay(waitMs)
                continue
            }

            val payload = readyItem.payload.socketJson()
            val isEncrypted = payload != null && SocketRetryPolicy.requiresMessagingKey(readyItem.event, payload)
            if (isEncrypted && !sprefManager.canSendEncryptedMessages()) {
                synchronized(lock) {
                    if (outboundRetryQueue.peekReady()?.queueId == readyItem.queueId) {
                        outboundRetryQueue.defer(readyItem.queueId, 1_000)
                    }
                }
                continue
            }
            val staleKey = isEncrypted && !SocketRetryPolicy.canReplayWithKey(
                checkNotNull(payload), sprefManager.getPublicKey(), sprefManager.allowsLegacyEncryptedQueue(),
            )
            if (staleKey || !belongsToCurrentMediaSession(readyItem.dedupeKey)) {
                synchronized(lock) {
                    outboundRetryQueue.markSuccess(readyItem.queueId)
                    syncOutboundQueueCountLocked()
                }
                deletePersistedQueueItem(readyItem.queueId)
                continue
            }

            if (!isConnected() || synchronized(lock) { authToken != requestedSocketToken() }) {
                val connectRequested = connect(forceReconnect = false)
                if (!connectRequested) {
                    delay(OUTBOUND_CONNECT_RETRY_IDLE_MS)
                    continue
                }
                val connected = awaitConnected(DEFAULT_CONNECT_TIMEOUT_MS)
                if (!connected) {
                    handleOutboundFailure(readyItem, "connect timeout")
                    continue
                }
            }

            val emitted = synchronized(lock) {
                val stillQueued = outboundRetryQueue.peekReady()?.queueId == readyItem.queueId
                stillQueued && belongsToCurrentMediaSession(readyItem.dedupeKey) &&
                    authToken == requestedSocketToken() &&
                    if (isEncrypted) {
                        val json = checkNotNull(payload)
                        val key = sprefManager.getPublicKey()
                        sprefManager.canSendEncryptedMessages() &&
                            SocketRetryPolicy.canReplayWithKey(json, key, sprefManager.allowsLegacyEncryptedQueue()) &&
                            emitImmediate(readyItem.event, SocketRetryPolicy.bindMessagingKey(json, checkNotNull(key)))
                    } else emitImmediate(readyItem.event, readyItem.payload)
            }
            if (emitted) {
                var removedItem: SocketOutboundRetryQueue.QueueItem? = null
                synchronized(lock) {
                    removedItem = outboundRetryQueue.markSuccess(readyItem.queueId)
                    syncOutboundQueueCountLocked()
                }
                removedItem?.let { deletePersistedQueueItem(it.queueId) }
                appLogger.debug(TAG, "Flushed queued outbound event=${readyItem.event}")
                continue
            }

            handleOutboundFailure(readyItem, "socket disconnected before emit")
        }
    }

    private fun handleOutboundFailure(
        item: SocketOutboundRetryQueue.QueueItem,
        reason: String,
    ) {
        val failure = synchronized(lock) {
            val result = outboundRetryQueue.markFailure(item.queueId)
            syncOutboundQueueCountLocked()
            result
        }

        when (failure) {
            is SocketOutboundRetryQueue.FailureResult.RetryScheduled -> {
                updatePersistedQueueItem(failure.item)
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

    private fun restorePersistedOutboundQueue() {
        val currentOwner = currentQueueOwner()
        val restoredItems = runCatching {
            runBlocking(Dispatchers.IO) {
                socketOutboundQueueStore.getAll()
            }
        }.getOrElse { error ->
            appLogger.error(TAG, "Failed to restore outbound queue from DB", error)
            crashReporter.reportSocketOutboundQueueIssue(
                issueType = "SocketOutboundQueueRestoreFailed",
                event = "restore",
                reason = error.message ?: "unknown",
                attempts = 0,
                dedupeKey = null,
            )
            emptyList()
        }

        if (restoredItems.isEmpty()) {
            return
        }

        val queueItems = restoredItems.mapNotNull { entity ->
            if (currentOwner.isBlank() || entity.ownerUsername != currentOwner ||
                !belongsToCurrentMediaSession(entity.dedupeKey)
            ) {
                deletePersistedQueueItem(entity.queueId)
                return@mapNotNull null
            }

            val payload = runCatching {
                AndroidSocketOutboundPayloadCodec.decode(
                    payloadType = entity.payloadType,
                    payloadBody = entity.payloadBody,
                )
            }.getOrElse { decodeError ->
                appLogger.error(TAG, "Dropping invalid persisted outbound payload queueId=${entity.queueId}", decodeError)
                deletePersistedQueueItem(entity.queueId)
                return@mapNotNull null
            }

            SocketOutboundRetryQueue.QueueItem(
                queueId = entity.queueId,
                event = entity.event,
                payload = payload,
                dedupeKey = entity.dedupeKey,
                attempts = entity.attempts,
                nextAttemptAtMs = entity.nextAttemptAtMs,
            )
        }

        synchronized(lock) {
            outboundRetryQueue.replaceAll(queueItems)
            syncOutboundQueueCountLocked()
        }

        crashReporter.addBreadcrumb(
            category = "socket",
            message = "Restored ${queueItems.size} queued outbound socket events from DB"
        )
    }

    private fun persistQueueItem(
        item: SocketOutboundRetryQueue.QueueItem,
        owner: String = currentQueueOwner(),
    ): PersistQueueResult {
        val encodedPayload = runCatching {
            AndroidSocketOutboundPayloadCodec.encode(item.payload)
        }.getOrElse { error ->
            appLogger.error(TAG, "Failed to encode outbound payload queueId=${item.queueId}", error)
            return PersistQueueResult.FAILED
        }

        return runCatching {
            runBlocking(Dispatchers.IO) {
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
            }
        }.fold(
            onSuccess = { inserted ->
                if (inserted) PersistQueueResult.PERSISTED else PersistQueueResult.DUPLICATE
            },
            onFailure = { error ->
                appLogger.error(TAG, "Failed to persist outbound queue item queueId=${item.queueId}", error)
                PersistQueueResult.FAILED
            }
        )
    }

    private fun updatePersistedQueueItem(item: SocketOutboundRetryQueue.QueueItem) {
        runCatching {
            runBlocking(Dispatchers.IO) {
                socketOutboundQueueStore.updateRetryState(
                    queueId = item.queueId,
                    attempts = item.attempts,
                    nextAttemptAtMs = item.nextAttemptAtMs,
                )
            }
        }.onFailure { error ->
            appLogger.error(TAG, "Failed to update retry state for queueId=${item.queueId}", error)
        }
    }

    private fun deletePersistedQueueItem(queueId: String) {
        runCatching {
            runBlocking(Dispatchers.IO) {
                socketOutboundQueueStore.deleteByQueueId(queueId)
            }
        }.onFailure { error ->
            appLogger.error(TAG, "Failed to delete outbound queue item queueId=$queueId", error)
        }
    }

    private fun clearPersistedOutboundQueue() {
        runCatching {
            runBlocking(Dispatchers.IO) {
                socketOutboundQueueStore.clearAll()
            }
        }.onFailure { error ->
            appLogger.error(TAG, "Failed to clear persisted outbound queue", error)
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
        return sprefManager.getUsername().orEmpty().trim()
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
