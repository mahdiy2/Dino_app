package com.dino.message.preview

import com.dino.message.chatfeature.data.repository.RoomChatMessageStore
import com.dino.message.chatfeature.domain.audio.MessageSoundPlayer
import com.dino.message.chatfeature.domain.util.MessageDeduplicationStore
import com.dino.message.chatfeature.presentation.component.IosAudioRecorder
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.corefeature.data.db.MessageDatabase
import com.dino.message.corefeature.domain.notification.AppNotificationController
import com.dino.message.corefeature.presentation.navigation.MobileConversationServices
import com.dino.message.groupfeature.data.repository.RoomGroupMessageStore
import kotlinx.cinterop.ExperimentalForeignApi
import org.jetbrains.compose.resources.ExperimentalResourceApi
import platform.AVFAudio.AVAudioPlayer
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNUserNotificationCenter

@OptIn(ExperimentalForeignApi::class)
internal fun iosConversationServices(database: MessageDatabase, account: String, partition: String, current: () -> Boolean): MobileConversationServices {
    val accountId = partition.substringBeforeLast(':').encodeToByteArray().toHexString()
    // Use the runtime database so history receipts and tombstones share its transaction.
    val privateMessages = database.messageDao()
    val groupMessages = database.groupMessageDao()
    val dedupeKey = "mobile.conversation.seen.$accountId"
    val defaults = NSUserDefaults.standardUserDefaults
    val sounds = IosMessageSounds()
    val notifications = IosConversationNotifications(account) { defaults.removeObjectForKey(dedupeKey) }
    return MobileConversationServices(
        privateMessages = RoomChatMessageStore(privateMessages, partition, current),
        groupMessages = RoomGroupMessageStore(groupMessages, partition, current),
        notifications = notifications,
        recorderFactory = ::IosAudioRecorder,
        sounds = sounds,
        deduplication = object : MessageDeduplicationStore {
            override fun loadSeenIds() = defaults.stringArrayForKey(dedupeKey).orEmpty().filterIsInstance<String>().toSet()
            override fun saveSeenIds(seenIds: Set<String>) = defaults.setObject(seenIds.toList(), dedupeKey)
        },
        clear = {
            notifications.clearAll()
            notifications.clearPrivateMessageDedupe()
            database.socketOutboundQueueDao().clearConversationCache(partition)
        },
        close = {
            sounds.close()
        },
    )
}

private class IosConversationNotifications(
    private val account: String,
    private val clearDedupe: () -> Unit,
) : AppNotificationController {
    private val center = UNUserNotificationCenter.currentNotificationCenter()

    override fun clearPrivateChat(username: String) = clear { it["kind"] == "private" && it["sender"] == username }
    override fun clearGroupChat(groupId: Int) = clear {
        it["kind"] == "group" && it["groupId"].toString().toIntOrNull() == groupId
    }
    override fun clearAll() = clear { true }
    override fun clearPrivateMessageDedupe() = clearDedupe()
    override fun disconnectInAppNotifications() = Unit

    private fun clear(matches: (Map<*, *>) -> Boolean) {
        center.getDeliveredNotificationsWithCompletionHandler { delivered ->
            val ids = delivered.orEmpty().filterIsInstance<UNNotification>().mapNotNull { notification ->
                val request = notification.request
                val destination = request.content.userInfo["destination"] as? Map<*, *> ?: return@mapNotNull null
                request.identifier.takeIf { destination["account"] == account && matches(destination) }
            }
            if (ids.isNotEmpty()) center.removeDeliveredNotificationsWithIdentifiers(ids)
        }
    }
}

@OptIn(ExperimentalForeignApi::class, ExperimentalResourceApi::class)
private class IosMessageSounds : MessageSoundPlayer {
    private var player: AVAudioPlayer? = null

    override fun playSent() = play("sent_message.m4a")
    override fun playReceived() = play("received_message.m4a")

    private fun play(file: String) {
        close()
        val url = NSURL.URLWithString(Res.getUri("files/$file")) ?: return
        player = runCatching { AVAudioPlayer(url, null) }.getOrNull()
        player?.play()
    }

    fun close() {
        player?.stop()
        player = null
    }
}
