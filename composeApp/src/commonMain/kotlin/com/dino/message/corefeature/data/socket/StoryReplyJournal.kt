package com.dino.message.corefeature.data.socket

import com.dino.message.corefeature.data.remote.util.CommonUuid
import com.dino.message.corefeature.domain.crypto.MessageCrypto
import com.dino.message.corefeature.domain.session.AuthSessionStore
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class SealedStoryReply(val operationId: String, val ciphertext: String, val wrappedKey: String)

data class PendingStoryReply(
    val story: Long, val operationId: String, val ciphertext: String, val wrappedKey: String, val publicKey: String,
)

private val automaticReplyId = Regex("v2-([0-9]{13})-[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}")
private const val REPLY_WINDOW_MS = 86_400_000L

enum class ReplyStatus { UNCONFIRMED, REJECTED, MANUAL, SAVED }

data class SavedReply(val operationId: String, val story: Long, val paused: Boolean) {
    fun status(now: Long): ReplyStatus {
        val created = automaticReplyId.matchEntire(operationId)?.groupValues?.get(1)?.toLongOrNull()
            ?: return ReplyStatus.UNCONFIRMED
        return when {
            paused -> ReplyStatus.REJECTED
            created !in (now - REPLY_WINDOW_MS)..now -> ReplyStatus.MANUAL
            else -> ReplyStatus.SAVED
        }
    }
}

interface StoryReplyClaims {
    /** Null when another process owns this stripe. Never wait on network work. */
    suspend fun <T> claim(key: String, action: suspend () -> T): T?
}

interface StoryReplyStore {
    val replyClaims: StoryReplyClaims? get() = null
    fun savedReplies(account: String, after: String = ""): kotlinx.coroutines.flow.Flow<List<SavedReply>>
    suspend fun recoveryIds(account: String, after: String, end: String): List<String>
    suspend fun pauseReply(account: String, id: String)
    suspend fun findReply(account: String, key: String?, id: String, manual: Boolean): PendingStoryReply?
    suspend fun replayable(account: String, publicKey: String?, after: String): List<PendingStoryReply>
    suspend fun unfinished(account: String, story: Long, publicKey: String): List<SealedStoryReply>
    suspend fun remember(account: String, story: Long, publicKey: String, reply: SealedStoryReply)
    suspend fun finishReply(account: String, operationId: String)
}

/** Reuse the ID only for an unresolved retry of the same body, story and sender key. */
class StoryReplyJournal(
    private val store: StoryReplyStore,
    private val crypto: MessageCrypto,
    private val previousDraftKey: (suspend (String, String) -> String?)? = null,
) {
    private companion object {
        // Foreground, worker and renewed feature graphs may each open a Room handle.
        // Local exclusion also protects stores without a platform process lock.
        val lock = Mutex()
        val active = mutableSetOf<Pair<String, String>>()
        val admission = Array(32) { Mutex() }
    }
    private val recovering = Mutex()

    fun saved(account: String, after: String) = store.savedReplies(account, after)
    fun isDurable(id: String) = automaticReplyId.matches(id)
    fun automaticAt(id: String, now: Long): Boolean {
        val created = automaticReplyId.matchEntire(id)?.groupValues?.get(1)?.toLongOrNull() ?: return false
        return created in (now - REPLY_WINDOW_MS)..now
    }

    suspend fun pendingRecovery(account: String, now: Long): Boolean {
        var after = "v2-${now - REPLY_WINDOW_MS}-"
        while (true) {
            val ids = store.recoveryIds(account, after, "v2-${now + 1}-")
            if (ids.isEmpty()) return false
            if (ids.any(::isDurable)) return true
            after = ids.last()
        }
    }

    suspend fun pause(account: String, id: String) = store.pauseReply(account, id)

    private suspend fun <T> claimed(account: String, id: String, action: suspend () -> T): T? {
        if (!lock.withLock { active.add(account to id) }) return null
        try {
            val claims = store.replyClaims ?: return action()
            return claims.claim("operation:$id", action)
        } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                lock.withLock { active.remove(account to id) }
            }
        }
    }

    // Claim before reading. A stale page cannot resend a cancelled or completed operation.
    suspend fun <T> attempt(
        session: AuthSessionStore, account: String, id: String, manual: Boolean,
        send: suspend (Long, String, String) -> T,
    ): T? {
        val login = session.loginIdentity()
        val publicKey = session.getPublicKey() ?: return null
        val privateKey = session.getPrivateKey() ?: return null
        fun current() = login === session.loginIdentity() && account == session.messagingAccount() &&
            publicKey == session.getPublicKey() && privateKey == session.getPrivateKey() &&
            session.canSendEncryptedMessages()
        if (id.startsWith("v2-") && !isDurable(id)) return null
        if (!current()) return null
        return claimed(account, id) {
            val archived = previousDraftKey != null && account.startsWith("acct:") && isDurable(id)
            val row = store.findReply(account, publicKey.takeUnless { archived }, id, manual) ?: return@claimed null
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (!current()) return@claimed null
            val openingKey = if (row.publicKey == publicKey) privateKey
                else if (archived) previousDraftKey?.invoke(account, row.publicKey) ?: return@claimed null
                else return@claimed null
            if (!current()) return@claimed null
            val text = crypto.decryptMessage(row.ciphertext, row.wrappedKey, crypto.decodePrivateKey(openingKey))
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (!current() || text.isNullOrBlank()) return@claimed null
            // Decryption and archive access may have suspended while another
            // database connection deleted, confirmed or paused the operation.
            if (store.findReply(account, row.publicKey, id, manual) != row) return@claimed null
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (!current()) return@claimed null
            send(row.story, text, id)
        }
    }

    suspend fun cancel(account: String, id: String): Boolean = claimed(account, id) {
        store.finishReply(account, id)
        true
    } ?: false

    suspend fun begin(
        session: AuthSessionStore, account: String, story: Long, text: String, durableAt: Long? = null,
        expectedLogin: Any = session.loginIdentity(), expectedPartition: String? = session.messagingAccount(),
    ): String {
        val identity = expectedLogin
        val partition = checkNotNull(expectedPartition)
        val publicKey = checkNotNull(session.getPublicKey()?.takeIf(String::isNotBlank))
        val privateKey = checkNotNull(session.getPrivateKey()?.takeIf(String::isNotBlank))
        fun checkOwner() = check(session.messagingAccount() == partition && session.loginIdentity() === identity && session.getUsername() == account &&
            session.getPublicKey() == publicKey && session.getPrivateKey() == privateKey &&
            session.canSendEncryptedMessages())
        val stripe = (partition.hashCode() xor story.hashCode()) and (admission.size - 1)
        suspend fun admit(): String {
            checkOwner()
            val key = crypto.decodePrivateKey(privateKey)
            val body = text.trim()
            require(body.isNotBlank())
            for (row in store.unfinished(partition, story, publicKey)) {
                if (crypto.decryptMessage(row.ciphertext, row.wrappedKey, key) == body) {
                    checkOwner()
                    check(!row.operationId.startsWith("v2-") || isDurable(row.operationId))
                    return row.operationId
                }
            }
            val sealed = crypto.encryptMessage(body, crypto.decodePublicKey(publicKey))
            check(crypto.decryptMessage(sealed.encryptedMessage, sealed.encryptedKey, key) == body)
            checkOwner()
            // Old UUID-only operations may have reached a non-idempotent server.
            // Never replay them automatically, even after upgrading the server.
            val id = (durableAt?.takeIf { partition.startsWith("acct:") }?.let { "v2-$it-" } ?: "") + CommonUuid.randomUuidString()
            store.remember(partition, story, publicKey, SealedStoryReply(id, sealed.encryptedMessage, sealed.encryptedKey))
            checkOwner()
            return id
        }
        return admission[stripe].withLock {
            val claims = store.replyClaims ?: return@withLock admit()
            checkNotNull(claims.claim("admit:$partition:$story", ::admit)) { "Reply admission busy" }
        }
    }

    suspend fun recover(
        session: AuthSessionStore,
        now: Long,
        send: suspend (story: Long, body: String, operationId: String) -> Boolean,
    ) {
        val login = session.loginIdentity()
        val account = session.messagingAccount()?.takeIf { it.startsWith("acct:") } ?: return
        val publicKey = session.getPublicKey() ?: return
        val privateKey = session.getPrivateKey() ?: return
        fun current() = login === session.loginIdentity() && account == session.messagingAccount() &&
            publicKey == session.getPublicKey() && privateKey == session.getPrivateKey() &&
            session.canSendEncryptedMessages()
        if (!current() || !recovering.tryLock()) return
        try {
            // Bound each query and skip damaged rows without starving later work.
            var after = "v2-${now - REPLY_WINDOW_MS}-"
            while (current()) {
                val rows = store.replayable(account, publicKey.takeIf { previousDraftKey == null }, after)
                if (rows.isEmpty()) return
                for (row in rows) {
                    if (!current()) return
                    after = row.operationId
                    // Older drafts stay sealed for manual recovery. Never silently purge them.
                    if (!automaticAt(after, now)) continue
                    try {
                        attempt(session, account, row.operationId, manual = false) { story, text, id ->
                            if (current() && send(story, text, id) && current()) accepted(account, id)
                        }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // A damaged record or an unavailable key must not starve the next row.
                        continue
                    }
                }
            }
        } finally {
            recovering.unlock()
        }
    }

    suspend fun accepted(account: String, id: String) = store.finishReply(account, id)
}
