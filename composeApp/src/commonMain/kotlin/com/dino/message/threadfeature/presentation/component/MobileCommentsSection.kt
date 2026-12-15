package com.dino.message.threadfeature.presentation.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.scale
import androidx.compose.ui.semantics.selected

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.*
import com.dino.message.corefeature.presentation.component.UserBadgeIcon
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.ui.dino.*
import com.dino.message.corefeature.presentation.util.LocalRelativeTimeFormatter
import com.dino.message.corefeature.presentation.util.rememberSharedLayoutDirection
import com.dino.message.profilefeature.presentation.component.ProfileAvatarMedia
import com.dino.message.reportfeature.presentation.screen.LocalSafetyControls
import com.dino.message.reportfeature.presentation.screen.SafetyTarget
import com.dino.message.threadfeature.domain.model.Comment
import com.dino.message.threadfeature.presentation.viewmodel.ThreadCommentsViewModel
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private data class VisibleComment(val comment: Comment, val depth: Int, val endsThread: Boolean)

private fun visibleComments(roots: List<Comment>, expanded: Map<Long, Boolean>): List<VisibleComment> = buildList {
    fun append(comment: Comment, depth: Int, endsThread: Boolean) {
        val replies = comment.replies.takeIf { expanded[comment.id] == true }.orEmpty()
        add(VisibleComment(comment, depth, endsThread && replies.isEmpty()))
        replies.forEachIndexed { index, reply ->
            append(reply, depth + 1, endsThread && index == replies.lastIndex)
        }
    }
    roots.filter { it.parent_id == null }.forEach { append(it, 0, true) }
}

@Composable
internal fun MobileCommentsSection(
    viewModel: ThreadCommentsViewModel,
    modifier: Modifier = Modifier,
    sheetPadding: PaddingValues? = null,
) {
    val loading by viewModel.isCommentsLoading.collectAsState()
    val sending by viewModel.isCommentSending.collectAsState()
    val deleting by viewModel.isCommentDeleting.collectAsState()
    val hasMore by viewModel.hasMoreComments.collectAsState()
    val error by viewModel.error.collectAsState()
    val expanded = remember(viewModel) { mutableStateMapOf<Long, Boolean>() }
    val rows = visibleComments(viewModel.comments, expanded)
    var reply by remember(viewModel) { mutableStateOf<Comment?>(null) }
    var delete by remember(viewModel) { mutableStateOf<Comment?>(null) }
    val haze = rememberDinoGlassButtonBackdrop()
    val safety = LocalSafetyControls.current
    val inSheet = sheetPadding != null
    val reduceMotion = dinoReduceMotion()

    val composer: @Composable (Comment?) -> Unit = { target ->
        CommentDock(
            target = target,
            draft = target?.let { viewModel.replyDraft(it.id) } ?: viewModel.commentDraft.value,
            sending = sending,
            haze = haze,
            inSheet = inSheet,
            onEdit = { text ->
                if (target == null) viewModel.commentDraft.value = text
                else viewModel.onReplyDraftChanged(target.id, text)
            },
            onCancel = { reply = null },
            onSend = {
                viewModel.submitComment(target?.id) {
                    if (target != null) {
                        expanded[target.id] = true
                        if (reply?.id == target.id) reply = null
                    }
                }
            },
        )
    }

    val row: @Composable (VisibleComment) -> Unit = { item ->
        val comment = item.comment
        CommentCard(
            item = item,
            selectedVote = viewModel.selectedCommentVote(comment.id),
            expanded = expanded[comment.id] == true,
            menuActions = buildList {
                add(PostCardMenuAction(Res.string.reply, AppIcons.Reply, { reply = comment }))
                if (safety?.canReport(comment.author.username) == true) {
                    add(PostCardMenuAction(Res.string.safety_report, AppIcons.WarningAmber, {
                        safety.report(SafetyTarget("comment", comment.id.toString(), comment.author.username))
                    }))
                }
                if (viewModel.canDeleteComment(comment)) {
                    add(PostCardMenuAction(Res.string.delete, AppIcons.Delete, { delete = comment },
                        destructive = true, enabled = !deleting,
                    ))
                }
            },
            onAuthor = { viewModel.openUserProfile(comment.author.username) },
            onVote = { viewModel.voteComment(comment.id, it) },
            onReply = { reply = comment },
            onToggle = { expanded[comment.id] = expanded[comment.id] != true },
        )
        if (!inSheet) {
            val showReply = reply?.id == comment.id
            if (reduceMotion) {
                if (showReply) composer(comment)
            } else {
                AnimatedVisibility(
                    visible = showReply,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) { composer(comment) }
            }
        }
    }

    val status: @Composable () -> Unit = {
        error?.let { DinoStatus(it, error = true) }
        when {
            loading -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                DinoProgress()
            }
            rows.isEmpty() && error == null -> Column(
                Modifier.fillMaxWidth().padding(vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DinoIcon(AppIcons.Reply, tint = dinoSettings.accent)
                DinoText(stringResource(Res.string.comments_empty_title), style = DinoTextStyle.Title)
                DinoText(stringResource(Res.string.comments_empty_subtitle), color = dinoSettings.secondary)
            }
        }
        if (!loading && (hasMore && rows.isNotEmpty() || error != null)) {
            DinoButton(
                text = stringResource(if (error != null) Res.string.retry else Res.string.comments_load_more),
                onClick = {
                    if (rows.isEmpty() || !hasMore) viewModel.refreshComments() else viewModel.loadMoreComments()
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (sheetPadding != null) {
        val direction = LocalLayoutDirection.current
        var footerPx by remember { mutableIntStateOf(0) }
        val footerHeight = with(LocalDensity.current) { footerPx.toDp() }
        Box(modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().conversationToolbarBackdropSource(haze),
                contentPadding = PaddingValues(
                    start = sheetPadding.calculateStartPadding(direction),
                    end = sheetPadding.calculateEndPadding(direction),
                    top = sheetPadding.calculateTopPadding(),
                    bottom = footerHeight + 8.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(rows, key = { it.comment.id }) { row(it) }
                item("comment_status") { status() }
            }
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { footerPx = it.height }) {
                DinoToolbarBackdrop(haze, Modifier.matchParentSize(), bottomEdge = true)
                Column(
                    Modifier.padding(horizontal = 16.dp).navigationBarsPadding().padding(vertical = 8.dp),
                ) { composer(reply) }
            }
        }
    } else {
        Column(modifier.conversationToolbarBackdropSource(haze), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DinoText(
                stringResource(Res.string.comments),
                Modifier.semantics { heading() },
                DinoTextStyle.Title,
            )
            composer(null)
            rows.forEach { item -> key(item.comment.id) { row(item) } }
            status()
        }
    }

    delete?.let { comment ->
        val dismiss = { delete = null }
        DinoSettingsAlert(
            title = stringResource(Res.string.delete_comment_title),
            onDismiss = dismiss,
            backdrop = haze,
            backedSurface = true,
            actions = listOf(
                DinoAlertAction(stringResource(Res.string.delete), {
                    viewModel.deleteOwnComment(comment.id)
                    if (reply?.id == comment.id) reply = null
                    dismiss()
                }, DinoAlertRole.Destructive, enabled = !deleting),
                DinoAlertAction(stringResource(Res.string.cancel), dismiss, DinoAlertRole.Cancel),
            ),
        ) {}
    }
}

@Composable
private fun CommentCard(
    item: VisibleComment,
    selectedVote: Long,
    expanded: Boolean,
    menuActions: List<PostCardMenuAction>,
    onAuthor: () -> Unit,
    onVote: (Long) -> Unit,
    onReply: () -> Unit,
    onToggle: () -> Unit,
) {
    val comment = item.comment
    val colors = dinoSettings
    val name = comment.author.name?.takeIf { it.isNotBlank() } ?: comment.author.username
    Row(Modifier.fillMaxWidth().padding(start = (item.depth.coerceAtMost(3) * 10).dp, bottom = if (item.endsThread) 8.dp else 0.dp)) {
        if (item.depth > 0) {
            Spacer(Modifier.width(2.dp).height(42.dp).background(colors.divider))
            Spacer(Modifier.width(6.dp))
        }
        Box(Modifier.weight(1f)) {
            DinoGroup {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f).clickable(onClick = onAuthor).heightIn(min = 48.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ProfileAvatarMedia(
                                modifier = Modifier.size(36.dp),
                                profileImageUrl = comment.author.profile_image_url,
                                badge = comment.author.badge,
                                profileImageShape = comment.author.profile_image_shape,
                                profileVideoUrl = null,
                            )
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextLine(name, Modifier.weight(1f, fill = false))
                                    UserBadgeIcon(comment.author.badge, size = 14.dp)
                                }
                                DinoText(LocalRelativeTimeFormatter.current(comment.created_at), style = DinoTextStyle.Detail, color = colors.secondary)
                            }
                        }
                        CardMoreButton(
                            comment.id, menuActions, Res.string.comments_actions,
                            "glass_comment_more_${comment.id}", "glass_comment_menu",
                        )
                    }
                    CompositionLocalProvider(LocalLayoutDirection provides rememberSharedLayoutDirection(comment.text)) {
                        DinoText(comment.text, Modifier.fillMaxWidth().padding(vertical = 4.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        for (vote in listOf(1L, -1L)) {
                            val label = stringResource(if (vote == 1L) Res.string.comments_upvote else Res.string.comments_downvote)
                            val interactions = remember(vote) { MutableInteractionSource() }
                            val focused by interactions.collectIsFocusedAsState()
                            val pressed = dinoPressFeedback(interactions, enabled = true)
                            val reduceMotion = dinoReduceMotion()
                            val chosen = selectedVote == vote
                            val tint by animateColorAsState(
                                if (chosen) colors.accent else colors.secondary,
                                if (reduceMotion) snap() else spring(),
                                label = "comment vote tint",
                            )
                            val pressScale by animateFloatAsState(
                                if (pressed && !reduceMotion) 0.78f else 1f,
                                spring(dampingRatio = 0.67f, stiffness = 520f),
                                label = "comment vote press",
                            )
                            val confirmation = remember { Animatable(1f) }
                            var previous by remember { mutableStateOf(chosen) }
                            LaunchedEffect(chosen, reduceMotion) {
                                val newlyChosen = chosen && !previous
                                previous = chosen
                                if (newlyChosen && !reduceMotion) {
                                    confirmation.snapTo(1.34f)
                                    confirmation.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 380f))
                                } else {
                                    confirmation.snapTo(1f)
                                }
                            }
                            IconButton(
                                onClick = { onVote(vote) },
                                interactionSource = interactions,
                                modifier = Modifier.semantics { selected = chosen }
                                    .then(if (focused) Modifier.border(2.dp, colors.accent, CircleShape) else Modifier),
                            ) {
                                Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                                    if (pressed) {
                                        DinoGlassSurface(solidControlGlass(colors.surface).copy(pressed = true), Modifier.matchParentSize())
                                    }
                                    Icon(
                                        painterResource(if (vote == 1L) Res.drawable.ic_like_filled else Res.drawable.ic_dislike_filled),
                                        contentDescription = label,
                                        tint = tint,
                                        modifier = Modifier.size(18.dp).scale(pressScale * confirmation.value),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        DinoButton(stringResource(Res.string.reply), onReply)
                    }
                    if (comment.replies.isNotEmpty()) {
                        DinoButton(
                            stringResource(if (expanded) Res.string.comments_hide_replies else Res.string.comments_show_more, comment.replies.size),
                            onToggle,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TextLine(text: String, modifier: Modifier = Modifier) {
    androidx.compose.foundation.text.BasicText(
        text, modifier, style = dinoTextStyle(DinoTextStyle.Label).copy(color = dinoSettings.text),
        maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun CommentDock(
    target: Comment?,
    draft: String,
    sending: Boolean,
    haze: HazeState?,
    inSheet: Boolean,
    onEdit: (String) -> Unit,
    onCancel: () -> Unit,
    onSend: () -> Unit,
) {
    val colors = dinoSettings
    val focus = remember { FocusRequester() }
    val bringIntoView = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    LaunchedEffect(focused, ime, density) {
        if (focused) {
            snapshotFlow { ime.getBottom(density) }.collectLatest {
                withFrameNanos { }
                bringIntoView.bringIntoView()
            }
        }
    }
    LaunchedEffect(target?.id) { if (target != null) focus.requestFocus() }
    val placeholder = stringResource(if (target == null) Res.string.comments_write_placeholder else Res.string.notification_write_reply)
    val reduceMotion = dinoReduceMotion()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var lastTarget by remember { mutableStateOf(target) }
    SideEffect { if (target != null) lastTarget = target }
    val banner: @Composable (Comment) -> Unit = { comment ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextLine(stringResource(Res.string.comments_replying_to, comment.author.username), Modifier.weight(1f))
            IconButton(
                enabled = target != null,
                onClick = {
                    focusManager.clearFocus()
                    keyboard?.hide()
                    onCancel()
                },
            ) {
                Icon(AppIcons.Close, stringResource(Res.string.cancel), tint = colors.secondary)
            }
        }
    }
    Column {
        if (reduceMotion) {
            target?.let { banner(it) }
        } else {
            AnimatedVisibility(
                visible = target != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) { (target ?: lastTarget)?.let { banner(it) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                DinoComposerMaterial(
                    Modifier.matchParentSize(), backdrop = haze.takeIf { inSheet },
                    solidBackdrop = colors.background.takeUnless { inSheet },
                )
                BasicTextField(
                    value = draft,
                    onValueChange = onEdit,
                    enabled = !sending,
                    maxLines = 4,
                    textStyle = dinoTextStyle().copy(color = colors.text),
                    cursorBrush = SolidColor(colors.accent),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus)
                        .onFocusChanged { focused = it.isFocused }
                        .bringIntoViewRequester(bringIntoView).heightIn(min = 48.dp)
                        .clip(ContinuousRoundedCornerShape(24.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .semantics { contentDescription = placeholder },
                    decorationBox = { inner ->
                        Box {
                            if (draft.isEmpty()) DinoText(placeholder, color = colors.secondary)
                            inner()
                        }
                    },
                )
            }
            DinoGlassIconButton(
                label = stringResource(if (target == null) Res.string.send else Res.string.send_reply),
                onClick = onSend,
                material = if (inSheet) dinoToolbarControlGlass(haze) else solidControlGlass(colors.background),
                enabled = draft.isNotBlank() && !sending,
            ) {
                if (sending) DinoProgress() else Icon(
                    painterResource(Res.drawable.ic_send_filled), null, tint = colors.accent,
                )
            }
        }
    }
}
