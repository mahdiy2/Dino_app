package com.dino.message

import android.content.Context
import androidx.work.*
import com.dino.message.chatfeature.data.notification.InAppNotificationManager
import com.dino.message.corefeature.domain.crypto.MessageCrypto
import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.koin.core.context.GlobalContext

class DinoMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) = PushRegistration.schedule(this)

    override fun onMessageReceived(message: RemoteMessage) {
        val di = GlobalContext.get()
        val session = di.get<AuthSessionStore>()
        val data = message.data
        if (session.getUsername() != data["account"] || session.messagingAccount() == null) return
        val login = session.loginIdentity()
        PushReceipt.record(this, data["delivery_id"], "received")
        val preview = runCatching {
            val cipher = data["ciphertext"] ?: return@runCatching null
            val key = data["wrapped"] ?: return@runCatching null
            val privateKey = session.getPrivateKey() ?: return@runCatching null
            val crypto = di.get<MessageCrypto>()
            runBlocking {
                crypto.decryptMessage(cipher, key, crypto.decodePrivateKey(privateKey))
            }.take(160)
        }.getOrNull()
        if (session.loginIdentity() === login) di.get<InAppNotificationManager>().push(data, preview)
    }
}

class PushRegistration(context: Context, params: WorkerParameters) : Worker(context, params) {
    companion object {
        fun revoke(context: Context, accessToken: String) {
            if (FirebaseApp.getApps(context).isEmpty()) return
            WorkManager.getInstance(context).cancelUniqueWork("android-push")
            val prefs = context.getSharedPreferences("android-push", Context.MODE_PRIVATE)
            val id = prefs.getString("installation", null) ?: return
            prefs.edit().remove("installation").apply()
            FirebaseMessaging.getInstance().deleteToken()
            kotlin.concurrent.thread(name = "push-revocation") {
                runCatching {
                    val connection = URL(BuildConfig.BASE_URL.trimEnd('/') + "/api/notifications/fcm/" + id)
                        .openConnection() as HttpURLConnection
                    try {
                        connection.instanceFollowRedirects = false
                        connection.requestMethod = "DELETE"
                        connection.connectTimeout = 5000
                        connection.readTimeout = 5000
                        connection.setRequestProperty("Authorization", "Bearer " + accessToken.removePrefix("Bearer ").trim())
                        connection.responseCode
                    } finally { connection.disconnect() }
                }
            }
        }

        fun schedule(context: Context) {
            if (FirebaseApp.getApps(context).isEmpty()) return
            val request = OneTimeWorkRequestBuilder<PushRegistration>().setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            ).build()
            WorkManager.getInstance(context).enqueueUniqueWork("android-push", ExistingWorkPolicy.REPLACE, request)
        }
    }

    override fun doWork(): Result {
        val session = GlobalContext.get().get<AuthSessionStore>()
        val auth = session.getToken().removePrefix("Bearer ").trim()
        if (auth.isEmpty() || session.messagingAccount() == null) return Result.success()
        return try {
            val prefs = applicationContext.getSharedPreferences("android-push", Context.MODE_PRIVATE)
            val id = prefs.getString("installation", null) ?: UUID.randomUUID().toString().also {
                check(prefs.edit().putString("installation", it).commit())
            }
            val token = Tasks.await(FirebaseMessaging.getInstance().token, 25, TimeUnit.SECONDS)
            if (isStopped || auth != session.getToken().removePrefix("Bearer ").trim()) return Result.success()
            val connection = URL(BuildConfig.BASE_URL.trimEnd('/') + "/api/notifications/fcm/" + id)
                .openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.requestMethod = "PUT"
                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                connection.setRequestProperty("Authorization", "Bearer $auth")
                connection.setRequestProperty("Content-Type", "application/json")
                connection.doOutput = true
                connection.outputStream.use { it.write(JSONObject().put("deviceToken", token).toString().toByteArray()) }
                when (connection.responseCode) {
                    in 200..299 -> Result.success()
                    400, 403, 404 -> Result.failure()
                    else -> Result.retry()
                }
            } finally { connection.disconnect() }
        } catch (_: Exception) {
            if (runAttemptCount >= 10) Result.failure() else Result.retry()
        }
    }
}

/** Best-effort receipts. No message content or credentials in persisted work. */
class PushReceipt(context: Context, params: WorkerParameters) : Worker(context, params) {
    companion object {
        fun record(context: Context, delivery: String?, stage: String) {
            val id = delivery?.toLongOrNull() ?: return
            val installation = context.getSharedPreferences("android-push", Context.MODE_PRIVATE)
                .getString("installation", null) ?: return
            val request = OneTimeWorkRequestBuilder<PushReceipt>()
                .setInputData(workDataOf("path" to "$installation/events/$id/$stage"))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueue(request)
        }
    }

    override fun doWork(): Result {
        val auth = GlobalContext.get().get<AuthSessionStore>().getToken().removePrefix("Bearer ").trim()
        if (auth.isBlank()) return Result.success()
        val path = inputData.getString("path") ?: return Result.failure()
        return try {
            val connection = URL(BuildConfig.BASE_URL.trimEnd('/') + "/api/notifications/fcm/" + path)
                .openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.requestMethod = "POST"
                connection.connectTimeout = 5000
                connection.readTimeout = 5000
                connection.setRequestProperty("Authorization", "Bearer $auth")
                if (connection.responseCode >= 500 && runAttemptCount < 3) Result.retry() else Result.success()
            } finally { connection.disconnect() }
        } catch (_: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}
