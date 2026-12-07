package com.dino.message.threadfeature.presentation.screen

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.playlist_title
import com.dino.message.composeapp.generated.resources.playlist_hint_empty
import com.dino.message.composeapp.generated.resources.playlist_hint_with_count
import com.dino.message.composeapp.generated.resources.playlist_empty
import com.dino.message.composeapp.generated.resources.playlist_no_track_playing
import com.dino.message.composeapp.generated.resources.playlist_tap_track_to_start
import com.dino.message.composeapp.generated.resources.playlist_cancel_remove_track
import com.dino.message.composeapp.generated.resources.playlist_download_track
import com.dino.message.composeapp.generated.resources.playlist_confirm_remove_track
import com.dino.message.composeapp.generated.resources.playlist_save_failed
import com.dino.message.composeapp.generated.resources.playlist_saved_to_device
import com.dino.message.composeapp.generated.resources.playlist_pause_track
import com.dino.message.composeapp.generated.resources.playlist_play_track
import com.dino.message.composeapp.generated.resources.playlist_toggle_shuffle
import com.dino.message.composeapp.generated.resources.playlist_shuffle
import com.dino.message.composeapp.generated.resources.playlist_toggle_repeat
import com.dino.message.composeapp.generated.resources.playlist_repeat
import com.dino.message.corefeature.presentation.ui.theme.DPExtraLarge
import com.dino.message.corefeature.presentation.ui.theme.DPMedium
import com.dino.message.corefeature.presentation.ui.theme.DPTopAppBar
import com.dino.message.threadfeature.domain.model.PlaylistTrack
import com.dino.message.threadfeature.presentation.component.MusicTrackPlayerCard
import com.dino.message.threadfeature.presentation.music.MediaQueueItem
import com.dino.message.threadfeature.presentation.music.LocalMediaPlaybackController
import com.dino.message.threadfeature.presentation.music.LocalPlaylistTrackSaver
import com.dino.message.corefeature.presentation.platform.LocalPlatformUiEffect
import androidx.compose.foundation.shape.CircleShape
import kotlinx.coroutines.CancellationException
import com.dino.message.threadfeature.presentation.util.artistTextOrUnknown
import com.dino.message.threadfeature.presentation.util.resolveMusicMetadata
import com.dino.message.threadfeature.presentation.viewmodel.PlaylistBottomSheetViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.dino.message.corefeature.presentation.icons.AppIcons

private const val FOOTER_PRESSED_SCALE = 1.15f
private const val FOOTER_NEIGHBOR_SCALE = 0.92f
private const val FOOTER_REST_SCALE = 1f
private const val FOOTER_POP_DURATION_MS = 220L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistBottomSheetScreen() {
    val viewModel = rememberStateHolder(PlaylistBottomSheetViewModel::class)
    val saveTrack = LocalPlaylistTrackSaver.current
    val uiEffect = LocalPlatformUiEffect.current
    val savedMessage = stringResource(Res.string.playlist_saved_to_device)
    val saveFailedMessage = stringResource(Res.string.playlist_save_failed)
    val playback = requireNotNull(LocalMediaPlaybackController.current)
    val tracks by viewModel.playlistTracks.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val error by viewModel.error.collectAsState()
    val viewerHasBadge by viewModel.viewerHasBadge.collectAsState()
    val playbackState by playback.playbackState.collectAsState()
    val hasActiveTrack = playbackState.currentTrackUrl != null
    val snackbarHostState = remember { SnackbarHostState() }
    val playlistListState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var downloadingTrackId by remember { mutableStateOf<Long?>(null) }

    var cardHeightPx by remember { mutableStateOf(0) }
    val density = LocalDensity.current
    val cardHeightDp = with(density) { cardHeightPx.toDp() }

    val playbackQueue = remember(tracks) {
        tracks.map { track ->
            MediaQueueItem(
                trackUrl = track.trackUrl,
                title = track.title,
                artist = track.artist
            )
        }
    }

    fun playFromIndex(index: Int) {
        if (playbackQueue.isEmpty()) return
        playback.playPlaylist(tracks = playbackQueue,
            startIndex = index
        )
    }

    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collect { event ->
            val result = snackbarHostState.showSnackbar(
                message = event.message,
                actionLabel = event.actionLabel,
                duration = SnackbarDuration.Short
            )
            if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                event.trackId?.let(viewModel::undoTrackRemoval)
            } else {
                event.trackId?.let(viewModel::clearPendingRemoval)
            }
        }
    }


    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(DPMedium)
            .windowInsetsPadding(WindowInsets.systemBars)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
        ) {
            Text(
                text = stringResource(Res.string.playlist_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = if (tracks.isEmpty()) {
                    stringResource(Res.string.playlist_hint_empty)
                } else {
                    stringResource(Res.string.playlist_hint_with_count, tracks.size)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }


        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 50.dp)
        ) {
            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }

                tracks.isEmpty() -> {
                    Text(
                        text = error ?: stringResource(Res.string.playlist_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        state = playlistListState,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(tracks, key = { _, item -> item.id }) { index, track ->
                            val isCurrentTrack = playbackState.currentTrackUrl == track.trackUrl
                            val isPlaying = isCurrentTrack && playbackState.isPlaying

                            SwipeToDeletePlaylistTrackRow(
                                canDownloadTrack = viewerHasBadge,
                                trackId = track.id,
                                isDownloadingTrack = downloadingTrackId == track.id,
                                isAnyDownloadInProgress = downloadingTrackId != null,
                                isSwipeEnabled = !playlistListState.isScrollInProgress,
                                onDelete = { viewModel.stageTrackRemoval(track) },
                                onDownload = {
                                    if (downloadingTrackId != null) return@SwipeToDeletePlaylistTrackRow
                                    downloadingTrackId = track.id
                                    scope.launch {
                                        try {
                                            val saved = try {
                                                saveTrack.save(track)
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                false
                                            }
                                            uiEffect.showToast(if (saved) savedMessage else saveFailedMessage)
                                        } finally {
                                            downloadingTrackId = null
                                        }
                                    }
                                }
                            ) {
                                PlaylistTrackRow(
                                    index = index,
                                    track = track,
                                    isCurrentTrack = isCurrentTrack,
                                    isPlaying = isPlaying,
                                    onRowClick = { playFromIndex(index) },
                                    onPlayPauseClick = {
                                        if (isCurrentTrack) {
                                            playback.toggleTrack(track.trackUrl,
                                                title = track.title,
                                                artist = track.artist
                                            )
                                        } else {
                                            playFromIndex(index)
                                        }
                                    }
                                )
                            }
                        }

                        item {
                            val navBarHeightDp = with(density) {
                                WindowInsets.navigationBars.getBottom(this).toDp()
                            }
                            Spacer(Modifier
                                .height(cardHeightDp + navBarHeightDp + navBarHeightDp)
                            )
                        }
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
        ) {
            MusicTrackPlayerCard(
                modifier = Modifier.onGloballyPositioned {
                    cardHeightPx = it.size.height
                },
                trackUrl = playbackState.currentTrackUrl.orEmpty(),
                trackTitle = playbackState.title
                    ?: stringResource(Res.string.playlist_no_track_playing),
                trackSubtitle = playbackState.artist
                    ?: stringResource(Res.string.playlist_tap_track_to_start),
                enabled = hasActiveTrack,
                footerContent = {
                    PlaylistPlaybackFooter(
                        enabled = tracks.isNotEmpty(),
                        isShuffleEnabled = playbackState.isShuffleEnabled,
                        isRepeatEnabled = playbackState.isRepeatEnabled,
                        onShuffleToggle = {
                            playback.setShuffleEnabled(!playbackState.isShuffleEnabled
                            )
                        },
                        onRepeatToggle = {
                            playback.setRepeatEnabled(!playbackState.isRepeatEnabled
                            )
                        }
                    )
                }
            )

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            )
        }


    }


}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeToDeletePlaylistTrackRow(
    canDownloadTrack: Boolean,
    trackId: Long,
    isDownloadingTrack: Boolean,
    isAnyDownloadInProgress: Boolean,
    isSwipeEnabled: Boolean,
    onDelete: () -> Unit,
    onDownload: () -> Unit,
    content: @Composable RowScope.() -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val dismissState = rememberSwipeToDismissBoxState(
        positionalThreshold = { totalDistance -> totalDistance * 0.6f },
        confirmValueChange = { true }
    )
    LaunchedEffect(trackId) {
        dismissState.snapTo(SwipeToDismissBoxValue.Settled)
    }

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd =
            isSwipeEnabled || dismissState.currentValue == SwipeToDismissBoxValue.StartToEnd,
        enableDismissFromEndToStart =
            isSwipeEnabled || dismissState.currentValue == SwipeToDismissBoxValue.EndToStart,
        backgroundContent = {
            val showDeleteBackground =
                dismissState.currentValue != SwipeToDismissBoxValue.Settled ||
                    dismissState.targetValue != SwipeToDismissBoxValue.Settled
            val dismissDirection = when {
                dismissState.targetValue == SwipeToDismissBoxValue.EndToStart ||
                    dismissState.currentValue == SwipeToDismissBoxValue.EndToStart -> {
                    SwipeToDismissBoxValue.EndToStart
                }

                dismissState.targetValue == SwipeToDismissBoxValue.StartToEnd ||
                    dismissState.currentValue == SwipeToDismissBoxValue.StartToEnd -> {
                    SwipeToDismissBoxValue.StartToEnd
                }

                else -> SwipeToDismissBoxValue.EndToStart
            }
            val isSwipingToStart = dismissDirection == SwipeToDismissBoxValue.EndToStart
            val alignment = if (isSwipingToStart) Alignment.CenterEnd else Alignment.CenterStart
            val backgroundColor = if (showDeleteBackground) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                Color.Transparent
            }

            Box(
                modifier = Modifier
                    .fillMaxSize(),
                contentAlignment = alignment
            ) {
                Surface(
                    color = backgroundColor,
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.fillMaxSize()
                ) {}

                if (showDeleteBackground) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                coroutineScope.launch {
                                    dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                                }
                            }
                        ) {
                            Icon(
                                imageVector = AppIcons.Close,
                                contentDescription = stringResource(Res.string.playlist_cancel_remove_track),
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        if (canDownloadTrack) {
                            IconButton(
                                onClick = {
                                    coroutineScope.launch {
                                        dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                                    }
                                    onDownload()
                                },
                                enabled = !isAnyDownloadInProgress
                            ) {
                                if (isDownloadingTrack) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                } else {
                                    Icon(
                                        imageVector = AppIcons.Download,
                                        contentDescription = stringResource(Res.string.playlist_download_track),
                                        tint = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = onDelete
                        ) {
                            Icon(
                                imageVector = AppIcons.Delete,
                                contentDescription = stringResource(Res.string.playlist_confirm_remove_track),
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }
        },
        content = content
    )
}

@Composable
private fun PlaylistTrackRow(
    index: Int,
    track: PlaylistTrack,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    onRowClick: () -> Unit,
    onPlayPauseClick: () -> Unit
) {
    val resolvedMetadata = remember(track) {
        resolveMusicMetadata(
            displayName = track.displayName,
            title = track.title,
            artist = track.artist
        )
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onRowClick),
        shape = MaterialTheme.shapes.extraLarge,
        color = if (isCurrentTrack) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = DPMedium, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(DPMedium),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${index + 1}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (isCurrentTrack) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
                Text(
                    text = artistTextOrUnknown(resolvedMetadata.artist),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            FilledTonalIconButton(
                onClick = onPlayPauseClick,
                shape = CircleShape,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = if (isPlaying) AppIcons.Pause else AppIcons.PlayArrow,
                    contentDescription = if (isPlaying) {
                        stringResource(Res.string.playlist_pause_track)
                    } else {
                        stringResource(Res.string.playlist_play_track)
                    }
                )
            }
        }
    }
}

@Composable
private fun PlaylistPlaybackFooter(
    enabled: Boolean,
    isShuffleEnabled: Boolean,
    isRepeatEnabled: Boolean,
    onShuffleToggle: () -> Unit,
    onRepeatToggle: () -> Unit
) {
    var activeFooterButton by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(activeFooterButton) {
        if (activeFooterButton == null) return@LaunchedEffect
        delay(FOOTER_POP_DURATION_MS)
        activeFooterButton = null
    }

    val bouncyFloatSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessLow
    )
    val bouncyDpSpring = spring<Dp>(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessLow
    )
    val shuffleScale by animateFloatAsState(
        targetValue = when {
            activeFooterButton == 0 -> FOOTER_PRESSED_SCALE
            activeFooterButton == 1 -> FOOTER_NEIGHBOR_SCALE
            else -> FOOTER_REST_SCALE
        },
        animationSpec = bouncyFloatSpring,
        label = "shuffleScale"
    )
    val repeatScale by animateFloatAsState(
        targetValue = when {
            activeFooterButton == 1 -> FOOTER_PRESSED_SCALE
            activeFooterButton == 0 -> FOOTER_NEIGHBOR_SCALE
            else -> FOOTER_REST_SCALE
        },
        animationSpec = bouncyFloatSpring,
        label = "repeatScale"
    )
    val shuffleOffsetX by animateDpAsState(
        targetValue = if (activeFooterButton == 1) (-3).dp else 0.dp,
        animationSpec = bouncyDpSpring,
        label = "shuffleOffsetX"
    )
    val repeatOffsetX by animateDpAsState(
        targetValue = if (activeFooterButton == 0) 3.dp else 0.dp,
        animationSpec = bouncyDpSpring,
        label = "repeatOffsetX"
    )


    val shuffleCorner by animateDpAsState(
        targetValue = if (isShuffleEnabled) 12.dp else 50.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "shuffleCorner"
    )

    val repeatCorner by animateDpAsState(
        targetValue = if (isRepeatEnabled) 12.dp else 50.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "repeatCorner"
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        FilledTonalButton(
            onClick = {
                activeFooterButton = 0
                onShuffleToggle()
            },
            shape = RoundedCornerShape(shuffleCorner),
            enabled = enabled,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = if (isShuffleEnabled) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
                contentColor = if (isShuffleEnabled) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            ),
            modifier = Modifier
                .offset(x = shuffleOffsetX)
                .graphicsLayer {
                    scaleX = shuffleScale
                    scaleY = shuffleScale
                }
        ) {
            Icon(
                imageVector = AppIcons.Shuffle,
                contentDescription = stringResource(Res.string.playlist_toggle_shuffle)
            )
            Spacer(modifier = Modifier.size(6.dp))
            Text(text = stringResource(Res.string.playlist_shuffle))
        }

        FilledTonalButton(
            onClick = {
                activeFooterButton = 1
                onRepeatToggle()
            },
            shape = RoundedCornerShape(repeatCorner),
            enabled = enabled,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = if (isRepeatEnabled) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
                contentColor = if (isRepeatEnabled) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            ),
            modifier = Modifier
                .offset(x = repeatOffsetX)
                .graphicsLayer {
                    scaleX = repeatScale
                    scaleY = repeatScale
                }
        ) {
            Icon(
                imageVector = AppIcons.Repeat,
                contentDescription = stringResource(Res.string.playlist_toggle_repeat)
            )
            Spacer(modifier = Modifier.size(6.dp))
            Text(text = stringResource(Res.string.playlist_repeat))
        }
    }
}
