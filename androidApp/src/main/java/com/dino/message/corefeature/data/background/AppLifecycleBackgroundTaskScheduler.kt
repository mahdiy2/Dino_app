package com.dino.message.corefeature.data.background

import android.content.Context
import androidx.work.await
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.dino.message.corefeature.domain.background.BackgroundTask
import com.dino.message.corefeature.domain.background.BackgroundTaskHandler
import com.dino.message.corefeature.domain.background.BackgroundTaskRegistry
import com.dino.message.corefeature.domain.background.BackgroundTaskScheduler
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive

class AppLifecycleBackgroundTaskScheduler(
    private val enqueueCrashRetry: () -> Unit,
    private val enqueueMessageRetry: suspend () -> Unit = {},
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : BackgroundTaskScheduler, BackgroundTaskRegistry {

    constructor(context: Context) : this(enqueueCrashRetry = {
        val request = OneTimeWorkRequestBuilder<CrashLogRetryWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("crash-log-retry", ExistingWorkPolicy.KEEP, request)
    }, enqueueMessageRetry = {
        val request = OneTimeWorkRequestBuilder<MessageRecoveryWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(15, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(RecoveryWorkName.current, ExistingWorkPolicy.KEEP, request).await()
    })

    private val requests = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)

    init {
        scope.launch {
            for (request in requests) {
                var delayMs = 1_000L
                while (true) {
                    try {
                        enqueueMessageRetry()
                        break
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    } catch (_: Exception) {
                        // A failed enqueue leaves Room authoritative. Retry without blocking foreground work.
                    }
                    kotlinx.coroutines.delay(kotlin.random.Random.nextLong(delayMs / 2, delayMs + 1))
                    delayMs = (delayMs * 2).coerceAtMost(60_000L)
                }
            }
        }
    }

    private val handlers = ConcurrentHashMap<BackgroundTask, BackgroundTaskHandler>()

    override fun register(task: BackgroundTask, handler: BackgroundTaskHandler) {
        handlers[task] = handler
    }

    override fun schedule(task: BackgroundTask) {
        if (task == BackgroundTask.CRASH_LOG_RETRY) {
            enqueueCrashRetry()
            return
        }
        if (task == BackgroundTask.SOCKET_OUTBOUND_RETRY) requests.trySend(Unit)
        val handler = handlers[task] ?: return
        scope.launch {
            handler.run()
        }
    }
}
