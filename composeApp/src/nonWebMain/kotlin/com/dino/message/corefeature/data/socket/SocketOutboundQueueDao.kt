package com.dino.message.corefeature.data.socket

import androidx.room.Dao
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface SocketOutboundQueueDao : com.dino.message.corefeature.data.db.ProjectionWriter {
    @Query("DELETE FROM messages WHERE account=:account")
    suspend fun clearPrivateCache(account: String)

    @Query("DELETE FROM group_messages WHERE account=:account")
    suspend fun clearGroupCache(account: String)

    @Query("UPDATE encrypted_inbox SET projected=0 WHERE account=:account AND projected=1 AND ciphertext!='{}' AND conversation!=''")
    suspend fun invalidateProjections(account: String)

    // Only the plaintext projections are disposable. The inbox, outbox, receipts,
    // reply journal and synchronization state must survive sign-out together.
    @Transaction
    suspend fun clearConversationCache(account: String) {
        clearPrivateCache(account)
        clearGroupCache(account)
        invalidateProjections(account)
    }

    @Query("""SELECT story, operationId, ciphertext, wrappedKey, publicKey FROM story_reply_operations
        WHERE account=:account AND (:publicKey IS NULL OR publicKey=:publicKey) AND paused=0 AND operationId GLOB 'v2-*' AND operationId>:after
        ORDER BY operationId LIMIT 20""")
    suspend fun replayable(account: String, publicKey: String?, after: String): List<PendingStoryReply>

    @Query("""SELECT operationId FROM story_reply_operations WHERE account=:account AND paused=0
        AND operationId>:after AND operationId<:end AND length(operationId)=53
        ORDER BY operationId LIMIT 50""")
    suspend fun recoveryIds(account: String, after: String, end: String): List<String>

    @Query("""SELECT operationId, ciphertext, wrappedKey FROM story_reply_operations
        WHERE account=:account AND story=:story AND publicKey=:publicKey""")
    suspend fun unfinished(account: String, story: Long, publicKey: String): List<SealedStoryReply>

    @Query("UPDATE story_reply_operations SET paused=1 WHERE account=:account AND operationId=:id")
    suspend fun pauseReply(account: String, id: String)

    @Query("SELECT operationId, story, paused FROM story_reply_operations WHERE account=:account AND operationId>:after ORDER BY operationId LIMIT 21")
    fun savedReplies(account: String, after: String): kotlinx.coroutines.flow.Flow<List<SavedReply>>

    @Query("SELECT story, operationId, ciphertext, wrappedKey, publicKey FROM story_reply_operations WHERE account=:account AND (:key IS NULL OR publicKey=:key) AND operationId=:id AND (paused=0 OR :manual)")
    suspend fun findReply(account: String, key: String?, id: String, manual: Boolean): PendingStoryReply?

    @Insert
    suspend fun remember(reply: StoryReplyOperation)

    @Query("DELETE FROM story_reply_operations WHERE account=:account AND operationId=:operationId")
    suspend fun finishReply(account: String, operationId: String)


    @Query("SELECT payloadBody FROM socket_outbound_queue WHERE ownerUsername=:owner AND queueId=:id AND nextAttemptAtMs<9223372036854775807")
    suspend fun loadDraft(owner: String, id: String): String?

    @Query("""SELECT q.payloadBody FROM socket_outbound_queue q
        JOIN message_submissions s ON q.queueId=s.queueId AND q.ownerUsername=s.account
        WHERE q.ownerUsername=:owner AND q.queueId=:id AND q.event='send_message'
        AND q.nextAttemptAtMs=9223372036854775807 AND s.serverId IS NULL
        AND s.failure IN ('recipient_changed','recipient_unverified')""")
    suspend fun loadHeld(owner: String, id: String): String?

    @Query("UPDATE socket_outbound_queue SET payloadBody=:payload WHERE payloadBody=:expected AND ownerUsername=:owner AND queueId=:id AND nextAttemptAtMs<9223372036854775807")
    suspend fun saveDraft(owner: String, id: String, expected: String, payload: String): Int

    @Query(
        """
        SELECT * FROM socket_outbound_queue
        ORDER BY nextAttemptAtMs ASC, createdAtMs ASC, rowid ASC
        """
    )
    suspend fun getAll(): List<SocketOutboundQueueEntity>

    @Query("""UPDATE OR IGNORE socket_outbound_queue SET ownerUsername=:account,
        dedupeKey=:dedupe, payloadBody=:body WHERE ownerUsername=:previous AND queueId=:id""")
    suspend fun moveOperation(previous: String, account: String, id: String, dedupe: String, body: String): Int

    @Query("UPDATE message_submissions SET account=:account WHERE queueId=:id AND account=:previous")
    suspend fun moveProjection(previous: String, account: String, id: String)

    @Query("UPDATE story_reply_operations SET account=:account WHERE account=:previous")
    suspend fun moveReplies(previous: String, account: String)

    @Query("""UPDATE OR IGNORE encrypted_inbox SET account=:account, projected=0
        WHERE account=:previous""")
    suspend fun moveInbox(previous: String, account: String)

    // A verified login may already have synced the same message under its claim.
    // Carry only an exact pending read forward, never replacing canonical content.
    @Query("""UPDATE encrypted_inbox SET pending=2 WHERE account=:account AND pending IN (0,1)
        AND ciphertext NOT IN ('','{}') AND messageId IN (
            SELECT messageId FROM encrypted_inbox WHERE account=:previous AND pending=2)
        AND EXISTS (SELECT 1 FROM encrypted_inbox AS old WHERE old.account=:previous
            AND old.messageId=encrypted_inbox.messageId AND old.conversation=encrypted_inbox.conversation
            AND old.ciphertext=encrypted_inbox.ciphertext AND old.pending=2)""")
    suspend fun mergeVerifiedReads(previous: String, account: String)

    @Query("""SELECT EXISTS(SELECT 1 FROM message_submissions AS old
        JOIN message_submissions AS target ON target.account=:account
        AND target.conversation=old.conversation AND target.clientId=old.clientId
        WHERE old.queueId=:id)""")
    suspend fun projectionConflict(account: String, id: String): Boolean

    @Transaction
    suspend fun upgradeLogin(previous: String, account: String) {
        require(previous.startsWith("login:") && account.startsWith("acct:") &&
            com.dino.message.corefeature.domain.session.wireUsername(previous) ==
                com.dino.message.corefeature.domain.session.wireUsername(account))
        // Preserve rowid ordering and the server operation ID. Conflicting or malformed
        // rows stay in their original partition. Never inherit a sync cursor.
        val prefix = "${previous.length}:$previous:"
        for (row in forOwner(previous)) {
            val dedupe = row.dedupeKey?.takeIf { it.startsWith(prefix) } ?: continue
            if (row.payloadType != "json_object" || !SocketRetryPolicy.requiresRetry(row.event)) continue
            val body = runCatching {
                kotlinx.serialization.json.Json.parseToJsonElement(checkNotNull(row.payloadBody)) as kotlinx.serialization.json.JsonObject
            }.getOrNull() ?: continue
            if (!SocketRetryPolicy.matchesOwner(body, previous) || projectionConflict(account, row.queueId)) continue
            val moved = if ("_local_owner" in body) kotlinx.serialization.json.JsonObject(
                body + ("_local_owner" to kotlinx.serialization.json.JsonPrimitive(account))
            ).toString() else body.toString()
            if (moveOperation(previous, account, row.queueId,
                    "${account.length}:$account:" + dedupe.removePrefix(prefix), moved) == 1) {
                moveProjection(previous, account, row.queueId)
            }
        }
        moveReplies(previous, account)
        mergeVerifiedReads(previous, account)
        moveInbox(previous, account)
    }

    // Observe independently of queue membership. A completed sync or story
    // save may be the only write made by a retiring login. Exclude conflicts
    // so the migration transaction cannot repeatedly wake itself.
    @Query("""SELECT EXISTS(SELECT 1 FROM story_reply_operations WHERE account=:previous)
        OR EXISTS(SELECT 1 FROM encrypted_inbox AS old
            LEFT JOIN encrypted_inbox AS target
              ON target.account=:account AND target.messageId=old.messageId
            WHERE old.account=:previous AND (target.messageId IS NULL OR
              (old.pending=2 AND target.pending IN (0,1) AND target.ciphertext NOT IN ('','{}')
               AND old.ciphertext=target.ciphertext AND old.conversation=target.conversation)))""")
    fun hasLateArrivals(previous: String, account: String): kotlinx.coroutines.flow.Flow<Boolean>

    @Query("""SELECT queueId FROM socket_outbound_queue WHERE ownerUsername=:account
        AND nextAttemptAtMs<9223372036854775807 ORDER BY rowid""")
    fun activeIds(account: String): kotlinx.coroutines.flow.Flow<List<String>>

    @Query("SELECT * FROM socket_outbound_queue WHERE ownerUsername=:account ORDER BY rowid")
    suspend fun forOwner(account: String): List<SocketOutboundQueueEntity>

    @Query("""INSERT OR IGNORE INTO message_submissions(queueId,clientId,account,conversation,created,failure)
        SELECT queueId,:client,ownerUsername,:conversation,createdAtMs,
               CASE WHEN nextAttemptAtMs=9223372036854775807 THEN 'rejected' ELSE NULL END
        FROM socket_outbound_queue WHERE queueId=:id AND ownerUsername=:account""")
    suspend fun recoverProjection(account: String, id: String, client: String, conversation: String)

    @Query("""SELECT q.* FROM socket_outbound_queue q LEFT JOIN message_submissions s ON q.queueId=s.queueId
        WHERE q.ownerUsername=:account AND q.event IN ('send_message','send_group_message',
            'delete_message','delete_message_for_me','delete_group_message','delete_group_message_for_me') AND s.queueId IS NULL""")
    suspend fun missingProjections(account: String): List<SocketOutboundQueueEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: SocketOutboundQueueEntity): Long

    @Query("DELETE FROM socket_outbound_queue WHERE queueId = :queueId")
    suspend fun deleteByQueueId(queueId: String)

    @Query(
        """
        UPDATE socket_outbound_queue
        SET attempts = :attempts, nextAttemptAtMs = :nextAttemptAtMs
        WHERE queueId = :queueId AND nextAttemptAtMs < 9223372036854775807
        """
    )
    suspend fun updateRetryState(
        queueId: String,
        attempts: Int,
        nextAttemptAtMs: Long,
    )

    @Query("DELETE FROM socket_outbound_queue")
    suspend fun clearAll()

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertArrivals(rows: List<EncryptedInboxEntity>)

    @Query("UPDATE encrypted_inbox SET ciphertext=:payload, projected=0 WHERE account=:account AND conversation=:conversation AND messageId=:id AND ciphertext='{}'")
    suspend fun fillReceiptRow(account: String, conversation: String, id: String, payload: String)

    @Query("""UPDATE encrypted_inbox SET conversation=:conversation, projected=0
        WHERE account=:account AND messageId=:id AND conversation='' AND ciphertext=''""")
    suspend fun scopeTombstone(account: String, id: String, conversation: String)

    @Query("SELECT messageId AS id, conversation FROM encrypted_inbox WHERE account=:account AND messageId IN (:ids)")
    suspend fun scopes(account: String, ids: List<String>): List<InboxScope>

    @Transaction
    suspend fun stage(rows: List<EncryptedInboxEntity>) {
        for ((account, batch) in rows.groupBy { it.account }) {
            val expected = batch.associate { it.messageId to it.conversation }
            require(batch.all { expected[it.messageId] == it.conversation })
            for (ids in expected.keys.chunked(100)) {
                check(scopes(account, ids).all { it.conversation.isEmpty() || it.conversation == expected[it.id] }) {
                    "Conflicting inbox conversation"
                }
            }
        }
        insertArrivals(rows)
        rows.forEach {
            fillReceiptRow(it.account, it.conversation, it.messageId, it.ciphertext)
            scopeTombstone(it.account, it.messageId, it.conversation)
        }
    }

    @Query("""INSERT OR IGNORE INTO encrypted_inbox(account,messageId,conversation,ciphertext,pending,projected)
        SELECT :account,messageId,:conversation,'{}',:state,1 FROM messages
        WHERE account=:account AND messageId IN (:ids) AND 'private:' || chatId = :conversation AND senderOrReceiver != :username""")
    suspend fun stagePrivateReceipts(account: String, conversation: String, ids: List<String>, state: Int, username: String)

    @Query("""INSERT OR IGNORE INTO encrypted_inbox(account,messageId,conversation,ciphertext,pending,projected)
        SELECT :account,messageId,:conversation,'{}',:state,1 FROM group_messages
        WHERE account=:account AND messageId IN (:ids) AND 'group:' || groupId = :conversation AND sender != :username""")
    suspend fun stageGroupReceipts(account: String, conversation: String, ids: List<String>, state: Int, username: String)

    @Query("SELECT messageId FROM encrypted_inbox WHERE account=:account AND conversation=:conversation AND messageId IN (:ids)")
    suspend fun storedIds(account: String, conversation: String, ids: List<String>): List<String>

    @Transaction
    suspend fun receipt(account: String, conversation: String, ids: List<String>, read: Boolean): List<String> {
        val state = if (read) 2 else 1
        val username = com.dino.message.corefeature.domain.session.wireUsername(account)
        if (conversation.startsWith("group:")) stageGroupReceipts(account, conversation, ids, state, username)
        else stagePrivateReceipts(account, conversation, ids, state, username)
        val stored = storedIds(account, conversation, ids)
        if (read && stored.isNotEmpty()) viewed(account, stored)
        return stored
    }

    @Query("SELECT * FROM encrypted_inbox WHERE account=:account AND pending>0 ORDER BY pending DESC, messageId DESC LIMIT 50")
    suspend fun pending(account: String): List<EncryptedInboxEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM encrypted_inbox WHERE account=:account AND pending>0)")
    fun hasPendingReceipts(account: String): kotlinx.coroutines.flow.Flow<Boolean>

    @Query("UPDATE encrypted_inbox SET pending=2 WHERE account=:account AND messageId IN (:ids) AND pending>=0")
    suspend fun viewed(account: String, ids: List<String>)

    @Query("UPDATE encrypted_inbox SET pending=:result WHERE account=:account AND messageId IN (:ids) AND pending=:expected")
    suspend fun confirm(account: String, ids: List<String>, expected: Int, result: Int)

    @Query("SELECT * FROM encrypted_inbox WHERE account=:account AND conversation=:conversation AND messageId>:after ORDER BY messageId LIMIT 100")
    suspend fun arrivals(account: String, conversation: String, after: String): List<EncryptedInboxEntity>

    @Query("SELECT messageId AS id, conversation, ciphertext FROM encrypted_inbox WHERE account=:account AND conversation=:conversation AND projected=0 AND messageId>:afterId ORDER BY messageId LIMIT 50")
    fun unprojected(account: String, conversation: String, afterId: String): kotlinx.coroutines.flow.Flow<List<EncryptedArrival>>

    @Query("UPDATE encrypted_inbox SET projected=1 WHERE account=:account AND messageId=:mid AND conversation=:conversation AND ciphertext=:payload")
    suspend fun projected(account: String, conversation: String, mid: String, payload: String)

    @Query("DELETE FROM message_sync_cursor WHERE account=:account AND cursor=:previous")
    suspend fun resetCursor(account: String, previous: String): Int

    @Query("SELECT cursor FROM message_sync_cursor WHERE account=:account")
    suspend fun cursor(account: String): String?

    @Upsert
    suspend fun advance(value: MessageSyncCursor)

    @Query("UPDATE encrypted_inbox SET ciphertext=:payload, projected=0 WHERE account=:account AND messageId=:mid AND ciphertext!=:payload AND ciphertext!=''")
    suspend fun refresh(account: String, mid: String, payload: String)

    @Query("UPDATE encrypted_inbox SET ciphertext='', projected=0, pending=-1 WHERE account=:account AND messageId IN (:ids)")
    suspend fun removeInbox(account: String, ids: List<String>)

    @Query("DELETE FROM messages WHERE account=:account AND messageId IN (:ids)")
    suspend fun removePrivateRows(account: String, ids: List<String>)

    @Query("DELETE FROM group_messages WHERE account=:account AND messageId IN (:ids)")
    suspend fun removeGroupRows(account: String, ids: List<String>)

    // A validated sync page proves that the current incarnation can access this
    // exact encrypted delivery. Never import an unverified cursor or plaintext.
    @Query("""UPDATE encrypted_inbox SET pending=2 WHERE account=:account AND pending IN (0,1)
        AND messageId IN (:ids) AND ciphertext NOT IN ('','{}') AND EXISTS (
            SELECT 1 FROM encrypted_inbox AS old WHERE old.account=:username
            AND old.messageId=encrypted_inbox.messageId AND old.conversation=encrypted_inbox.conversation
            AND old.ciphertext=encrypted_inbox.ciphertext AND old.pending=2)""")
    suspend fun recoverVerifiedReads(account: String, username: String, ids: List<String>)

    @Query("""DELETE FROM story_reply_operations WHERE account=:account AND story=:story AND operationId=:id""")
    suspend fun confirmStory(account: String, story: Long, id: String)

    @Transaction
    suspend fun commitPage(account: String, page: InboxPage): Boolean {
        if (cursor(account) != page.previous) return false
        if (page.removed.isNotEmpty()) {
            removeInbox(account, page.removed)
            removePrivateRows(account, page.removed)
            removeGroupRows(account, page.removed)
            // A revocation can precede both socket delivery and history import.
            // Retain the ID, then scope the deletion when its conversation arrives.
            insertArrivals(page.removed.map {
                EncryptedInboxEntity(account, it, "", "", pending = -1, projected = true)
            })
        }
        stage(page.arrivals.map { EncryptedInboxEntity(account, it.id, it.conversation, it.ciphertext) })
        page.arrivals.forEach { refresh(account, it.id, it.ciphertext) }
        if (page.alreadyDelivered.isNotEmpty()) confirm(account, page.alreadyDelivered, 1, 0)
        if (account.startsWith("acct:")) {
            val username = com.dino.message.corefeature.domain.session.wireUsername(account)
            if (page.incomingUnread.isNotEmpty()) recoverVerifiedReads(account, username, page.incomingUnread)
            page.acceptedStories.forEach { (story, id) -> confirmStory(account, story, id) }
        }
        if (page.alreadyRead.isNotEmpty()) {
            confirm(account, page.alreadyRead, 1, -1)
            confirm(account, page.alreadyRead, 2, -1)
            confirm(account, page.alreadyRead, 0, -1)
        }
        advance(MessageSyncCursor(account, page.cursor))
        return true
    }

    @Query("SELECT queueId, clientId, failure, created FROM message_submissions WHERE account=:account AND conversation=:conversation AND serverId IS NULL ORDER BY created")
    fun observe(account: String, conversation: String): kotlinx.coroutines.flow.Flow<List<PendingSubmission>>

    @Insert
    suspend fun record(row: SubmissionEntity)

    @Transaction
    suspend fun submit(item: SocketOutboundQueueEntity, row: SubmissionEntity?): Boolean {
        if (insert(item) < 0) return false
        if (row != null) record(row)
        return true
    }

    @Query("UPDATE message_submissions SET serverId=:mid, failure=NULL WHERE queueId=:id AND serverId IS NULL")
    suspend fun reconcile(id: String, mid: String)

    @Transaction
    suspend fun accept(account: String, id: String, mid: String) {
        if (owned(account, id) == 0) return
        reconcile(id, mid)
        deleteByQueueId(id)
    }

    @Query("UPDATE message_submissions SET failure=:reason WHERE queueId=:id AND serverId IS NULL")
    suspend fun setFailure(id: String, reason: String?)

    @Transaction
    suspend fun reject(account: String, id: String, reason: String) {
        if (owned(account, id) == 0) return
        setFailure(id, reason)
        updateRetryState(id, 0, Long.MAX_VALUE)
    }

    @Query("DELETE FROM message_submissions WHERE queueId=:id AND serverId IS NULL")
    suspend fun forget(id: String)

    @Query("SELECT COUNT(*) FROM socket_outbound_queue WHERE queueId=:id AND ownerUsername=:account")
    suspend fun owned(account: String, id: String): Int

    @Query("UPDATE socket_outbound_queue SET attempts=0, nextAttemptAtMs=0 WHERE ownerUsername=:account AND queueId=:id AND nextAttemptAtMs=9223372036854775807")
    suspend fun resumeRejected(account: String, id: String): Int

    @Transaction
    suspend fun resolve(account: String, id: String, cancel: Boolean): Boolean {
        if (owned(account, id) == 0) return false
        if (cancel) {
            forget(id)
            deleteByQueueId(id)
        } else {
            if (resumeRejected(account, id) != 1) return false
            setFailure(id, null)
        }
        return true
    }
}

data class InboxScope(val id: String, val conversation: String)
