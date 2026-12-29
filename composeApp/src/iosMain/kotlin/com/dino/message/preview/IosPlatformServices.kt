package com.dino.message.preview

import com.dino.message.corefeature.data.spref.SecureKeyValueStore
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.crashfeature.data.local.CrashLogDao
import com.dino.message.crashfeature.data.local.CrashLogEntity
import com.dino.message.crashfeature.data.remote.dto.CrashLogUploadRequest
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import platform.Foundation.NSDate
import platform.Foundation.NSUUID
import platform.Foundation.timeIntervalSince1970
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

internal class IosNotificationRegistration(
    private val http: HttpClient,
    store: SecureKeyValueStore,
) {
    private val installationId = store.getString("ios_apns_installation") ?: NSUUID().UUIDString.also {
        store.putString("ios_apns_installation", it)
    }
    private val path = "api/notifications/apns/$installationId"
    private val updates = Mutex()
    var deviceToken: String? = null
    var environment = "sandbox"

    suspend fun report(session: NativeShellSession, account: String, id: String, stage: String) {
        if (account != session.currentAccount || id.toLongOrNull() == null) return
        bestEffort {
            val access = session.featureAccessToken(account)
            if (access.isNotBlank()) http.post("$path/events/$id/$stage") { bearerAuth(access) }
        }
    }

    suspend fun sync(session: NativeShellSession) = updates.withLock {
        val token = deviceToken ?: return@withLock
        val account = session.currentAccount ?: return@withLock
        val access = session.featureAccessToken(account).ifBlank { return@withLock }
        bestEffort {
            suspend fun send(bearer: String) = http.put(path) {
                bearerAuth(bearer)
                contentType(ContentType.Application.Json)
                setBody(DeviceToken(token, environment))
            }
            val response = send(access)
            if (response.status.value == 401 && session.currentAccount == account) {
                val refreshed = session.renewFeatureAccessToken(access, account)
                if (refreshed.isNotBlank() && session.currentAccount == account) send(refreshed)
            }
        }
    }

    suspend fun revoke(access: String, refresh: String?) = bestEffort {
        updates.withLock {
            suspend fun deleteRegistration(bearer: String) = http.delete(path) { bearerAuth(bearer) }
            if (deleteRegistration(access).status.value == 401 && refresh != null) {
                val response = http.post("api/auth/refresh") { bearerAuth(refresh) }
                if (response.status.isSuccess()) {
                    deleteRegistration(response.body<AccessToken>().value)
                }
            }
        }
    }

    private suspend fun bestEffort(request: suspend () -> Unit) {
        try {
            withTimeoutOrNull(3_000) { request() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Registration is refreshed on the next foreground activation.
        }
    }

    @Serializable
    private data class DeviceToken(val deviceToken: String, val environment: String)

    @Serializable
    private data class AccessToken(@SerialName("access_token") val value: String)
}

internal data class IosNotificationDestination(val account: String?, val route: AppRoute) {
    companion object {
        fun parse(account: String, kind: String, sender: String?, groupId: Int): IosNotificationDestination? {
            if (account.isBlank() || account.length > 80) return null
            val route = when (kind) {
                "activity", "announcement" -> AppRoute.ActivityNotification
                "private" -> {
                    if (sender == null || !sender.matches(Regex("[A-Za-z0-9._-]{1,80}"))) return null
                    AppRoute.Chat(sender)
                }
                "group" -> {
                    if (groupId <= 0) return null
                    AppRoute.GroupChat(groupId)
                }
                else -> return null
            }
            return IosNotificationDestination(account, route)
        }
    }
}

@OptIn(ExperimentalTime::class)
internal class IosCrashQueue(
    private val queue: CrashLogDao,
    private val upload: suspend (CrashLogUploadRequest) -> Boolean,
) {
    private val drainLock = Mutex()

    suspend fun record(eventId: String, timestamp: Double, version: String, osVersion: String, signal: Int) {
        val occurred = (timestamp * 1000).toLong()
        val created = (NSDate().timeIntervalSince1970 * 1000).toLong()
        queue.insert(CrashLogEntity(
            eventId = eventId,
            appVersion = version,
            appVersionCode = 0,
            threadName = "unknown",
            exceptionType = "MetricKitCrash",
            exceptionMessage = null,
            stackTrace = "MetricKit crash diagnostic, signal $signal",
            occurredAtEpochMillis = occurred,
            createdAtEpochMillis = created,
            deviceModel = "iOS",
            deviceManufacturer = "Apple",
            osVersion = osVersion,
            sdkInt = 0,
            buildType = "ios",
            username = null,
        ))
    }

    suspend fun retry(): Boolean = drainLock.withLock {
        for (report in queue.getOldestPending(10)) {
            val accepted = upload(CrashLogUploadRequest(
                eventId = report.eventId,
                appVersion = report.appVersion,
                appVersionCode = report.appVersionCode,
                threadName = report.threadName,
                exceptionType = report.exceptionType,
                stackTrace = report.stackTrace,
                occurredAtIsoUtc = Instant.fromEpochMilliseconds(report.occurredAtEpochMillis).toString(),
                deviceModel = report.deviceModel,
                deviceManufacturer = report.deviceManufacturer,
                osVersion = report.osVersion,
                sdkInt = report.sdkInt,
                buildType = report.buildType,
            ))
            if (!accepted) {
                queue.markFailed(listOf(report.id), "upload_failed")
                return@withLock false
            }
            queue.deleteByIds(listOf(report.id))
        }
        true
    }
}
