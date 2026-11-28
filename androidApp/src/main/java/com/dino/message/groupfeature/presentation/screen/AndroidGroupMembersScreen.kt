package com.dino.message.groupfeature.presentation.screen

import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

@Composable
fun AndroidGroupMembersScreen(groupId: Int, groupName: String?) {
    GroupMembersScreen(groupId, groupName) { refresh ->
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh() }
    }
}
