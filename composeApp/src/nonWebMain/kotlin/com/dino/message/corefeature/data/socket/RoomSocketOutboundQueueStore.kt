package com.dino.message.corefeature.data.socket

import kotlinx.serialization.json.Json
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

class RoomSocketOutboundQueueStore(
    private val socketOutboundQueueDao: SocketOutboundQueueDao,
    override val replyClaims: StoryReplyClaims? = null,
    private val upgradedLogins: (String) -> Set<String> = { emptySet() },
) : SocketOutboundQueueStore, MessageInboxStore, PreparedTextStore, InboxProjection, StoryReplyStore {
    constructor(dao: SocketOutboundQueueDao, upgradedLogins: (String) -> Set<String>) :
        this(dao, null, upgradedLogins)

    // Subscribe after restore, including the first snapshot. An older gateway can
    // finish a committed admission after its successor has already restored.
    override fun activeIds(account: String) = channelFlow {
        for (previous in upgradedLogins(account)) launch {
            launch {
                socketOutboundQueueDao.hasLateArrivals(previous, account).collect { available ->
                    if (available && previous in upgradedLogins(account))
                        socketOutboundQueueDao.upgradeLogin(previous, account)
                }
            }
            socketOutboundQueueDao.activeIds(previous).distinctUntilChanged().collect { ids ->
                if (ids.isNotEmpty() && previous in upgradedLogins(account))
                    socketOutboundQueueDao.upgradeLogin(previous, account)
            }
        }
        socketOutboundQueueDao.activeIds(account).distinctUntilChanged().collect { send(it) }
    }

    override fun savedReplies(account: String, after: String) = socketOutboundQueueDao.savedReplies(account, after)
    override suspend fun recoveryIds(account: String, after: String, end: String) =
        socketOutboundQueueDao.recoveryIds(account, after, end)
    override suspend fun pauseReply(account: String, id: String) = socketOutboundQueueDao.pauseReply(account, id)
    override suspend fun findReply(account: String, key: String?, id: String, manual: Boolean) =
        socketOutboundQueueDao.findReply(account, key, id, manual)

    override suspend fun replayable(account: String, publicKey: String?, after: String) =
        socketOutboundQueueDao.replayable(account, publicKey, after)

    override suspend fun unfinished(account: String, story: Long, publicKey: String) =
        socketOutboundQueueDao.unfinished(account, story, publicKey)

    override suspend fun remember(account: String, story: Long, publicKey: String, reply: SealedStoryReply) =
        socketOutboundQueueDao.remember(StoryReplyOperation(reply.operationId, account, story,
            publicKey, reply.ciphertext, reply.wrappedKey))

    override suspend fun finishReply(account: String, operationId: String) =
        socketOutboundQueueDao.finishReply(account, operationId)

    override fun unprojected(account: String, conversation: String, afterId: String) =
        socketOutboundQueueDao.unprojected(account, conversation, afterId)

    override suspend fun projected(account: String, row: EncryptedArrival, current: () -> Boolean) =
        socketOutboundQueueDao.writeProjection(current) {
            socketOutboundQueueDao.projected(account, row.conversation, row.id, row.ciphertext)
        }

    override suspend fun resetCursor(account: String, previous: String) =
        socketOutboundQueueDao.resetCursor(account, previous) == 1

    override suspend fun loadHeld(owner: String, id: String) = socketOutboundQueueDao.loadHeld(owner, id)
    override suspend fun loadDraft(owner: String, id: String) = socketOutboundQueueDao.loadDraft(owner, id)
    override suspend fun saveDraft(owner: String, id: String, expected: String, payload: String) =
        socketOutboundQueueDao.saveDraft(owner, id, expected, payload) == 1

    override suspend fun cursor(account: String) = socketOutboundQueueDao.cursor(account)

    override suspend fun commitPage(account: String, page: InboxPage) =
        socketOutboundQueueDao.commitPage(account, page)

    override suspend fun stage(account: String, arrivals: List<EncryptedArrival>) {
        socketOutboundQueueDao.stage(arrivals.map {
            EncryptedInboxEntity(account, it.id, it.conversation, it.ciphertext)
        })
    }

    override suspend fun receipt(account: String, conversation: String, ids: List<String>, read: Boolean) =
        ids.chunked(100).flatMap { socketOutboundQueueDao.receipt(account, conversation, it, read) }

    override suspend fun viewed(account: String, ids: List<String>) {
        ids.chunked(100).forEach { socketOutboundQueueDao.viewed(account, it) }
    }

    override fun hasPendingReceipts(account: String) =
        socketOutboundQueueDao.hasPendingReceipts(account).distinctUntilChanged()

    override suspend fun pending(account: String): ReceiptBatch? {
        val rows = socketOutboundQueueDao.pending(account)
        val state = rows.firstOrNull()?.pending ?: return null
        return ReceiptBatch(state == 2, rows.filter { it.pending == state }.map { it.messageId })
    }

    override suspend fun confirm(account: String, batch: ReceiptBatch) {
        socketOutboundQueueDao.confirm(account, batch.ids, if (batch.read) 2 else 1, if (batch.read) -1 else 0)
    }


    private fun SocketOutboundQueueEntity.record() = SocketOutboundQueueRecord(
        queueId, event, ownerUsername, payloadType, payloadBody, dedupeKey, attempts, nextAttemptAtMs, createdAtMs,
    )

    override suspend fun getAll() = socketOutboundQueueDao.getAll().map { it.record() }

    override suspend fun restore(account: String): List<SocketOutboundQueueRecord> {
        if (account.isBlank()) return emptyList()
        upgradedLogins(account).forEach { socketOutboundQueueDao.upgradeLogin(it, account) }
        for (row in socketOutboundQueueDao.missingProjections(account)) {
            val item = runCatching { submission(row.record()) }.getOrNull() ?: continue
            socketOutboundQueueDao.recoverProjection(account, item.queueId, item.clientId, item.conversation)
        }
        // SQLite rowid preserves insertion order across tied timestamps and wall-clock changes.
        return socketOutboundQueueDao.forOwner(account).map { it.record() }
    }

    override fun observe(account: String, conversation: String) = socketOutboundQueueDao.observe(account, conversation)
    override suspend fun accept(account: String, queueId: String, mid: String) = socketOutboundQueueDao.accept(account, queueId, mid)
    override suspend fun reject(account: String, queueId: String, failure: String) = socketOutboundQueueDao.reject(account, queueId, failure)
    override suspend fun resolve(account: String, queueId: String, cancel: Boolean) =
        socketOutboundQueueDao.resolve(account, queueId, cancel)

    private fun submission(item: SocketOutboundQueueRecord): SubmissionEntity? {
        if (!SocketRetryPolicy.requiresRetry(item.event) || item.payloadType != "json_object") return null
        val body = Json.parseToJsonElement(item.payloadBody ?: return null) as? JsonObject ?: return null
        fun value(key: String) = (body[key] as? JsonPrimitive)?.contentOrNull
        val client = if (SocketRetryPolicy.isSubmission(item.event)) value("client_message_id") ?: return null
            else SocketRetryPolicy.autoDedupeKey(item.event, body) ?: return null
        val conversation = SocketRetryPolicy.conversation(item.event, body) ?: return null
        return SubmissionEntity(item.queueId, client, item.ownerUsername, conversation, item.createdAtMs)
    }

    override suspend fun insert(item: SocketOutboundQueueRecord): Boolean {
        return socketOutboundQueueDao.submit(
            SocketOutboundQueueEntity(
                queueId = item.queueId,
                event = item.event,
                ownerUsername = item.ownerUsername,
                payloadType = item.payloadType,
                payloadBody = item.payloadBody,
                dedupeKey = item.dedupeKey,
                attempts = item.attempts,
                nextAttemptAtMs = item.nextAttemptAtMs,
                createdAtMs = item.createdAtMs,
            ), submission(item)
        )
    }

    override suspend fun deleteByQueueId(queueId: String) {
        socketOutboundQueueDao.deleteByQueueId(queueId)
    }

    override suspend fun updateRetryState(
        queueId: String,
        attempts: Int,
        nextAttemptAtMs: Long,
    ) {
        socketOutboundQueueDao.updateRetryState(
            queueId = queueId,
            attempts = attempts,
            nextAttemptAtMs = nextAttemptAtMs,
        )
    }

    override suspend fun clearAll() {
        socketOutboundQueueDao.clearAll()
    }
}
