package com.dino.message.threadfeature.presentation.component

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.platform.LocalPlatformUiEffect
import kotlinx.coroutines.CancellationException
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.download_media
import com.dino.message.composeapp.generated.resources.close
import com.dino.message.composeapp.generated.resources.save_failed
import com.dino.message.composeapp.generated.resources.saved_to_gallery
import com.dino.message.corefeature.presentation.platform.PlatformImageOptions
import com.dino.message.corefeature.presentation.platform.SharedPlatformImage
import com.dino.message.threadfeature.domain.model.PostMedia
import kotlinx.coroutines.launch
import com.dino.message.corefeature.presentation.icons.AppIcons

@Composable
fun PostMediaViewerDialog(
    mediaItems: List<PostMedia>,
    initialIndex: Int,
    canDownloadMedia: Boolean,
    onDismiss: () -> Unit
) {
    if (mediaItems.isEmpty()) return

    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, mediaItems.lastIndex),
        pageCount = { mediaItems.size }
    )
    val thumbnailListState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val saveMedia = LocalPostGallerySaver.current
    val uiEffect = LocalPlatformUiEffect.current
    val savedMessage = stringResource(Res.string.saved_to_gallery)
    val saveFailedMessage = stringResource(Res.string.save_failed)

    LaunchedEffect(pagerState.currentPage) {
        thumbnailListState.animateScrollToItem(
            index = pagerState.currentPage,
            scrollOffset = 0
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                key = { mediaItems[it].id }
            ) { page ->
                val item = mediaItems[page]
                val isVideo = item.mime_type.startsWith("video/", ignoreCase = true)

                if (isVideo) {
                    FullScreenVideoPlayer(
                        url = item.url,
                        isCurrentPage = pagerState.currentPage == page,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    FullScreenImage(
                        url = item.url,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (canDownloadMedia) {
                    IconButton(
                        onClick = {
                            val currentItem = mediaItems[pagerState.currentPage]
                            scope.launch {
                                val saved = try {
                                    saveMedia.save(currentItem)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    false
                                }
                                uiEffect.showToast(if (saved) savedMessage else saveFailedMessage)
                            }
                        },
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = Color.Black.copy(alpha = 0.5f)
                        )
                    ) {
                        Icon(
                            imageVector = AppIcons.Download,
                            contentDescription = stringResource(Res.string.download_media),
                            tint = Color.White
                        )
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = Color.Black.copy(alpha = 0.5f)
                    )
                ) {
                    Icon(
                        imageVector = AppIcons.Close,
                        contentDescription = stringResource(Res.string.close),
                        tint = Color.White
                    )
                }
            }

            Text(
                text = "${pagerState.currentPage + 1} / ${mediaItems.size}",
                color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 24.dp)
                    .background(
                        Color.Black.copy(alpha = 0.4f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            )

            if (mediaItems.size > 1) {
                LazyRow(
                    state = thumbnailListState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.5f))
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(
                        6.dp,
                        Alignment.CenterHorizontally
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    itemsIndexed(
                        items = mediaItems,
                        key = { _, item -> item.id }
                    ) { index, item ->
                        val isActive = pagerState.currentPage == index
                        val borderWidth by animateDpAsState(
                            targetValue = if (isActive) 2.dp else 0.dp,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "thumb-border"
                        )

                        ThumbnailItem(
                            item = item,
                            borderWidth = borderWidth,
                            onClick = {
                                scope.launch { pagerState.animateScrollToPage(index) }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ThumbnailItem(
    item: PostMedia,
    borderWidth: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit
) {
    val isVideo = item.mime_type.startsWith("video/", ignoreCase = true)
    SharedPlatformImage(
        source = item.url,
        options = PlatformImageOptions(crossfade = true, videoFrameMillis = if (isVideo) 0L else null, sizePx = 120),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(6.dp))
            .then(
                if (borderWidth > 0.dp) {
                    Modifier.border(
                        borderWidth,
                        Color.White,
                        RoundedCornerShape(6.dp)
                    )
                } else Modifier
            )
            .clickable(onClick = onClick)
    )
}

@Composable
private fun FullScreenImage(
    url: String,
    modifier: Modifier = Modifier
) {
    SharedPlatformImage(
        source = url,
        options = PlatformImageOptions(crossfade = true),
        contentDescription = "Full-screen image",
        contentScale = ContentScale.Fit,
        modifier = modifier
    )
}

@Composable
private fun FullScreenVideoPlayer(
    url: String,
    isCurrentPage: Boolean,
    modifier: Modifier = Modifier
) {
    LocalMobileVideoSurface.current(
        MobileVideoRequest(
            source = url,
            paused = !isCurrentPage,
            controls = true,
            pauseCompetingAudio = isCurrentPage,
        ),
        modifier,
    )
}
