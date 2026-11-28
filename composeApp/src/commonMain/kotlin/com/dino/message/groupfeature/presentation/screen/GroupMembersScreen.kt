package com.dino.message.groupfeature.presentation.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.dino.message.corefeature.domain.model.AppStringKey
import com.dino.message.corefeature.presentation.platform.LocalPlatformUiEffect
import com.dino.message.corefeature.presentation.resource.toComposeStringResource
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder
import com.dino.message.groupfeature.presentation.viewmodel.GroupMembersViewModel
import org.jetbrains.compose.resources.stringResource

@Composable
fun GroupMembersScreen(
    groupId: Int,
    groupName: String? = null,
    observeResume: @Composable (() -> Unit) -> Unit = {},
) {
    val viewModel = rememberStateHolder(
        GroupMembersViewModel::class, groupId, groupName,
        parameters = listOf(groupId, groupName),
    )
    val platformUiEffect = LocalPlatformUiEffect.current
    val members by viewModel.members.collectAsState()
    val title by viewModel.groupName.collectAsState()
    val creatorUsername by viewModel.creatorUsername.collectAsState()
    val canManageMembers by viewModel.canManageMembers.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val fallbackName = stringResource(AppStringKey.GroupFallbackName.toComposeStringResource())
    val resolvedGroupName = title.ifBlank { groupName ?: fallbackName }

    LaunchedEffect(errorMessage) {
        errorMessage?.let {
            platformUiEffect.showToast(it)
            viewModel.dismissError()
        }
    }

    observeResume(viewModel::loadMembers)

    GroupMembersContent(
        groupName = resolvedGroupName,
        members = members,
        creatorUsername = creatorUsername,
        canManageMembers = canManageMembers,
        isLoading = isLoading,
        onNavigateUp = viewModel::navigateUp,
        onAddMembers = viewModel::openAddMembersScreen,
        onMemberClick = viewModel::openMemberProfile,
    )
}
