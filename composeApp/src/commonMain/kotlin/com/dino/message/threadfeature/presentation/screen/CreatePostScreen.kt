package com.dino.message.threadfeature.presentation.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.util.rememberSharedLayoutDirection
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.edit_post_title
import com.dino.message.composeapp.generated.resources.create_post_title
import com.dino.message.composeapp.generated.resources.save
import com.dino.message.composeapp.generated.resources.post
import com.dino.message.composeapp.generated.resources.back
import com.dino.message.composeapp.generated.resources.media_submission_in_settings
import com.dino.message.composeapp.generated.resources.preview
import com.dino.message.composeapp.generated.resources.you
import com.dino.message.composeapp.generated.resources.just_now
import com.dino.message.composeapp.generated.resources.create_post_placeholder
import com.dino.message.composeapp.generated.resources.remove_media
import com.dino.message.composeapp.generated.resources.existing_media_label
import com.dino.message.composeapp.generated.resources.quoted_post
import com.dino.message.composeapp.generated.resources.loading_quoted_post
import com.dino.message.composeapp.generated.resources.followers_only
import com.dino.message.composeapp.generated.resources.followers_only_hint
import com.dino.message.composeapp.generated.resources.add_media
import com.dino.message.corefeature.presentation.ui.theme.DPExtraLarge
import com.dino.message.corefeature.presentation.ui.theme.DPMedium
import com.dino.message.corefeature.presentation.ui.theme.DPSmall
import com.dino.message.corefeature.presentation.util.sharedBackIconModifier
import com.dino.message.corefeature.presentation.platform.LocalPlatformUiEffect
import androidx.compose.ui.platform.testTag
import com.dino.message.threadfeature.domain.model.PostMedia
import com.dino.message.threadfeature.presentation.component.Carousel
import com.dino.message.threadfeature.presentation.component.PostContainer
import com.dino.message.threadfeature.presentation.component.QuotedPostPreviewCard
import com.dino.message.threadfeature.presentation.viewmodel.CreatePostViewModel
import com.dino.message.corefeature.presentation.icons.AppIcons

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreatePostScreen(
    quotedPostId: Long,
    editPostId: Long,
    picker: PostMediaPicker,
) {
    val viewModel = rememberStateHolder(
        CreatePostViewModel::class, quotedPostId, editPostId,
        parameters = listOf(quotedPostId, editPostId),
    )
    val uiEffect = LocalPlatformUiEffect.current
    val queuedForUpload by viewModel.queuedForUpload.collectAsState()
    val isSubmitting by viewModel.isSubmitting.collectAsState()
    val isInitialPostLoading by viewModel.isInitialPostLoading.collectAsState()
    val error by viewModel.error.collectAsState()
    val quotedPost by viewModel.quotedPost.collectAsState()
    val isQuotedPostLoading by viewModel.isQuotedPostLoading.collectAsState()
    val quotedPostError by viewModel.quotedPostError.collectAsState()
    val selectedMedia = viewModel.selectedMedia
    val previewMedia = buildList {
        addAll(viewModel.existingMedia)
        addAll(
            selectedMedia.map {
                PostMedia(
                    id = it.id,
                    url = it.file.handle.id,
                    mime_type = it.mimeType
                )
            }
        )
    }

    val canSubmit = if (viewModel.isEditMode) {
        viewModel.postDraft.value.trim().isNotEmpty() || previewMedia.isNotEmpty()
    } else {
        viewModel.postDraft.value.trim().isNotEmpty()
    }
    val screenTitle = if (viewModel.isEditMode) {
        stringResource(Res.string.edit_post_title)
    } else {
        stringResource(Res.string.create_post_title)
    }
    val submitText = if (viewModel.isEditMode) {
        stringResource(Res.string.save)
    } else {
        stringResource(Res.string.post)
    }
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(text = screenTitle) },
                navigationIcon = {
                    IconButton(
                        onClick = { viewModel.closeScreen() },
                        enabled = (!isSubmitting || queuedForUpload) && !isInitialPostLoading
                    ) {
                        Icon(
                            imageVector = AppIcons.ArrowBackIosNew,
                            contentDescription = stringResource(Res.string.back),
                            modifier = sharedBackIconModifier()
                        )
                    }
                },
                actions = {
                    FilledTonalButton(
                        modifier = Modifier.testTag("post_submit"),
                        onClick = { viewModel.submitPost() },
                        enabled = canSubmit && !isSubmitting && !isInitialPostLoading
                    ) {
                        if (isSubmitting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(submitText)
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = DPExtraLarge, vertical = DPMedium),
            verticalArrangement = Arrangement.spacedBy(DPMedium)
        ) {
            if (queuedForUpload) Text(stringResource(Res.string.media_submission_in_settings))

            if (isInitialPostLoading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = DPMedium),
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp
                    )
                }
            }

            Spacer(modifier = Modifier.height(DPSmall))
            Text(
                text = stringResource(Res.string.preview),
                style = MaterialTheme.typography.titleMedium
            )

            PostContainer(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(DPMedium),
                    verticalArrangement = Arrangement.spacedBy(DPMedium)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(DPSmall),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                modifier = Modifier.size(30.dp),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surface
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = AppIcons.Person,
                                        contentDescription = null
                                    )
                                }
                            }
                            Text(
                                text = stringResource(Res.string.you),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        Text(
                            text = stringResource(Res.string.just_now),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    CompositionLocalProvider(LocalLayoutDirection provides rememberSharedLayoutDirection(viewModel.postDraft.value)) {
                        OutlinedTextField(
                            modifier = Modifier.fillMaxWidth().testTag("post_draft"),
                            value = viewModel.postDraft.value,
                            onValueChange = viewModel::onPostDraftChanged,
                            enabled = !isSubmitting,
                            placeholder = { Text(stringResource(Res.string.create_post_placeholder)) },
                            minLines = 2,
                            maxLines = 10,
                            shape = MaterialTheme.shapes.extraLarge
                        )
                    }

                    AnimatedVisibility(visible = previewMedia.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(DPSmall)) {
                            Carousel(
                                modifier = Modifier.fillMaxWidth(),
                                items = previewMedia
                            )

                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(DPSmall),
                                contentPadding = PaddingValues(horizontal = DPSmall)
                            ) {
                                items(
                                    items = selectedMedia,
                                    key = { it.id }
                                ) { media ->
                                    AssistChip(
                                        onClick = { viewModel.removeSelectedMedia(media.id) },
                                        label = { Text(media.displayName, maxLines = 1) },
                                        trailingIcon = {
                                            Icon(
                                                imageVector = AppIcons.Close,
                                                contentDescription = stringResource(Res.string.remove_media)
                                            )
                                        },
                                        colors = AssistChipDefaults.assistChipColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                        )
                                    )
                                }
                                items(
                                    items = viewModel.existingMedia,
                                    key = { "existing_${it.id}" }
                                ) { media ->
                                    AssistChip(
                                        onClick = { viewModel.removeExistingMedia(media.id) },
                                        label = {
                                            Text(
                                                text = media.display_name?.ifBlank { null }
                                                    ?: stringResource(Res.string.existing_media_label),
                                                maxLines = 1
                                            )
                                        },
                                        trailingIcon = {
                                            Icon(
                                                imageVector = AppIcons.Close,
                                                contentDescription = stringResource(Res.string.remove_media)
                                            )
                                        },
                                        colors = AssistChipDefaults.assistChipColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                        )
                                    )
                                }
                            }
                        }
                    }

                    if (viewModel.quotedPostId != null) {
                        Text(
                            text = stringResource(Res.string.quoted_post),
                            style = MaterialTheme.typography.titleSmall
                        )
                        QuotedPostPreviewCard(
                            quotedPostId = viewModel.quotedPostId,
                            quotedPost = quotedPost
                        )
                        if (isQuotedPostLoading) {
                            Text(
                                text = stringResource(Res.string.loading_quoted_post),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (quotedPostError != null) {
                            Text(
                                text = quotedPostError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    if (!viewModel.isEditMode) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.inversePrimary,
                            shape = MaterialTheme.shapes.extraLarge
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .selectable(
                                        selected = viewModel.followersOnly.value,
                                        enabled = !isSubmitting,
                                        onClick = {
                                            viewModel.onFollowersOnlyChanged(!viewModel.followersOnly.value)
                                        }
                                    )
                                    .padding(horizontal = DPMedium, vertical = DPSmall),
                                horizontalArrangement = Arrangement.spacedBy(DPSmall),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = viewModel.followersOnly.value,
                                    onClick = { viewModel.onFollowersOnlyChanged(!viewModel.followersOnly.value) },
                                    enabled = !isSubmitting
                                )
                                Column {
                                    Text(
                                        text = stringResource(Res.string.followers_only),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        text = stringResource(Res.string.followers_only_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    AnimatedVisibility(visible = error != null) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Text(
                                modifier = Modifier.padding(DPMedium),
                                text = error.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }



            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = {
                        picker.pick { result ->
                            result.onSuccess(viewModel::onMediaPicked).onFailure {
                                uiEffect.showToast(it.message ?: "Could not open the selected media.")
                            }
                        }
                    },
                    enabled = !isSubmitting &&
                        !isInitialPostLoading &&
                        previewMedia.size < CreatePostViewModel.MAX_MEDIA_FILES_PER_POST
                ) {
                    Icon(
                        imageVector = AppIcons.AttachFile,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.size(DPSmall))
                    Text(stringResource(Res.string.add_media))
                }

                Text(
                    text = "${previewMedia.size}/${CreatePostViewModel.MAX_MEDIA_FILES_PER_POST}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
