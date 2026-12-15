package com.dino.message.threadfeature.presentation.component

import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.*
import com.dino.message.corefeature.presentation.ui.dino.DinoGlassIconButton
import com.dino.message.corefeature.presentation.ui.dino.DinoGlassRole
import com.dino.message.corefeature.presentation.ui.dino.DinoGlassSpec
import com.dino.message.corefeature.presentation.ui.dino.DinoPressableGlass
import com.dino.message.corefeature.presentation.ui.dino.dinoGlassSource
import com.dino.message.corefeature.presentation.ui.dino.DinoBackdropMode
import com.dino.message.corefeature.presentation.ui.dino.LocalDinoBackdropMode
import com.dino.message.corefeature.presentation.ui.dino.dinoSettings
import com.dino.message.corefeature.presentation.ui.dino.dinoReduceMotion
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeSourceRetention
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.GlassReducedMotionPolicy
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.rememberHazeState
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MobilePostCardActions(
    selectedVote: Long,
    onUpvote: (() -> Unit)?,
    onDownvote: (() -> Unit)?,
    onComments: (() -> Unit)?,
    onQuote: (() -> Unit)?,
    onShare: (() -> Unit)?,
) {
    val hasFeedback = onUpvote != null || onDownvote != null || onComments != null
    val hasSharing = onQuote != null || onShare != null
    if (!hasFeedback && !hasSharing) return

    val backdrop = when (LocalDinoBackdropMode.current) {
        DinoBackdropMode.Masked, DinoBackdropMode.Progressive -> rememberHazeState()
        DinoBackdropMode.Opaque, DinoBackdropMode.Tinted -> null
    }
    val colors = dinoSettings
    Box(Modifier.fillMaxWidth()) {
        if (backdrop != null) {
            Box(Modifier.matchParentSize().dinoGlassSource(backdrop).background(colors.surface))
        }
        Layout(
            modifier = Modifier.fillMaxWidth().testTag("glass_post_actions"),
            content = {
                if (hasFeedback) PostActionCapsule(backdrop) { interactions ->
                    if (onUpvote != null) PostAction(Res.string.post_upvote, Res.drawable.ic_like_filled, onUpvote, interactions, selectedVote == 1L)
                    if (onDownvote != null) PostAction(Res.string.post_downvote, Res.drawable.ic_dislike_filled, onDownvote, interactions, selectedVote == -1L)
                    if (onComments != null) PostAction(Res.string.comments, Res.drawable.ic_commets_filled, onComments, interactions)
                }
                if (hasSharing) PostActionCapsule(backdrop) { interactions ->
                    if (onQuote != null) PostAction(Res.string.quote_post, Res.drawable.ic_quote_post_filled, onQuote, interactions)
                    if (onShare != null) PostAction(Res.string.share_post, Res.drawable.ic_send_filled, onShare, interactions)
                }
            },
        ) { measurables, constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val feedback = if (hasFeedback) measurables.first().measure(loose) else null
            val sharing = if (hasSharing) measurables.last().measure(loose) else null
            val gap = 8.dp.roundToPx()
            val naturalWidth = (feedback?.width ?: 0) + (sharing?.width ?: 0) +
                if (feedback != null && sharing != null) gap else 0
            val width = if (constraints.hasBoundedWidth) constraints.maxWidth
                else maxOf(constraints.minWidth, naturalWidth)
            val stacked = feedback != null && sharing != null && feedback.width + gap + sharing.width > width
            val feedbackHeight = feedback?.height ?: 0
            val sharingHeight = sharing?.height ?: 0
            val height = if (stacked) feedbackHeight + gap + sharingHeight else maxOf(feedbackHeight, sharingHeight)
            layout(width, height) {
                feedback?.placeRelative(0, if (stacked) 0 else (height - feedbackHeight) / 2)
                sharing?.placeRelative(
                    width - sharing.width,
                    if (stacked) feedbackHeight + gap else (height - sharingHeight) / 2,
                )
            }
        }
    }
}

@Composable
private fun PostActionCapsule(
    backdrop: HazeState?,
    content: @Composable RowScope.(MutableInteractionSource?) -> Unit,
) {
    val colors = dinoSettings
    val interactions = if (backdrop != null) remember { MutableInteractionSource() } else null
    val reduceMotion = dinoReduceMotion()
    val glassTint = colors.surface.copy(alpha = if (colors.surface.luminance() < .5f) .24f else .18f)
    val surface = if (backdrop == null) {
        Modifier.background(colors.background, CircleShape).border(1.dp, colors.divider, CircleShape)
    } else {
        val input = remember(backdrop) {
            HazeInput.Sources(backdrop, retention = HazeSourceRetention.ClearWhenUnavailable)
        }
        val style = remember(colors) {
            val dark = colors.surface.luminance() < 0.5f
            GlassStyle.regular.then {
                shape(CircleShape)
                backgroundColor(colors.surface)
                tint(glassTint)
                fallbackColor(colors.background)
                optics {
                    copy(
                        blurRadius = OpticalSizeValue.Fixed(9.dp),
                        refractionStrength = 0.52f,
                        refractionDisplacement = 10.dp,
                    )
                }
                specularIntensity(0.68f)
                rimHighlight(if (dark) 0.48f else 0.78f, 1.4.dp, 0.68f)
                pressed {
                    val response = spring<Float>(dampingRatio = 0.75f, stiffness = 228f)
                    animate(response, response) {
                        lightingIntensity(0.40f)
                        scale(1.035f, 1.055f)
                    }
                }
            }
        }
        Modifier.hazeGlass(
            input = input,
            style = style,
            performanceMode = HazePerformanceMode.Performance,
            interactionSource = interactions,
            interactionReducedMotionPolicy = if (reduceMotion) GlassReducedMotionPolicy.Reduced
                else GlassReducedMotionPolicy.System,
        )
    }
    DinoPressableGlass(
        DinoGlassSpec(backdrop, CircleShape, glassTint, DinoGlassRole.Button, surface,
            pressed = interactions?.collectIsPressedAsState()?.value == true, solidBackdrop = colors.surface),
        Modifier, reduceMotion, postAction = true,
    ) { material ->
        Row(material.padding(horizontal = 3.dp, vertical = 1.dp)) { content(interactions) }
    }
}

@Composable
private fun PostAction(
    label: StringResource,
    icon: DrawableResource,
    onClick: () -> Unit,
    groupInteractions: MutableInteractionSource?,
    voted: Boolean? = null,
) {
    val colors = dinoSettings
    DinoGlassIconButton(
        label = stringResource(label),
        onClick = onClick,
        glass = if (voted == true) Modifier.background(colors.accent.copy(alpha = 0.20f), CircleShape)
            else Modifier,
        modifier = if (voted == null) Modifier else Modifier.semantics { selected = voted },
        liquidPress = true,
        compactPress = true,
        groupInteractions = groupInteractions,
    ) {
        Image(
            painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            colorFilter = ColorFilter.tint(if (voted == true) colors.accent else colors.secondary),
        )
    }
}
