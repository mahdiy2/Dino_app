package com.dino.message.groupfeature.domain.repository

import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.groupfeature.domain.model.AddGroupMembersResult
import com.dino.message.groupfeature.domain.model.Group
import com.dino.message.groupfeature.domain.model.MutualFollowersPage

interface GroupDirectory {
    suspend fun createGroup(name: String, members: List<String>): Resource<Group>
    suspend fun addGroupMembers(groupId: Int, usernames: List<String>): Resource<AddGroupMembersResult>
    suspend fun listGroups(): Resource<List<Group>>
    suspend fun getGroupDetail(groupId: Int): Resource<Group>
    suspend fun getMutualFollowers(page: Int = 1, limit: Int = 50): Resource<MutualFollowersPage>
}
