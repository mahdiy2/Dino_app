package com.dino.message.corefeature.domain.notification

interface AppNotificationController {
    fun clearPrivateChat(username: String)
    fun clearGroupChat(groupId: Int)
    fun clearAll()
    fun clearPrivateMessageDedupe()
    fun unregisterAndroidPush(accessToken: String) = Unit
    fun disconnectInAppNotifications()
}
