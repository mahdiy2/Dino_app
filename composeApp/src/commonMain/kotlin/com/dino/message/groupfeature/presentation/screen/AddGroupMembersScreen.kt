package com.dino.message.groupfeature.presentation.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.dino.message.corefeature.presentation.platform.LocalPlatformUiEffect
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder
import com.dino.message.groupfeature.presentation.viewmodel.AddGroupMembersViewModel

@Composable
fun AddGroupMembersScreen(
    groupId: Int,
    groupName: String? = null,
) {
    val viewModel = rememberStateHolder(
        AddGroupMembersViewModel::class, groupId, groupName,
        parameters = listOf(groupId, groupName),
    )
    val platformUiEffect = LocalPlatformUiEffect.current

    val title by viewModel.groupName.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val isSubmitting by viewModel.isSubmitting.collectAsState()
    val membersAdded by viewModel.membersAdded.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()

    LaunchedEffect(membersAdded) {
        if (membersAdded) {
            viewModel.navigateUp()
        }
    }

    LaunchedEffect(errorMessage) {
        errorMessage?.let {
            platformUiEffect.showToast(it)
            viewModel.dismissError()
        }
    }

    AddGroupMembersContent(
        groupName = title,
        searchQuery = viewModel.searchQuery.value,
        followers = viewModel.filteredFollowers(),
        selectedUsernames = viewModel.selectedUsernames,
        isLoading = isLoading,
        isSubmitting = isSubmitting,
        onSearchQueryChange = viewModel::updateSearchQuery,
        onToggleMember = viewModel::toggleMember,
        onAddMembers = viewModel::addSelectedMembers,
        onNavigateUp = viewModel::navigateUp,
    )
}
