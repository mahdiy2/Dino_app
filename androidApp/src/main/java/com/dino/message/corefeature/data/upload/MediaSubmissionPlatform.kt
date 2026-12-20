package com.dino.message.corefeature.data.upload

import android.content.Context
import androidx.work.await
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

interface MediaSubmissionWorkScheduler {
    suspend fun schedule(id: String, replace: Boolean)
    fun cancel(id: String)
}

class WorkManagerMediaSubmissionScheduler(context: Context) : MediaSubmissionWorkScheduler {
    private val work = WorkManager.getInstance(context)

    override suspend fun schedule(id: String, replace: Boolean) {
        val request = OneTimeWorkRequestBuilder<MediaSubmissionWorker>()
            .setInputData(workDataOf("operation_id" to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        work.enqueueUniqueWork(
            "media-submission:$id",
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request,
        ).await()
    }

    override fun cancel(id: String) {
        work.cancelUniqueWork("media-submission:$id")
    }
}

fun interface UploadedAttachmentTransport {
    suspend fun enqueue(owner: String, sessionId: String, event: String, payload: String, dedupeKey: String): Boolean
}
