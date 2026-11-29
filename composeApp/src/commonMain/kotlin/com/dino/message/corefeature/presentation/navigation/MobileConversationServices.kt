package com.dino.message.corefeature.presentation.navigation

import com.dino.message.chatfeature.domain.audio.MessageSoundPlayer
import com.dino.message.chatfeature.domain.repository.ChatMessageStore
import com.dino.message.chatfeature.domain.util.MessageDeduplicationStore
import com.dino.message.chatfeature.presentation.component.PlatformAudioRecorderFactory
import com.dino.message.corefeature.domain.notification.AppNotificationController
import com.dino.message.groupfeature.domain.repository.GroupMessageStore

internal class MobileConversationServices(
    val privateMessages: ChatMessageStore,
    val groupMessages: GroupMessageStore,
    val notifications: AppNotificationController,
    val recorderFactory: PlatformAudioRecorderFactory,
    val sounds: MessageSoundPlayer,
    val deduplication: MessageDeduplicationStore,
    val clear: suspend () -> Unit,
    val close: () -> Unit,
)
