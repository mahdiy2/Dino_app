package com.dino.message.groupfeature.data.remote

import com.dino.message.chatfeature.data.remote.dto.MessageAttachment
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.groupfeature.domain.model.GroupHistoryPage
import com.dino.message.groupfeature.domain.model.GroupOnlineUser
import com.dino.message.groupfeature.domain.model.JoinPublicRoomResult
import com.dino.message.groupfeature.domain.model.PublicRoomStatus

import com.dino.message.groupfeature.domain.repository.GroupDirectory

interface GroupApiService : GroupDirectory {
    suspend fun leaveGroup(groupId: Int): Resource<Unit>
    suspend fun getGroupOnlineUsers(groupId: Int): Resource<List<GroupOnlineUser>>
    suspend fun getGroupHistory(groupId: Int, limit: Int, before: String? = null): Resource<GroupHistoryPage>
    suspend fun getPublicRoomStatus(): Resource<PublicRoomStatus>
    suspend fun joinPublicRoom(): Resource<JoinPublicRoomResult>
    suspend fun uploadGroupAttachment(groupId: Int, file: ReadableMediaFile): Resource<MessageAttachment>
    suspend fun reactToMessage(messageId: String, emoji: String?): Resource<Unit>
}
