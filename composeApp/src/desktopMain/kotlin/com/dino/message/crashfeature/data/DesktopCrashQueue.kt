package com.dino.message.crashfeature.data

import com.dino.message.crashfeature.data.local.CrashLogDao
import com.dino.message.crashfeature.data.local.CrashLogEntity
import com.dino.message.crashfeature.data.remote.dto.CrashLogUploadRequest
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal class DesktopCrashQueue(
    private val queue: CrashLogDao,
    private val upload: suspend (CrashLogUploadRequest) -> Boolean,
    private val lockFile: Path,
) {
    fun record(thread: Thread, exception: Throwable) {
        val now = System.currentTimeMillis()
        val type = exception.javaClass.name.take(200)
        val report = CrashLogEntity(
            eventId = UUID.randomUUID().toString(),
            appVersion = "desktop",
            appVersionCode = 0,
            threadName = if (thread.name == "main") "main" else "worker",
            exceptionType = type,
            exceptionMessage = null,
            stackTrace = exception.stackTrace.take(30).joinToString("\n") { frame ->
                "${frame.className}.${frame.methodName}:${frame.lineNumber}"
            }.ifBlank { type }.take(12_000),
            occurredAtEpochMillis = now,
            createdAtEpochMillis = now,
            deviceModel = "desktop",
            deviceManufacturer = "unknown",
            osVersion = System.getProperty("os.name", "unknown").take(100),
            sdkInt = 0,
            buildType = "desktop",
            username = null,
        )
        runCatching {
            runBlocking { withTimeoutOrNull(1_500) { queue.insert(report) } }
        }
    }

    suspend fun retryBatch() = withContext(Dispatchers.IO) {
        FileChannel.open(lockFile, CREATE, WRITE).use { channel ->
            val lock = try {
                channel.tryLock()
            } catch (_: OverlappingFileLockException) {
                null
            }
            lock?.use { uploadPendingReports() }
        }
    }

    private suspend fun uploadPendingReports() {
        for (report in queue.getOldestPending(10)) {
            val accepted = upload(
                CrashLogUploadRequest(
                    eventId = report.eventId,
                    appVersion = report.appVersion,
                    appVersionCode = report.appVersionCode,
                    threadName = report.threadName,
                    exceptionType = report.exceptionType,
                    stackTrace = report.stackTrace,
                    occurredAtIsoUtc = Instant.ofEpochMilli(report.occurredAtEpochMillis).toString(),
                    deviceModel = report.deviceModel,
                    deviceManufacturer = report.deviceManufacturer,
                    osVersion = report.osVersion,
                    sdkInt = report.sdkInt,
                    buildType = report.buildType,
                ),
            )
            if (!accepted) {
                queue.markFailed(listOf(report.id), "upload_failed")
                return
            }
            queue.deleteByIds(listOf(report.id))
        }
    }
}
