package com.dino.message.corefeature.data.background

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dino.message.corefeature.data.socket.AppSocketManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.context.GlobalContext

/**
 * KEEP coalesces submissions until a worker observes an empty queue. Rotate the
 * unique name before its final check, so a commit racing Result.success() can
 * enqueue a successor. A new process also gets a fresh name. Old requests can
 * still run safely since they only wake the shared, persistence-locked gateway.
 */
internal object RecoveryWorkName {
    @Volatile var current = next()
        private set
    private fun next() = "message-recovery-" + java.util.UUID.randomUUID()
    fun rotate() { current = next() }
}

/** Room owns the work. WorkManager only supplies a network-constrained execution window. */
class MessageRecoveryWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        val gateway = GlobalContext.get().get<AppSocketManager>()
        val replies = GlobalContext.get().get<com.dino.message.threadfeature.data.remote.ThreadApiService>()
        val graph = GlobalContext.get()
        if (recoverMessages(gateway, recoverReplies = replies::recoverSavedReplies, prepareKeys = { queued ->
                val session = graph.get<com.dino.message.corefeature.data.spref.SPrefManager>()
                val owner = session.messagingAccount()
                if (owner != null && !session.canSendEncryptedMessages() &&
                    (queued || graph.get<com.dino.message.corefeature.data.socket.StoryReplyJournal>()
                        .pendingRecovery(owner, System.currentTimeMillis()))) {
                    graph.get<com.dino.message.corefeature.presentation.navigation.StoredAccountKeyRecovery>()
                        .verifyForRecovery()
                }
            })) Result.success() else Result.retry()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // A transient startup or storage exception must not permanently fail unique work.
        Result.retry()
    }
}

/** Cancelling this execution window must never cancel the application-owned queue. */
internal suspend fun recoverMessages(
    gateway: AppSocketManager,
    timeoutMs: Long = 45_000,
    recoverReplies: suspend () -> Boolean = { true },
    prepareKeys: suspend (Boolean) -> Unit = {},
    beforeFinalCheck: suspend () -> Unit = {},
): Boolean =
    withTimeoutOrNull(timeoutMs) {
        val identity = gateway.recoveryIdentity()
        if (!gateway.prepareRecovery()) return@withTimeoutOrNull false
        currentCoroutineContext().ensureActive()
        if (identity !== gateway.recoveryIdentity()) return@withTimeoutOrNull false
        prepareKeys(gateway.queuedOutboundCount.value != 0)
        if (identity !== gateway.recoveryIdentity()) return@withTimeoutOrNull false
        RecoveryWorkName.rotate()
        // HTTP retries and socket ACKs share a deadline, never a serial wait.
        val replies = async {
            if (identity !== gateway.recoveryIdentity()) return@async false
            try {
                recoverReplies()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
        }
        val drained = if (gateway.queuedOutboundCount.value != 0) {
            if (identity !== gateway.recoveryIdentity() || !gateway.connect()) false
            else {
                gateway.queuedOutboundCount.first { it == 0 }
                true
            }
        } else true
        if (!replies.await() || !drained || identity !== gateway.recoveryIdentity()) return@withTimeoutOrNull false
        beforeFinalCheck()
        // Serialize with inserts that chose the old name before the rotation.
        gateway.prepareRecovery() && identity === gateway.recoveryIdentity() &&
            gateway.queuedOutboundCount.value == 0
    } ?: false
