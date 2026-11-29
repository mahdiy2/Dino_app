package com.dino.message.threadfeature.presentation.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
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
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.edit_post_music_title
import com.dino.message.composeapp.generated.resources.post_music_title
import com.dino.message.composeapp.generated.resources.save
import com.dino.message.composeapp.generated.resources.post
import com.dino.message.composeapp.generated.resources.back
import com.dino.message.composeapp.generated.resources.media_submission_in_settings
import com.dino.message.composeapp.generated.resources.preview
import com.dino.message.composeapp.generated.resources.you
import com.dino.message.composeapp.generated.resources.just_now
import com.dino.message.composeapp.generated.resources.post_music_caption_placeholder
import com.dino.message.composeapp.generated.resources.post_music_title_fallback
import com.dino.message.composeapp.generated.resources.post_music_choose_track
import com.dino.message.composeapp.generated.resources.quoted_post
import com.dino.message.composeapp.generated.resources.loading_quoted_post
import com.dino.message.composeapp.generated.resources.followers_only
import com.dino.message.composeapp.generated.resources.followers_only_hint
import com.dino.message.composeapp.generated.resources.post_music_select
import com.dino.message.composeapp.generated.resources.post_music_replace
import com.dino.message.composeapp.generated.resources.post_music_remove_selected
import com.dino.message.composeapp.generated.resources.post_music_selected_format
import com.dino.message.composeapp.generated.resources.post_music_required
import com.dino.message.corefeature.presentation.ui.theme.DPExtraLarge
import com.dino.message.corefeature.presentation.ui.theme.DPMedium
import com.dino.message.corefeature.presentation.ui.theme.DPSmall
import com.dino.message.corefeature.presentation.util.sharedBackIconModifier
import com.dino.message.corefeature.presentation.platform.LocalPlatformUiEffect
import com.dino.message.corefeature.domain.upload.UploadMediaPicker
import com.dino.message.corefeature.domain.upload.UploadMediaCategory
import com.dino.message.threadfeature.presentation.music.LocalMediaPlaybackController
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.testTag
import com.dino.message.corefeature.presentation.util.rememberSharedLayoutDirection
import com.dino.message.threadfeature.presentation.component.MusicTrackPlayerCard
import com.dino.message.threadfeature.presentation.component.PostContainer
import com.dino.message.threadfeature.presentation.component.QuotedPostPreviewCard
import com.dino.message.threadfeature.presentation.util.artistTextOrUnknown
import com.dino.message.threadfeature.presentation.viewmodel.PostMusicViewModel
import com.dino.message.corefeature.presentation.icons.AppIcons

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostMusicScreen(
    quotedPostId: Long,
    editPostId: Long,
    picker: UploadMediaPicker,
) {
    val viewModel = rememberStateHolder(
        PostMusicViewModel::class, quotedPostId, editPostId,
        parameters = listOf(quotedPostId, editPostId),
    )
    val uiEffect = LocalPlatformUiEffect.current
    val playback = requireNotNull(LocalMediaPlaybackController.current)
    val selectedTrack = viewModel.selectedTrack.value
    val existingTrack = viewModel.existingTrack.value
    val queuedForUpload by viewModel.queuedForUpload.collectAsState()
    val isSubmitting by viewModel.isSubmitting.collectAsState()
    val isInitialPostLoading by viewModel.isInitialPostLoading.collectAsState()
    val error by viewModel.error.collectAsState()
    val quotedPost by viewModel.quotedPost.collectAsState()
    val isQuotedPostLoading by viewModel.isQuotedPostLoading.collectAsState()
    val quotedPostError by viewModel.quotedPostError.collectAsState()
    val canSubmit = selectedTrack != null || existingTrack != null
    val screenTitle = if (viewModel.isEditMode) {
        stringResource(Res.string.edit_post_music_title)
    } else {
        stringResource(Res.string.post_music_title)
    }
    val submitText = if (viewModel.isEditMode) {
        stringResource(Res.string.save)
    } else {
        stringResource(Res.string.post)
    }

    DisposableEffect(selectedTrack?.file?.handle?.id) {
        val previewUrl = selectedTrack?.file?.handle?.id
        onDispose {
            if (previewUrl != null && playback.playbackState.value.currentTrackUrl == previewUrl) {
                playback.stop()
            }
        }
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
                        modifier = Modifier.testTag("post_music_submit"),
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
                            modifier = Modifier.fillMaxWidth(),
                            value = viewModel.postDraft.value,
                            onValueChange = viewModel::onPostDraftChanged,
                            enabled = !isSubmitting,
                            placeholder = { Text(stringResource(Res.string.post_music_caption_placeholder)) },
                            minLines = 2,
                            maxLines = 10,
                            shape = MaterialTheme.shapes.extraLarge
                        )
                    }

                    if (selectedTrack != null) {
                        MusicTrackPlayerCard(
                            trackUrl = selectedTrack.file.handle.id,
                            trackTitle = selectedTrack.title,
                            trackSubtitle = artistTextOrUnknown(selectedTrack.artist),
                            enabled = !isSubmitting
                        )
                    } else if (existingTrack != null) {
                        MusicTrackPlayerCard(
                            trackUrl = existingTrack.url,
                            trackTitle = existingTrack.title?.ifBlank { null }
                                ?: existingTrack.display_name?.ifBlank { null }
                                ?: stringResource(Res.string.post_music_title_fallback),
                            trackSubtitle = artistTextOrUnknown(existingTrack.artist),
                            enabled = !isSubmitting
                        )
                    } else {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            Text(
                                modifier = Modifier.padding(DPMedium),
                                text = stringResource(Res.string.post_music_choose_track),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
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
                        picker.pick(setOf(UploadMediaCategory.Audio)) { result ->
                            result.onSuccess { file -> file?.let(viewModel::onMusicPicked) }.onFailure {
                                uiEffect.showToast(it.message ?: "Could not open the selected track.")
                            }
                        }
                    },
                    enabled = !isSubmitting && !isInitialPostLoading
                ) {
                    Icon(
                        imageVector = AppIcons.LibraryMusic,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.size(DPSmall))
                    Text(
                        if (selectedTrack == null && existingTrack == null) {
                            stringResource(Res.string.post_music_select)
                        } else {
                            stringResource(Res.string.post_music_replace)
                        }
                    )
                }

                if (selectedTrack != null || existingTrack != null) {
                    IconButton(
                        onClick = { viewModel.clearSelectedTrack() },
                        enabled = !isSubmitting && !isInitialPostLoading
                    ) {
                        Icon(
                            imageVector = AppIcons.Close,
                            contentDescription = stringResource(Res.string.post_music_remove_selected)
                        )
                    }
                }
            }

            Text(
                text = if (selectedTrack != null) {
                    stringResource(Res.string.post_music_selected_format, selectedTrack.displayName)
                } else if (existingTrack != null) {
                    stringResource(
                        Res.string.post_music_selected_format,
                        existingTrack.display_name?.ifBlank { null }
                            ?: stringResource(Res.string.post_music_title_fallback)
                    )
                } else {
                    stringResource(Res.string.post_music_required)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!isInitialPostLoading && selectedTrack == null && existingTrack == null) {
                PostAudioRecorder(enabled = !isSubmitting, onRecorded = viewModel::onMusicPicked)
            }

            Spacer(modifier = Modifier.height(DPSmall))
        }
    }
}
