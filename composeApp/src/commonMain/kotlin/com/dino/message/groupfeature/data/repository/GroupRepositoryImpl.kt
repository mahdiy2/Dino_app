package com.dino.message.groupfeature.data.repository

import com.dino.message.chatfeature.data.remote.dto.toDomain
import com.dino.message.chatfeature.domain.model.MessageAttachment
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.groupfeature.domain.model.AddGroupMembersResult
import com.dino.message.groupfeature.data.remote.GroupApiService
import com.dino.message.groupfeature.domain.model.Group
import com.dino.message.groupfeature.domain.model.GroupHistoryPage
import com.dino.message.groupfeature.domain.model.GroupOnlineUser
import com.dino.message.groupfeature.domain.model.JoinPublicRoomResult
import com.dino.message.groupfeature.domain.model.MutualFollowersPage
import com.dino.message.groupfeature.domain.model.PublicRoomStatus
import com.dino.message.groupfeature.domain.repository.GroupMessageStore
import com.dino.message.groupfeature.domain.repository.GroupRepository

class GroupRepositoryImpl(
    private val apiService: GroupApiService,
    store: GroupMessageStore,
) : GroupRepository, GroupMessageStore by store {

    override suspend fun createGroup(name: String, members: List<String>): Resource<Group> =
        apiService.createGroup(name, members)

    override suspend fun addGroupMembers(
        groupId: Int,
        usernames: List<String>,
    ): Resource<AddGroupMembersResult> = apiService.addGroupMembers(groupId, usernames)

    override suspend fun listGroups(): Resource<List<Group>> =
        apiService.listGroups()

    override suspend fun getGroupDetail(groupId: Int): Resource<Group> =
        apiService.getGroupDetail(groupId)

    override suspend fun leaveGroup(groupId: Int): Resource<Unit> =
        apiService.leaveGroup(groupId)

    override suspend fun getGroupOnlineUsers(groupId: Int): Resource<List<GroupOnlineUser>> =
        apiService.getGroupOnlineUsers(groupId)

    override suspend fun getGroupHistory(
        groupId: Int,
        limit: Int,
        before: String?,
    ): Resource<GroupHistoryPage> = apiService.getGroupHistory(
        groupId = groupId,
        limit = limit,
        before = before,
    )

    override suspend fun getMutualFollowers(page: Int, limit: Int): Resource<MutualFollowersPage> =
        apiService.getMutualFollowers(page, limit)

    override suspend fun getPublicRoomStatus(): Resource<PublicRoomStatus> =
        apiService.getPublicRoomStatus()

    override suspend fun joinPublicRoom(): Resource<JoinPublicRoomResult> =
        apiService.joinPublicRoom()

    override suspend fun uploadGroupAttachment(groupId: Int, file: ReadableMediaFile): Resource<MessageAttachment> =
        when (val result = apiService.uploadGroupAttachment(groupId, file)) {
            is Resource.Success -> Resource.Success(result.data.toDomain())
            is Resource.Error -> Resource.Error(result.message)
            is Resource.Loading -> Resource.Loading()
        }

    override suspend fun reactToMessage(messageId: String, emoji: String?) =
        apiService.reactToMessage(messageId, emoji)
}
