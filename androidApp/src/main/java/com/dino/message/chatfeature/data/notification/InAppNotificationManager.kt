package com.dino.message.chatfeature.data.notification

import com.dino.message.corefeature.data.socket.AppSocketManager
import com.dino.message.corefeature.domain.logging.AppLogger
import com.dino.message.corefeature.domain.notification.NotificationDedupeSnapshotStore
import com.dino.message.corefeature.domain.notification.NotificationPayload
import com.dino.message.corefeature.domain.notification.NotificationSocketConnection
import com.dino.message.corefeature.domain.socket.RealtimeSocketEvents
import com.dino.message.corefeature.domain.system.AppClock
import org.json.JSONObject
import com.dino.message.R

class InAppNotificationManager constructor(
    private val session: com.dino.message.corefeature.domain.session.AuthSessionStore,
    private val appSocketManager: AppSocketManager,
    private val notificationHelper: NotificationHelper,
    private val dedupeSnapshotStore: NotificationDedupeSnapshotStore,
    private val appClock: AppClock,
    private val appLogger: AppLogger,
) : NotificationSocketConnection {
    companion object {
        private const val TAG = "InAppNotifManager"
        private const val LISTENER_OWNER = "InAppNotificationManager"
        private const val PRIVATE_NOTIFICATION_CHANNEL = "private"
        private const val PRIVATE_DEDUPE_TTL_MS = 30 * 60 * 1000L
        private const val PRIVATE_DEDUPE_MAX_ENTRIES = 4_000
    }

    private val messageDeduper = MessageNotificationDeduper(
        ttlMs = PRIVATE_DEDUPE_TTL_MS,
        maxEntries = PRIVATE_DEDUPE_MAX_ENTRIES,
        snapshotLoader = dedupeSnapshotStore::loadPrivateMessageSnapshot,
        snapshotSaver = dedupeSnapshotStore::savePrivateMessageSnapshot,
    )

    override fun connect(token: String) {
        val cleanToken = token.removePrefix("Bearer ").trim()
        if (cleanToken.isBlank()) {
            appLogger.warning(TAG, "Token is blank, cannot connect")
            return
        }
        val partition = session.messagingAccount() ?: return
        registerListeners(partition)
        com.dino.message.PushRegistration.schedule(notificationHelper.context)
        appSocketManager.connect()
    }

    override fun disconnect() {
        appSocketManager.disconnect(clearListeners = false)
    }

    fun endSession() {
        appSocketManager.disconnect(clearListeners = true)
    }

    fun clearPrivateMessageNotificationDedupe() {
        messageDeduper.clear()
    }

    private fun registerListeners(partition: String) {
        val login = session.loginIdentity()
        fun current() = session.loginIdentity() === login && session.messagingAccount() == partition
        appSocketManager.registerListener(LISTENER_OWNER, RealtimeSocketEvents.CONNECT) {
            appLogger.debug(TAG, "Socket connected for notifications")
        }

        appSocketManager.registerListener(LISTENER_OWNER, RealtimeSocketEvents.DISCONNECT) {
            appLogger.debug(TAG, "Socket disconnected")
        }

        appSocketManager.registerListener(LISTENER_OWNER, RealtimeSocketEvents.CONNECT_ERROR) {
            appLogger.warning(TAG, "Socket connect error")
        }

        appSocketManager.registerListener(LISTENER_OWNER, "pending_messages") { args ->
            if (current()) handlePendingMessages(args, partition)
        }

        appSocketManager.registerListener(LISTENER_OWNER, "new_notification") { args ->
            if (current()) handleNewNotification(args, partition)
        }

        appSocketManager.registerListener(LISTENER_OWNER, "new_message") { args ->
            if (current()) handleNewMessage(args, partition)
        }

        appSocketManager.registerListener(LISTENER_OWNER, "pending_group_messages") { args ->
            if (current()) handlePendingGroupMessages(args, partition)
        }

        appSocketManager.registerListener(LISTENER_OWNER, "activity_notification") { args ->
            if (current()) handleActivityNotification(args)
        }

        appSocketManager.registerListener(LISTENER_OWNER, "pending_activity_notifications") { args ->
            if (current()) handlePendingActivityNotifications(args)
        }
    }

    private fun handlePendingMessages(args: Array<out Any>, partition: String) {
        try {
            val raw = extractPayloadArg(args)
            val messagesArray = when (raw) {
                is JSONObject -> raw.optJSONArray("messages")
                else -> null
            } ?: return

            val senderCounts = mutableMapOf<String, Int>()
            val senderLastType = mutableMapOf<String, String>()

            val messages = (0 until messagesArray.length()).mapNotNull { messagesArray.optJSONObject(it) }
                .filter { it.optString("from").isNotBlank() && it.optString("from") != session.getUsername() }
            val fresh = messageDeduper.freshIndices("$PRIVATE_NOTIFICATION_CHANNEL:$partition",
                messages.map { it.optString("message_id", "") })
            for (index in fresh) {
                val msg = messages[index]
                val sender = msg.optString("from", "")
                if (sender.isNotBlank()) {
                    senderCounts[sender] = (senderCounts[sender] ?: 0) + 1
                    senderLastType[sender] = msg.optString("type", "text")
                }
            }

            for ((sender, count) in senderCounts) {
                if (ActiveChatTracker.isChattingWith(sender)) continue

                val lastType = senderLastType[sender] ?: "text"
                val body = buildNotificationBody(lastType, count)
                notificationHelper.show(NotificationPayload.PrivateMessage(sender, body))
            }
        } catch (e: Exception) {
            appLogger.error(TAG, "Error handling pending_messages")
        }
    }

    private fun handleNewNotification(args: Array<out Any>, partition: String) {
        try {
            val raw = extractPayloadArg(args)
            val payload = when (raw) {
                is JSONObject -> raw
                is String -> try { JSONObject(raw) } catch (_: Exception) { null }
                else -> null
            } ?: return

            val sender = payload.optString("from", "")
            if (sender.isBlank() || sender == session.getUsername()) return

            val groupId = payload.optInt("group_id", -1)
            if (groupId > 0) {
                if (sender == session.getUsername() ||
                    !messageDeduper.shouldNotify("group:$partition:$groupId", payload.optString("message_id", ""))) return
                if (ActiveGroupTracker.isViewingGroup(groupId)) return

                val groupName = payload.optString("group_name", "Group Chat")
                val type = payload.optString("type", "text")
                val body = buildGroupNotificationBody(sender, type)
                notificationHelper.show(NotificationPayload.GroupMessage(groupId, groupName, body))
                return
            }
            // Deterministic overlap policy: private notification UI is driven by `new_message`.
            // This keeps behavior stable when legacy sockets emit both `new_notification` and `new_message`.
            return
        } catch (e: Exception) {
            appLogger.error(TAG, "Error handling new_notification")
        }
    }

    private fun handleNewMessage(args: Array<out Any>, partition: String) {
        try {
            val raw = extractPayloadArg(args)
            val payload = when (raw) {
                is JSONObject -> raw
                is String -> try { JSONObject(raw) } catch (_: Exception) { null }
                else -> null
            } ?: return

            val sender = payload.optString("from", "")
            if (sender.isBlank() || sender == session.getUsername()) return

            val messageId = payload.optString("message_id", "").trim()
            if (!messageDeduper.shouldNotify("$PRIVATE_NOTIFICATION_CHANNEL:$partition", messageId)) {
                return
            }
            if (ActiveChatTracker.isChattingWith(sender)) return

            val type = payload.optString("type", "text")
            val body = buildNotificationBody(type, 1)
            notificationHelper.show(NotificationPayload.PrivateMessage(sender, body))
        } catch (e: Exception) {
            appLogger.error(TAG, "Error handling new_message for notification")
        }
    }

    private fun buildNotificationBody(type: String, count: Int): String {
        return when (type) {
            "image" -> "Sent you an image"
            "video" -> "Sent you a video"
            "voice" -> "Sent you a voice message"
            "file" -> "Sent you a file"
            "mixed" -> "Sent you a message with attachment"
            "post" -> "Shared a post with you"
            else -> if (count > 1) "$count new messages" else "Sent you a message"
        }
    }

    private fun buildGroupNotificationBody(sender: String, type: String): String {
        return when (type) {
            "image" -> "$sender sent an image"
            "video" -> "$sender sent a video"
            "voice" -> "$sender sent a voice message"
            "file" -> "$sender sent a file"
            "mixed" -> "$sender sent a message with attachment"
            "post" -> "$sender shared a post"
            else -> "$sender sent a message"
        }
    }

    private fun extractPayloadArg(args: Array<out Any>): Any? {
        for (arg in args) {
            when (arg) {
                is JSONObject -> return arg
                is String -> {
                    val trimmed = arg.trim()
                    if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                        return try { JSONObject(trimmed) } catch (_: Exception) { arg }
                    }
                }
                else -> return arg
            }
        }
        return null
    }

    private fun handleActivityNotification(args: Array<out Any>) {
        try {
            val raw = extractPayloadArg(args)
            val payload = when (raw) {
                is JSONObject -> raw
                is String -> try { JSONObject(raw) } catch (_: Exception) { null }
                else -> null
            } ?: return

            val kind = payload.optString("kind", "")
            val actorObj = payload.optJSONObject("actor")
            val actorName = actorObj?.optString("name").orEmpty()
                .ifBlank { actorObj?.optString("username").orEmpty() }
                .ifBlank { "Someone" }

            val body = buildActivityNotificationBody(kind, actorName, payload)
            val eventId = payload.optLong("id", appClock.currentTimeMillis())
            if (!messageDeduper.shouldNotify("activity:${session.messagingAccount()}", eventId.toString())) return
            notificationHelper.show(NotificationPayload.Activity("Activity", body, eventId))
        } catch (e: Exception) {
            appLogger.error(TAG, "Error handling activity_notification")
        }
    }

    private fun handlePendingGroupMessages(args: Array<out Any>, partition: String) {
        try {
            val raw = extractPayloadArg(args)
            val payload = when (raw) {
                is JSONObject -> raw
                is String -> try { JSONObject(raw) } catch (_: Exception) { null }
                else -> null
            } ?: return

            val groupId = payload.optInt("group_id", -1)
            if (groupId <= 0) return
            val groupName = payload.optString("group_name", "Group Chat")
            val messages = payload.optJSONArray("messages") ?: return
            val rows = (0 until messages.length()).mapNotNull { messages.optJSONObject(it) }
                .filter { it.optInt("group_id", groupId) == groupId && it.optString("from") != session.getUsername() }
            val fresh = messageDeduper.freshIndices("group:$partition:$groupId",
                rows.map { it.optString("message_id", "") })
            if (fresh.isEmpty() || ActiveGroupTracker.isViewingGroup(groupId)) return
            val latest = rows[fresh.last()]
            val sender = latest.optString("from", "Someone")
            val type = latest.optString("type", "text")
            val body = if (fresh.size > 1) {
                "${fresh.size} new messages"
            } else {
                buildGroupNotificationBody(sender, type)
            }

            notificationHelper.show(NotificationPayload.GroupMessage(groupId, groupName, body))
        } catch (e: Exception) {
            appLogger.error(TAG, "Error handling pending_group_messages")
        }
    }

    private fun handlePendingActivityNotifications(args: Array<out Any>) {
        try {
            val raw = extractPayloadArg(args)
            val payload = when (raw) {
                is JSONObject -> raw
                is String -> try { JSONObject(raw) } catch (_: Exception) { null }
                else -> null
            } ?: return

            val unreadCount = payload.optInt("unread_count", 0)
            if (unreadCount <= 0) return

            val notifications = payload.optJSONArray("notifications")
            if (notifications != null && notifications.length() > 0) {
                val first = notifications.optJSONObject(0)
                if (first != null) {
                    val event = first.optString("id")
                    if (!messageDeduper.shouldNotify("activity:${session.messagingAccount()}", event)) return
                    val kind = first.optString("kind", "")
                    val actorObj = first.optJSONObject("actor")
                    val actorName = actorObj?.optString("name").orEmpty()
                        .ifBlank { actorObj?.optString("username").orEmpty() }
                        .ifBlank { "Someone" }

                    val body = if (unreadCount == 1) {
                        buildActivityNotificationBody(kind, actorName, first)
                    } else {
                        "You have $unreadCount new activity notifications"
                    }
                    notificationHelper.show(NotificationPayload.Activity("Activity", body))
                }
            } else {
                notificationHelper.show(
                    NotificationPayload.Activity("Activity", "You have $unreadCount new activity notifications"),
                )
            }
        } catch (e: Exception) {
            appLogger.error(TAG, "Error handling pending_activity_notifications")
        }
    }

    private fun buildActivityNotificationBody(kind: String, actorName: String, payload: JSONObject): String {
        val extra = payload.optJSONObject("extra")
        return when (kind) {
            "announcement" -> payload.optJSONObject("extra")?.optString("comment_preview") ?: "DinoSocial"
            "follow" -> "$actorName started following you"
            "unfollow" -> "$actorName unfollowed you"
            "comment" -> {
                val preview = extra?.optString("comment_preview", "") ?: ""
                if (preview.isNotBlank()) "$actorName commented: $preview"
                else "$actorName commented on your post"
            }
            "vote" -> {
                val label = extra?.optString("vote_label", "voted") ?: "voted"
                "$actorName ${label}d your post"
            }
            else -> "$actorName interacted with your content"
        }
    }

    @Synchronized
    fun push(data: Map<String, String>, preview: String?) {
        val partition = session.messagingAccount() ?: return
        if (session.getUsername() != data["account"]) return
        val id = data["event_id"] ?: return
        val context = notificationHelper.context

        when (data["kind"]) {
            "activity", "announcement" -> {
                val event = id.toLongOrNull() ?: return
                if (!messageDeduper.shouldNotify("activity:$partition", id)) return
                notificationHelper.show(NotificationPayload.Activity(data["title"] ?: "DinoSocial",
                    data["body"] ?: context.getString(when (data["activity"]) {
                        "follow" -> R.string.push_follow
                        "comment" -> R.string.push_comment
                        "vote" -> R.string.push_vote
                        "story_mention" -> R.string.push_story_mention
                        "story_reply" -> R.string.push_story_reply
                        else -> R.string.push_activity
                    }), event), announcement = data["kind"] == "announcement", delivery = data["delivery_id"])
            }
            "private", "group" -> {
                val sender = data["sender"] ?: return
                val group = if (data["kind"] == "group") data["group_id"]?.toIntOrNull() ?: return else null
                val channel = if (group == null) "private:$partition" else "group:$partition:$group"
                if (!messageDeduper.shouldNotify(channel, id)) return
                val order = context.getSharedPreferences("notification-order", 0)
                val key = if (group == null) "$channel:$sender" else channel
                val seq = data["sequence"]?.toLongOrNull() ?: return
                if (order.getLong(key, -1) >= seq) return
                order.edit().putLong(key, seq).apply()
                val count = data["count"]?.toIntOrNull() ?: 1
                val summary = if (count == 1) context.getString(R.string.push_single) else context.getString(R.string.push_multiple, count)
                val body = if (preview.isNullOrBlank()) summary else if (count > 1) "$summary · $preview" else preview
                if (group == null) {
                    if (!ActiveChatTracker.isChattingWith(sender))
                        notificationHelper.show(NotificationPayload.PrivateMessage(sender, body), delivery = data["delivery_id"])
                } else if (!ActiveGroupTracker.isViewingGroup(group)) {
                    notificationHelper.show(NotificationPayload.GroupMessage(group, data["group_name"] ?: context.getString(R.string.push_group), "$sender: $body"), delivery = data["delivery_id"])
                }
            }
        }
    }
}
