package com.dino.message.groupfeature.presentation.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.dino.message.corefeature.presentation.platform.LocalPlatformUiEffect
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder
import com.dino.message.groupfeature.presentation.viewmodel.CreateGroupViewModel

@Composable
fun CreateGroupScreen() {
    val viewModel = rememberStateHolder(CreateGroupViewModel::class)
    val platformUiEffect = LocalPlatformUiEffect.current

    val isLoadingFollowers by viewModel.isLoadingFollowers.collectAsState()
    val isCreating by viewModel.isCreating.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val groupCreated by viewModel.groupCreated.collectAsState()

    LaunchedEffect(groupCreated) {
        if (groupCreated) viewModel.navigateUp()
    }

    LaunchedEffect(errorMessage) {
        errorMessage?.let {
            platformUiEffect.showToast(it)
            viewModel.dismissError()
        }
    }

    CreateGroupContent(
        groupName = viewModel.groupName.value,
        searchQuery = viewModel.searchQuery.value,
        followers = viewModel.filteredFollowers(),
        selectedUsernames = viewModel.selectedUsernames,
        isLoadingFollowers = isLoadingFollowers,
        isCreating = isCreating,
        onGroupNameChange = viewModel::updateGroupName,
        onSearchQueryChange = viewModel::updateSearchQuery,
        onToggleMember = viewModel::toggleMember,
        onCreateGroup = viewModel::createGroup,
        onNavigateUp = viewModel::navigateUp,
    )
}
