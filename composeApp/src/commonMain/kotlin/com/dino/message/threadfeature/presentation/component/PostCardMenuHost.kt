package com.dino.message.threadfeature.presentation.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.post_actions
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.ui.dino.*
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal data class PostCardMenuAction(
    val label: StringResource,
    val icon: ImageVector,
    val onClick: () -> Unit,
    val destructive: Boolean = false,
)

internal class PostCardMenuState {
    class Entry(
        val owner: Any,
        val anchor: Rect,
        val actions: State<List<PostCardMenuAction>>,
    )

    var entry by mutableStateOf<Entry?>(null)
        private set
    var expanded by mutableStateOf(false)
        private set
    var ready by mutableStateOf(false)
        private set
    private var selectedAction: (() -> Unit)? = null

    fun open(owner: Any, anchor: Rect, actions: State<List<PostCardMenuAction>>) {
        ready = false
        selectedAction = null
        entry = Entry(owner, anchor, actions)
        expanded = true
    }

    fun prepare(owner: Any) {
        if (expanded && entry?.owner === owner) ready = true
    }

    fun update(owner: Any, anchor: Rect) {
        val current = entry?.takeIf { it.owner === owner } ?: return
        if (anchor.isEmpty) dismiss() else if (current.anchor != anchor) {
            entry = Entry(owner, anchor, current.actions)
        }
    }

    fun dismiss(owner: Any? = null) {
        if (owner == null || entry?.owner === owner) expanded = false
    }

    fun select(action: () -> Unit) {
        if (!expanded) return
        selectedAction = action
        dismiss()
    }

    fun finishClosing() {
        if (expanded) return
        val action = selectedAction
        selectedAction = null
        ready = false
        entry = null
        action?.invoke()
    }
}

internal val LocalPostCardMenu = staticCompositionLocalOf<PostCardMenuState?> { null }

@Composable
internal fun PostCardMenuHost(content: @Composable () -> Unit) {
    val menu = remember { PostCardMenuState() }
    val mode = LocalDinoBackdropMode.current
    val haze = rememberHazeState()
    val entry = menu.entry
    val capture = entry != null && (mode == DinoBackdropMode.Masked || mode == DinoBackdropMode.Progressive)
    LaunchedEffect(entry?.owner, menu.expanded) {
        if (menu.expanded && entry != null) {
            if (capture) {
                // Attach the screen source before showing the trigger-sized glass lens.
                withFrameNanos { }
                withFrameNanos { }
            }
            menu.prepare(entry.owner)
        } else if (!menu.ready) {
            menu.finishClosing()
        }
    }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().then(if (capture) Modifier.hazeSource(haze) else Modifier)) {
            CompositionLocalProvider(LocalPostCardMenu provides menu, content = content)
        }
        if (entry != null && menu.ready) {
            val actions = entry.actions.value
            DinoCascadingGlassMenu(
                expanded = menu.expanded,
                anchor = entry.anchor,
                title = stringResource(Res.string.post_actions),
                haze = haze.takeIf { capture },
                itemCount = actions.size,
                onDismiss = { menu.dismiss() },
                onClosed = menu::finishClosing,
                modifier = Modifier.testTag("glass_post_menu"),
                anchorIcon = { PostMoreIcon() },
            ) { index, enabled ->
                val action = actions[index]
                DinoMenuAction(
                    label = stringResource(action.label),
                    icon = action.icon,
                    destructive = action.destructive,
                    enabled = enabled,
                    onClick = { menu.select(action.onClick) },
                )
            }
        }
    }
}

@Composable
internal fun PostCardMenuButton(postId: Long, actions: List<PostCardMenuAction>) {
    val menu = LocalPostCardMenu.current ?: return
    val owner = remember(postId) { Any() }
    val currentActions = rememberUpdatedState(actions)
    var anchor by remember(owner) { mutableStateOf(Rect.Zero) }
    DisposableEffect(menu, owner) {
        onDispose { menu.dismiss(owner) }
    }
    DinoGlassIconButton(
        label = stringResource(Res.string.post_actions),
        onClick = { if (!anchor.isEmpty) menu.open(owner, anchor, currentActions) },
        glass = Modifier.background(dinoSettings.background, CircleShape)
            .border(1.dp, dinoSettings.divider, CircleShape),
        modifier = Modifier.testTag("glass_post_more_$postId")
            .graphicsLayer { alpha = if (menu.ready && menu.entry?.owner === owner) 0f else 1f }
            .onGloballyPositioned {
                anchor = it.boundsInRoot()
                menu.update(owner, anchor)
            },
        liquidPress = true,
    ) {
        PostMoreIcon()
    }
}

@Composable
private fun PostMoreIcon() = DinoIcon(AppIcons.MoreVert, Modifier.rotate(90f), dinoSettings.accent)
