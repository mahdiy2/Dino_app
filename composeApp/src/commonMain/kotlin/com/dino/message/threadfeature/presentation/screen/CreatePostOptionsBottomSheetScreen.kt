package com.dino.message.threadfeature.presentation.screen

import androidx.compose.runtime.Composable
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder
import com.dino.message.threadfeature.presentation.viewmodel.CreatePostOptionsBottomSheetScreenViewModel

@Composable
fun CreatePostOptionsBottomSheetScreen(quotedPostId: Long = 0L) {
    val viewModel = rememberStateHolder(CreatePostOptionsBottomSheetScreenViewModel::class, quotedPostId)
    CreatePostOptionsContent(
        quotedPostId = quotedPostId,
        onCreatePost = { viewModel.openCreatePostScreen(quotedPostId) },
        onCreateMusic = { viewModel.openPostMusicScreen(quotedPostId) },
    )
}
