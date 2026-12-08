package com.dino.message.profilefeature.presentation.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.presentation.component.UserBadgeIcon
import com.dino.message.corefeature.presentation.platform.PlatformImageOptions
import com.dino.message.corefeature.presentation.platform.SharedPlatformImage
import com.dino.message.corefeature.presentation.ui.dino.*
import com.dino.message.profilefeature.domain.model.Profile
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

@Composable
internal fun MobileProfileHeader(
    profile: Profile?,
    displayName: String,
    handle: String?,
    toolbarInset: Dp,
    identityModifier: Modifier = Modifier,
    actions: (@Composable (HazeState?) -> Unit)? = null,
    avatar: @Composable () -> Unit,
) {
    val backdrop = if (actions != null) rememberDinoGlassButtonBackdrop() else null
    Box(Modifier.fillMaxWidth()) {
        val background = Modifier.matchParentSize().then(if (backdrop == null) Modifier else Modifier.hazeSource(backdrop))
        MobileProfileBackdrop(profile?.profile_image_url, background)
        Column(Modifier.fillMaxWidth()) {
            Column(
                identityModifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = toolbarInset + 18.dp, bottom = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                avatar()
                Spacer(Modifier.height(6.dp))
                BasicText(
                    displayName,
                    Modifier.testTag("profile_expanded_title").semantics { heading() },
                    style = dinoTextStyle(DinoTextStyle.LargeTitle).copy(color = dinoSettings.text, textAlign = TextAlign.Center),
                )
                UserBadgeIcon(profile?.badge, size = 18.dp)
                if (handle != null) {
                    BasicText(handle, style = dinoTextStyle(DinoTextStyle.Detail).copy(
                        color = dinoSettings.secondary, textAlign = TextAlign.Center, textDirection = TextDirection.Ltr,
                    ))
                }
            }
            if (actions != null) Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                profile?.bio?.takeIf(String::isNotBlank)?.let { bio ->
                    BasicText(bio, Modifier.fillMaxWidth(), style = dinoTextStyle().copy(
                        color = dinoSettings.text, textAlign = TextAlign.Center,
                    ))
                }
                actions(backdrop)
            }
        }
    }
}

@Composable
private fun MobileProfileBackdrop(imageUrl: String?, modifier: Modifier) {
    val colors = dinoSettings
    val mode = LocalDinoBackdropMode.current
    val useImage = mode == DinoBackdropMode.Masked || mode == DinoBackdropMode.Progressive
    val image = imageUrl?.takeIf { useImage && it.isNotBlank() }
    Box(modifier.clipToBounds().background(Brush.verticalGradient(listOf(
        colors.accent.copy(alpha = 0.18f), colors.background,
    )))) {
        if (image != null) {
            SharedPlatformImage(
                source = image,
                contentDescription = null,
                modifier = Modifier.matchParentSize().blur(24.dp, BlurredEdgeTreatment.Rectangle),
                contentScale = ContentScale.Crop,
                options = PlatformImageOptions(
                    memoryCacheKey = "$image#profile-backdrop",
                    enableMemoryCache = true,
                    enableDiskCache = true,
                    sizePx = 448,
                ),
            )
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                0f to colors.background.copy(alpha = 0.46f),
                0.40f to colors.background.copy(alpha = 0.60f),
                0.74f to colors.background.copy(alpha = 0.95f),
                1f to colors.background,
            )))
        }
    }
}
