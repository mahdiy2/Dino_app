package com.dino.message.chatfeature.presentation.screen

import com.dino.message.chatfeature.presentation.component.rememberConversationDraft
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.imePadding
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.style.TextOverflow
import com.dino.message.composeapp.generated.resources.chat_actions
import com.dino.message.corefeature.presentation.ui.dino.*

import com.dino.message.reportfeature.presentation.screen.LocalSafetyControls
import com.dino.message.reportfeature.presentation.screen.SafetyTarget
import com.dino.message.composeapp.generated.resources.safety_report
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import org.jetbrains.compose.resources.stringResource
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.corefeature.presentation.navigation.PhoneMessagingUnavailableBar
import com.dino.message.composeapp.generated.resources.change_key
import com.dino.message.composeapp.generated.resources.retry
import com.dino.message.composeapp.generated.resources.chat_media_permission_required
import com.dino.message.composeapp.generated.resources.microphone_permission_required
import com.dino.message.composeapp.generated.resources.follow_required_title
import com.dino.message.composeapp.generated.resources.follow_required_message
import com.dino.message.composeapp.generated.resources.follow
import com.dino.message.composeapp.generated.resources.cancel
import com.dino.message.composeapp.generated.resources.chat_unavailable_title
import com.dino.message.composeapp.generated.resources.chat_blocked_message
import com.dino.message.composeapp.generated.resources.ok_upper
import com.dino.message.composeapp.generated.resources.copy
import com.dino.message.composeapp.generated.resources.message
import com.dino.message.composeapp.generated.resources.copied_to_clipboard
import com.dino.message.composeapp.generated.resources.nothing_to_copy
import com.dino.message.composeapp.generated.resources.delete
import com.dino.message.composeapp.generated.resources.delete_message_title
import com.dino.message.composeapp.generated.resources.delete_message_body_both_sides
import com.dino.message.composeapp.generated.resources.for_both_sides
import com.dino.message.composeapp.generated.resources.only_for_me
import com.dino.message.composeapp.generated.resources.online
import com.dino.message.composeapp.generated.resources.offline
import com.dino.message.composeapp.generated.resources.reset_encryption_key
import com.dino.message.composeapp.generated.resources.clear
import com.dino.message.composeapp.generated.resources.back
import com.dino.message.composeapp.generated.resources.failed_to_load_encryption_key
import com.dino.message.composeapp.generated.resources.socket_debug_log
import com.dino.message.composeapp.generated.resources.copy_all
import com.dino.message.composeapp.generated.resources.close
import com.dino.message.composeapp.generated.resources.no_events_yet
import com.dino.message.composeapp.generated.resources.unknown_time
import com.dino.message.corefeature.presentation.component.UserBadgeIcon
import com.dino.message.corefeature.presentation.platform.LocalPlatformUiEffect
import com.dino.message.corefeature.presentation.util.rememberSharedLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder
import com.dino.message.chatfeature.domain.model.MessageDeliveryStatus
import com.dino.message.chatfeature.domain.util.decodeMessageReactions
import com.dino.message.chatfeature.presentation.component.ChatScreenBottomAppBar
import com.dino.message.chatfeature.presentation.component.ChatSurface
import com.dino.message.chatfeature.presentation.component.MessageReactionSummaryRow
import com.dino.message.chatfeature.presentation.component.MediaViewerDialog
import com.dino.message.chatfeature.domain.model.MessageEntity
import com.dino.message.chatfeature.presentation.component.ChatContainer
import com.dino.message.chatfeature.presentation.viewmodel.ChatViewModel
import com.dino.message.profilefeature.presentation.component.ProfileAvatarMedia
import com.dino.message.threadfeature.presentation.component.NowPlayingTopBarRow
import kotlin.math.min
import com.dino.message.corefeature.presentation.icons.AppIcons
import androidx.compose.ui.platform.LocalWindowInfo
import com.dino.message.corefeature.domain.upload.UploadMediaCategory
import com.dino.message.chatfeature.presentation.component.LocalMobileConversationPlatform
import com.dino.message.chatfeature.presentation.component.LocalMicrophonePermission
import com.dino.message.threadfeature.presentation.music.LocalMediaPlaybackController

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    chatId: String,
    displayName: String? = null,
    badge: String? = null,
    profileImageUrl: String? = null,
    profileImageShape: String? = null,
    profileVideoUrl: String? = null,
    encryptedMessagingReady: Boolean = true
) {
    val viewModel = rememberStateHolder(ChatViewModel::class, chatId, parameters = listOf(chatId))
    val isPeerOnline by viewModel.isPeerOnline.collectAsState()
    val isUploading by viewModel.isUploading.collectAsState()
    val isLoadingOlderHistory by viewModel.isLoadingOlderHistory.collectAsState()
    val canLoadOlderHistory by viewModel.canLoadOlderHistory.collectAsState()
    val uploadError by viewModel.uploadError.collectAsState()
    val messages by viewModel.messages.collectAsState()
    val submissions by viewModel.submissions.collectAsState(emptyList())
    var discardId by remember(viewModel) { mutableStateOf<String?>(null) }
    val discardItem = submissions.firstOrNull { it.queueId == discardId }
    if (discardItem != null) {
        com.dino.message.chatfeature.presentation.component.ConfirmDiscardSubmission(
            dismiss = { discardId = null },
            discard = { discardId = null; viewModel.resolveSubmission(discardItem, true) },
        )
    }
    val messageDeliveryStatuses by viewModel.messageDeliveryStatuses.collectAsState()
    val isPublicKeyLoading by viewModel.isPublicKeyLoading.collectAsState()
    val publicKeyError by viewModel.publicKeyError.collectAsState()
    val isPublicKeyReady by viewModel.isPublicKeyReady.collectAsState()
    val socketDebugEvents by viewModel.socketDebugEvents.collectAsState()
    val showFollowRequired by viewModel.showFollowRequired.collectAsState()
    val isFollowLoading by viewModel.isFollowLoading.collectAsState()
    var showDebugLog by remember { mutableStateOf(false) }
    val debugLogCount by remember { derivedStateOf { socketDebugEvents.size } }
    val decryptionError by viewModel.decryptionError.collectAsState()
    val socketError by viewModel.socketError.collectAsState()
    val showBlockedDialog by viewModel.showBlockedDialog.collectAsState()
    val blockedDialogMessage by viewModel.blockedDialogMessage.collectAsState()
    val debugListState = rememberLazyListState()
    val chatListState = rememberLazyListState()
    val isRecording by viewModel.isRecording.collectAsState()
    val recordingDurationMs by viewModel.recordingDurationMs.collectAsState()
    val replyingTo by viewModel.replyingTo.collectAsState()
    val platformUiEffect = LocalPlatformUiEffect.current
    val platform = LocalMobileConversationPlatform.current
    platform.resizeForKeyboard()
    val textChangeKey = stringResource(Res.string.change_key)
    val textRetry = stringResource(Res.string.retry)
    val textMessage = stringResource(Res.string.message)
    val textCopiedToClipboard = stringResource(Res.string.copied_to_clipboard)
    val textNothingToCopy = stringResource(Res.string.nothing_to_copy)
    val textSocketDebugLog = stringResource(Res.string.socket_debug_log)
    val microphone = LocalMicrophonePermission.current
    val microphoneError = stringResource(Res.string.microphone_permission_required)
    val resolvedName = displayName ?: chatId
    val snackbarHostState = remember { SnackbarHostState() }
    val playback = requireNotNull(LocalMediaPlaybackController.current)
    val playbackState by playback.playbackState.collectAsState()
    val hasNowPlaying = !playbackState.currentTrackUrl.isNullOrBlank()
    var nowPlayingHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val nowPlayingHeightDp = with(density) { nowPlayingHeightPx.toDp() }
    val reservedNowPlayingHeight =
        if (!hasNowPlaying) 0.dp else nowPlayingHeightDp.takeIf { it > 0.dp } ?: 64.dp

    var mediaViewerUrl by remember { mutableStateOf<String?>(null) }
    var mediaViewerIsVideo by remember { mutableStateOf(false) }
    val draft = rememberConversationDraft(viewModel, chatId, viewModel::composerActive)
    // The full-size conversation is recorded independently of popup and dialog windows.
    val toolbarHaze = rememberDinoGlassButtonBackdrop()
    var selectedMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var selectedMessageAnchor by remember { mutableStateOf<Pair<IntOffset, IntSize>?>(null) }
    var deleteCandidate by remember { mutableStateOf<MessageEntity?>(null) }
    var popupMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var popupMessageAnchor by remember { mutableStateOf<Pair<IntOffset, IntSize>?>(null) }

    var showMenu by remember { mutableStateOf(false) }

    LaunchedEffect(uploadError) {
        uploadError?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissUploadError()
        }
    }

    LaunchedEffect(decryptionError) {
        decryptionError?.let {
            val result = snackbarHostState.showSnackbar(
                message = it,
                actionLabel = textChangeKey,
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.openPrivateKeyResetDialog()
            }
            viewModel.dismissDecryptionError()
        }
    }

    LaunchedEffect(socketError) {
        socketError?.let {
            val result = snackbarHostState.showSnackbar(
                message = it,
                actionLabel = textRetry,
                duration = SnackbarDuration.Indefinite
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.retrySocketConnection()
            } else {
                viewModel.dismissSocketError()
            }
        }
    }

    LaunchedEffect(socketDebugEvents.size) {
        if (socketDebugEvents.isNotEmpty()) {
            debugListState.animateScrollToItem(socketDebugEvents.lastIndex)
        }
    }
    LaunchedEffect(hasNowPlaying) {
        if (!hasNowPlaying) nowPlayingHeightPx = 0
    }

    val mediaPermissionError = stringResource(Res.string.chat_media_permission_required)
    fun chooseAttachment(category: UploadMediaCategory) {
        platform.mediaPicker.pick(setOf(category)) { result ->
            result.onSuccess { file ->
                if (file != null) viewModel.sendAttachment(file)
            }.onFailure {
                platformUiEffect.showToast(it.message ?: mediaPermissionError)
            }
        }
    }

    if (mediaViewerUrl != null) {
        val inlineBackHandler = platform.inlineVideoBackHandler.takeIf { mediaViewerIsVideo }
        MediaViewerDialog(
            url = mediaViewerUrl!!,
            isVideo = mediaViewerIsVideo,
            inlineBackHandler = inlineBackHandler,
            onDismiss = { mediaViewerUrl = null }
        )
        if (inlineBackHandler != null) return
    }

    DinoSettingsAlert(
        backdrop = toolbarHaze,
        title = stringResource(Res.string.follow_required_title),
        onDismiss = viewModel::dismissFollowRequired,
        visible = showFollowRequired,
        busy = isFollowLoading,
        actions = listOf(
            DinoAlertAction(stringResource(Res.string.follow), viewModel::followAndRetry, busy = isFollowLoading),
            DinoAlertAction(stringResource(Res.string.cancel), viewModel::dismissFollowRequired, DinoAlertRole.Cancel),
        ),
    ) { DinoText(stringResource(Res.string.follow_required_message)) }

    DinoSettingsAlert(
        backdrop = toolbarHaze,
        title = stringResource(Res.string.chat_unavailable_title),
        onDismiss = viewModel::acknowledgeBlockedDialogAndExit,
        visible = showBlockedDialog,
        actions = listOf(DinoAlertAction(stringResource(Res.string.ok_upper), viewModel::acknowledgeBlockedDialogAndExit)),
    ) {
        DinoText(blockedDialogMessage ?: stringResource(Res.string.chat_blocked_message))
    }
    var popupSize by remember { mutableStateOf(IntSize.Zero) }

    var popupVisible by remember { mutableStateOf(false) }
    var popupMounted by remember { mutableStateOf(false) }

    LaunchedEffect(selectedMessage, selectedMessageAnchor) {
        if (selectedMessage != null && selectedMessageAnchor != null) {
            popupMessage = selectedMessage
            popupMessageAnchor = selectedMessageAnchor
            popupMounted = true
            popupVisible = false
            withFrameNanos { }
            popupVisible = true
        } else if (popupMounted) {
            popupVisible = false
        }
    }

    val dismissPopup: () -> Unit = {
        selectedMessage = null
        selectedMessageAnchor = null
        popupVisible = false
    }

    LaunchedEffect(popupVisible, popupMounted) {
        if (popupMounted && !popupVisible) {
            kotlinx.coroutines.delay(180)
            popupMessage = null
            popupMessageAnchor = null
            popupMounted = false
        }
    }


    if (deleteCandidate == null && popupMounted && popupMessage != null && popupMessageAnchor != null) {
        val message = popupMessage!!
        val isMine = message.senderOrReceiver != chatId
        val (anchorOffset, anchorSize) = popupMessageAnchor!!
        val density = LocalDensity.current
        val window = LocalWindowInfo.current.containerSize
        val screenWidthPx = window.width
        val screenHeightPx = window.height

        val verticalGapPx = with(density) { 8.dp.roundToPx() }
        val horizontalMarginPx = with(density) { 8.dp.roundToPx() }

        val anchorCenterX = anchorOffset.x + anchorSize.width / 2

        val calculatedX = (anchorCenterX - popupSize.width / 2)
            .coerceIn(
                horizontalMarginPx,
                (screenWidthPx - popupSize.width - horizontalMarginPx)
                    .coerceAtLeast(horizontalMarginPx)
            )

        val showAbove = anchorOffset.y >= popupSize.height + verticalGapPx

        val calculatedY = if (showAbove) {
            anchorOffset.y - popupSize.height - verticalGapPx
        } else {
            (anchorOffset.y + anchorSize.height + verticalGapPx)
                .coerceAtMost(screenHeightPx - popupSize.height - verticalGapPx)
        }

        val popupOffset = IntOffset(
            x = calculatedX,
            y = calculatedY.coerceAtLeast(verticalGapPx)
        )
        val transition = updateTransition(
            targetState = popupVisible,
            label = "message_popup_transition"
        )

        val popupAlpha by transition.animateFloat(
            transitionSpec = {
                tween(
                    durationMillis = if (targetState) 220 else 140,
                    easing = if (targetState) LinearOutSlowInEasing else FastOutLinearInEasing
                )
            },
            label = "popup_alpha"
        ) { visible ->
            if (visible) 1f else 0f
        }

        val popupScale by transition.animateFloat(
            transitionSpec = {
                if (targetState) {
                    spring(
                        dampingRatio = 0.72f,
                        stiffness = 520f
                    )
                } else {
                    tween(
                        durationMillis = 140,
                        easing = FastOutLinearInEasing
                    )
                }
            },
            label = "popup_scale"
        ) { visible ->
            if (visible) 1f else 0.86f
        }

        val popupTranslationY by transition.animateFloat(
            transitionSpec = {
                tween(
                    durationMillis = if (targetState) 240 else 140,
                    easing = if (targetState) LinearOutSlowInEasing else FastOutLinearInEasing
                )
            },
            label = "popup_translationY"
        ) { visible ->
            when {
                visible -> 0f
                showAbove -> 18f   // وقتی بالا باز میشه، در حالت بسته کمی پایین‌تر باشد
                else -> -18f       // وقتی پایین باز میشه، در حالت بسته کمی بالاتر باشد
            }
        }

        val previewAlpha by transition.animateFloat(
            transitionSpec = {
                tween(
                    durationMillis = if (targetState) 180 else 90,
                    delayMillis = if (targetState) 20 else 0,
                    easing = LinearOutSlowInEasing
                )
            },
            label = "preview_alpha"
        ) { visible ->
            if (visible) 1f else 0f
        }

        val previewTranslationY by transition.animateFloat(
            transitionSpec = {
                tween(
                    durationMillis = if (targetState) 220 else 100,
                    delayMillis = if (targetState) 0 else 0,
                    easing = LinearOutSlowInEasing
                )
            },
            label = "preview_translation"
        ) { visible ->
            if (visible) 0f else if (showAbove) 10f else -10f
        }

        val menuAlpha by transition.animateFloat(
            transitionSpec = {
                tween(
                    durationMillis = if (targetState) 200 else 100,
                    delayMillis = if (targetState) 45 else 0,
                    easing = LinearOutSlowInEasing
                )
            },
            label = "menu_alpha"
        ) { visible ->
            if (visible) 1f else 0f
        }

        val menuTranslationY by transition.animateFloat(
            transitionSpec = {
                tween(
                    durationMillis = if (targetState) 240 else 100,
                    delayMillis = if (targetState) 30 else 0,
                    easing = LinearOutSlowInEasing
                )
            },
            label = "menu_translation"
        ) { visible ->
            if (visible) 0f else if (showAbove) 14f else -14f
        }

        Popup(
            alignment = Alignment.TopStart,
            offset = popupOffset,
            onDismissRequest = dismissPopup,
            properties = PopupProperties(focusable = true)
        ) {


            Column(
                modifier = Modifier

                    .wrapContentSize()
                    .widthIn(max = 320.dp)
                    .padding(8.dp)
                    .graphicsLayer {
                        alpha = popupAlpha
                        scaleX = popupScale
                        scaleY = popupScale
                        translationY = popupTranslationY
                        transformOrigin = if (showAbove) {
                            TransformOrigin(0.5f, 1f)
                        } else {
                            TransformOrigin(0.5f, 0f)
                        }
                    }

                    .onGloballyPositioned { popupSize = it.size },
            ) {
                val quickReactions = listOf("👍", "❤️", "😂", "🔥", "😮", "😢")
                Box(
                    modifier = Modifier.graphicsLayer {
                        alpha = previewAlpha
                        translationY = previewTranslationY
                    }
                ) {
                    val topReactions = decodeMessageReactions(message.reactionsJson)
                        .map { it.emoji }
                        .distinct()
                        .take(2)
                    MessageQuickReactionsRow(
                        backdrop = toolbarHaze,
                        reactions = (topReactions + quickReactions).distinct(),
                        alignEnd = isMine,
                        onReactionClick = { emoji ->
                            viewModel.reactToMessage(message, emoji)
                            dismissPopup()
                        }
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                if (platform.supportsBlur) {
                    Box(
                        modifier = Modifier.graphicsLayer {
                            alpha = previewAlpha
                            translationY = previewTranslationY
                        }
                    ) {
                        MessagePopupPreview(
                            message = message,
                            sender = chatId,
                            messageDeliveryStatuses = messageDeliveryStatuses
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            alpha = menuAlpha
                            translationY = menuTranslationY
                        },
                    contentAlignment = if (isMine) {
                        AbsoluteAlignment.CenterRight
                    } else {
                        AbsoluteAlignment.CenterLeft
                    }
                ) {
                    val menuShape = ContinuousRoundedCornerShape(26.dp)
                    Box(
                        modifier = Modifier.widthIn(max = 238.dp)
                            .clip(menuShape),
                    ) {
                        DinoMenuMaterial(menuShape, toolbarHaze, Modifier.matchParentSize())
                        Column(
                            modifier = Modifier.padding(vertical = 4.dp),
                            horizontalAlignment = if (isMine) {
                                AbsoluteAlignment.Right
                            } else {
                                AbsoluteAlignment.Left
                            }
                        ) {
                            MessageMenuRow(
                                icon = AppIcons.AccessTime,
                                title = formatMessageSentAt(message.timestamp),
                                onClick = {},
                                enabled = false
                            )

                            MessageMenuRow(
                                icon = AppIcons.ContentCopy,
                                title = stringResource(Res.string.copy),
                                onClick = {
                                    if (message.content.isNotBlank()) {
                                        platformUiEffect.copyPlainText(
                                            label = textMessage,
                                            text = message.content,
                                        )
                                        platformUiEffect.showToast(textCopiedToClipboard)
                                    } else {
                                        platformUiEffect.showToast(textNothingToCopy)
                                    }
                                    dismissPopup()
                                }
                            )

                            val safety = LocalSafetyControls.current
                            val reportId = message.messageId
                            if (!isMine && reportId != null && reportId.isNotBlank() && safety?.canReport(chatId) == true) {
                                MessageMenuRow(
                                    icon = AppIcons.WarningAmber,
                                    title = stringResource(Res.string.safety_report),
                                    onClick = {
                                        safety.report(SafetyTarget(
                                            "private_message", reportId, chatId,
                                            message.content.takeIf { message.messageType == "text" },
                                        ))
                                        dismissPopup()
                                    },
                                )
                            }
                            MessageMenuRow(
                                icon = AppIcons.Delete,
                                title = stringResource(Res.string.delete),
                                onClick = {
                                    deleteCandidate = message
                                    dismissPopup()
                                }
                            )
                        }
                    }
                }

            }
//            }

        }
    }


    val isMenuOpen = selectedMessage != null

    val blurRadius by animateDpAsState(
        targetValue = if (isMenuOpen) 8.dp else 0.dp,
        animationSpec = tween(
            durationMillis = 260,
            easing = LinearOutSlowInEasing
        ),
        label = "scaffold_blur"
    )

    val dimAlpha by animateFloatAsState(
        targetValue = if (isMenuOpen) 0.14f else 0f,
        animationSpec = tween(
            durationMillis = 220,
            easing = LinearOutSlowInEasing
        ),
        label = "scaffold_dim"
    )

    var toolbarMenuAnchor by remember { mutableStateOf<Rect?>(null) }
    val chatActionsLabel = stringResource(Res.string.chat_actions)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .blur(blurRadius)
    ) {
        Scaffold(
            modifier = Modifier.imePadding(),
            contentWindowInsets = WindowInsets(0),
            topBar = {
                DinoConversationTopBar(
                    onBack = viewModel::navigateUp,
                    haze = toolbarHaze,
                    onActionAnchor = { toolbarMenuAnchor = it },
                    action = DinoToolbarAction(chatActionsLabel, { showMenu = true }) {
                        DinoIcon(AppIcons.MoreVert, tint = dinoSettings.accent)
                    },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        ProfileAvatarMedia(
                            modifier = Modifier.size(36.dp),
                            profileImageUrl = profileImageUrl,
                            badge = badge,
                            profileImageShape = profileImageShape,
                            profileVideoUrl = profileVideoUrl,
                            autoPlayVideo = true,
                            onClick = viewModel::openPeerProfile
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f, fill = false)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = resolvedName,
                                    style = dinoTextStyle(DinoTextStyle.Label),
                                    color = dinoSettings.text,
                                    modifier = Modifier.weight(1f, fill = false),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                UserBadgeIcon(badge = badge)
                            }
                            Text(
                                text = if (isPeerOnline) {
                                    stringResource(Res.string.online)
                                } else {
                                    stringResource(Res.string.offline)
                                },
                                style = dinoTextStyle(DinoTextStyle.Detail),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (isPeerOnline)
                                    dinoSettings.accent
                                else
                                    dinoSettings.secondary
                            )
                        }
                    }
                }
            },
            bottomBar = {
                DinoConversationComposerBackdrop(toolbarHaze) {
                    Column {
                        com.dino.message.chatfeature.presentation.component.SubmissionControls(
                            items = submissions.filter { item ->
                                item.failure != null || messages.none { it.messageId == "pending:${item.clientId}" }
                            },
                            resolve = viewModel::resolveSubmission,
                            review = viewModel::reviewHeld,
                        )
                        if (!encryptedMessagingReady) {
                            PhoneMessagingUnavailableBar(viewModel::openPrivateKeyResetDialog, glass = true)
                        } else ChatScreenBottomAppBar(
                            draftText = draft.text,
                            onInputTextChanged = { draft.edit(it) },
                            textDirection = { rememberSharedLayoutDirection(it) },
                            onSendClicked = { message ->
                                draft.submit(message, viewModel::sendMessage)
                            },
                            onPickImage = { chooseAttachment(UploadMediaCategory.Image) },
                            onPickVideo = { chooseAttachment(UploadMediaCategory.Video) },
                            onVoiceRecordStart = {
                                microphone.request { granted ->
                                    if (granted) viewModel.startVoiceRecording()
                                    else platformUiEffect.showToast(microphoneError)
                                }
                            },
                            onVoiceRecordStop = { viewModel.stopVoiceRecording() },
                            onVoiceRecordCancel = { viewModel.cancelVoiceRecording() },
                            isRecording = isRecording,
                            recordingDurationMs = recordingDurationMs,
                            enabled = encryptedMessagingReady,
                            replySenderName = replyingTo?.senderOrReceiver,
                            replyPreviewText = replyingTo?.content?.take(100),
                            onDismissReply = { viewModel.clearReplyingTo() }
                        )
                    }
                }
            },
            snackbarHost = {
                SnackbarHost(hostState = snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = dinoSettings.surface,
                        contentColor = dinoSettings.danger,
                        actionColor = dinoSettings.accent
                    )
                }
            }
        ) { innerPadding ->
            val direction = LocalLayoutDirection.current
            val topInset = innerPadding.calculateTopPadding()
            val bottomInset = innerPadding.calculateBottomPadding()
            val listPadding = PaddingValues(
                top = topInset + 6.dp,
                bottom = bottomInset + 6.dp,
            )
            Box(
                modifier = Modifier.fillMaxSize()
                    .padding(start = innerPadding.calculateStartPadding(direction), end = innerPadding.calculateEndPadding(direction))
                    .consumeWindowInsets(innerPadding)
                    .conversationToolbarBackdropSource(toolbarHaze)
                    .background(dinoSettings.background)
            ) {
                when {
                    isPublicKeyLoading -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            DinoProgress()
                        }
                    }

                    publicKeyError != null -> {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = publicKeyError
                                    ?: stringResource(Res.string.failed_to_load_encryption_key),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                            Spacer(Modifier.height(16.dp))
                            DinoGlassButton(
                                label = stringResource(Res.string.retry),
                                onClick = viewModel::retryLoadPublicKey,
                                solidBackdrop = dinoSettings.background,
                            )
                        }
                    }

                    else -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            if (isUploading) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    DinoProgress()
                                }
                            } else {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        ChatSurface(
                                            modifier = Modifier.fillMaxSize(),
                                            state = chatListState,
                                            items = messages,
                                            topOverlaySpacerHeight = reservedNowPlayingHeight,
                                            contentPadding = listPadding,
                                            messageDeliveryStatuses = messageDeliveryStatuses,
                                            canLoadOlder = canLoadOlderHistory,
                                            isLoadingOlder = isLoadingOlderHistory,
                                            sender = chatId,
                                            onMessageClick = { message, offset, size ->
                                                if (message.messageId?.startsWith("pending:") == true) {
                                                    discardId = submissions.firstOrNull {
                                                        message.messageId == "pending:${it.clientId}"
                                                    }?.queueId
                                                } else {
                                                    selectedMessage = message
                                                    selectedMessageAnchor = offset to size
                                                }
                                            },
                                            onAttachmentClick = { message ->
                                                val openedStory =
                                                    viewModel.openStoryFromAttachment(message)
                                                if (openedStory) {
                                                    return@ChatSurface
                                                }
                                                val url = message.attachmentUrl
                                                if (!url.isNullOrBlank()) {
                                                    val normalizedAttachmentType =
                                                        message.attachmentType
                                                            ?.trim()
                                                            ?.lowercase()
                                                    val isStoryAttachment =
                                                        normalizedAttachmentType == "story_reply" ||
                                                                normalizedAttachmentType == "story_mention"
                                                    val storyIsVideo = message.attachmentMimeType
                                                        ?.contains("video", ignoreCase = true) == true
                                                    when {
                                                        isStoryAttachment && storyIsVideo -> {
                                                            mediaViewerUrl = url
                                                            mediaViewerIsVideo = true
                                                        }

                                                        isStoryAttachment || message.messageType == "image" -> {
                                                            mediaViewerUrl = url
                                                            mediaViewerIsVideo = false
                                                        }

                                                        message.messageType == "video" -> {
                                                            mediaViewerUrl = url
                                                            mediaViewerIsVideo = true
                                                        }

                                                        else -> Unit
                                                    }
                                                }
                                            },
                                            onSwipeToReply = { message ->
                                                viewModel.setReplyingTo(message)
                                            },
                                            onPostShareClick = { postId ->
                                                viewModel.openSharedPost(postId)
                                            },
                                            onViewed = viewModel::sendRead,
                                            onLoadOlder = viewModel::loadOlderHistoryIfNeeded
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = topInset)
                ) {
                    Box(Modifier.onGloballyPositioned { nowPlayingHeightPx = it.size.height }) {
                        NowPlayingTopBarRow(
                            onOpenPlaylist = viewModel::openPlaylistBottomSheetIfTrackExists,
                            liquidGlass = true,
                        )
                    }
                }
            }

            if (showDebugLog) {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    color = dinoSettings.surface.copy(alpha = 0.97f)
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(Res.string.socket_debug_log),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Row {
                                DinoGlassIconButton(
                                    label = stringResource(Res.string.copy_all),
                                    material = dinoToolbarControlGlass(toolbarHaze, liquid = false),
                                    onClick = {
                                    val allLogs = socketDebugEvents.joinToString("\n")
                                    platformUiEffect.copyPlainText(
                                        label = textSocketDebugLog,
                                        text = allLogs,
                                    )
                                    platformUiEffect.showToast(textCopiedToClipboard)
                                }) {
                                    Icon(
                                        imageVector = AppIcons.ContentCopy,
                                        contentDescription = stringResource(Res.string.copy_all)
                                    )
                                }
                                DinoGlassIconButton(
                                    label = stringResource(Res.string.close),
                                    material = dinoToolbarControlGlass(toolbarHaze, liquid = false),
                                    onClick = { showDebugLog = false },
                                ) {
                                    Icon(
                                        imageVector = AppIcons.Close,
                                        contentDescription = stringResource(Res.string.close)
                                    )
                                }
                            }
                        }

                        if (socketDebugEvents.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(Res.string.no_events_yet),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                                )
                            }
                        } else {
                            LazyColumn(
                                state = debugListState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 12.dp)
                            ) {
                                items(socketDebugEvents) { event ->
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 2.dp),
                                        shape = RoundedCornerShape(4.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                    ) {
                                        Text(
                                            text = event,
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.padding(
                                                horizontal = 8.dp,
                                                vertical = 4.dp
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    DinoGlassMenu(
        expanded = showMenu,
        anchor = toolbarMenuAnchor,
        title = chatActionsLabel,
        haze = toolbarHaze,
        onDismiss = { showMenu = false },
    ) {
        DinoMenuAction(
            stringResource(Res.string.reset_encryption_key),
            AppIcons.VpnKey,
            onClick = {
                showMenu = false
                viewModel.openPrivateKeyResetDialog()
            },
        )
        DinoMenuAction(
            stringResource(Res.string.clear),
            AppIcons.Delete,
            destructive = true,
            onClick = {
                showMenu = false
                viewModel.clearMessages()
            },
        )
    }

    if (isMenuOpen || dimAlpha > 0f) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = dimAlpha))
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }
                ) {
                    dismissPopup()
                }
        )
    }

    deleteCandidate?.let { message ->
        DinoSettingsAlert(
            title = stringResource(Res.string.delete_message_title),
            onDismiss = { deleteCandidate = null },
            backdrop = toolbarHaze,
            backedSurface = true,
            actions = listOf(
                DinoAlertAction(stringResource(Res.string.for_both_sides), {
                    viewModel.deleteMessageForEveryone(message)
                    deleteCandidate = null
                }, DinoAlertRole.Destructive),
                DinoAlertAction(stringResource(Res.string.only_for_me), {
                    viewModel.deleteMessageOnlyForMe(message)
                    deleteCandidate = null
                }, DinoAlertRole.Destructive),
                DinoAlertAction(stringResource(Res.string.cancel), { deleteCandidate = null }, DinoAlertRole.Cancel),
            ),
        ) { DinoText(stringResource(Res.string.delete_message_body_both_sides)) }
    }
}

@Composable
private fun formatMessageSentAt(timestamp: String?): String {
    if (timestamp.isNullOrBlank()) return stringResource(Res.string.unknown_time)
    return LocalMobileConversationPlatform.current.formatTimestamp(timestamp)
}

@Composable
private fun MessageMenuRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    if (enabled) {
        DinoMenuAction(title, icon, onClick, destructive = icon == AppIcons.Delete)
    } else {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DinoIcon(icon, tint = dinoSettings.secondary)
            DinoText(title, style = DinoTextStyle.Detail, color = dinoSettings.secondary)
        }
    }
}

@Composable
private fun MessagePopupPreview(
    message: MessageEntity,
    sender: String,
    messageDeliveryStatuses: Map<String, MessageDeliveryStatus>
) {
    val isMine = message.senderOrReceiver != sender

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(4.dp)
            .wrapContentWidth(
                if (isMine) AbsoluteAlignment.Right else AbsoluteAlignment.Left
            ),
    ) {
        Column(
            modifier = Modifier.wrapContentWidth(),
            horizontalAlignment = if (isMine) {
                AbsoluteAlignment.Right
            } else {
                AbsoluteAlignment.Left
            }
        ) {
            ChatContainer(
                text = message.content,
                sent = isMine,
                messageType = message.messageType,
                attachmentType = message.attachmentType,
                attachmentUrl = message.attachmentUrl,
                attachmentMimeType = message.attachmentMimeType,
                attachmentFileName = message.attachmentFileName,
                deliveryStatus = if (isMine) {
                    message.messageId?.let { messageDeliveryStatuses[it] }
                } else {
                    null
                },
                onClick = { _, _ -> },
                onAttachmentClick = {},
                onPostShareClick = null,
                onLongClick = {},
                replySenderName = message.replyToSender,
                replyPreviewText = message.replyPreview,
            )
            val reactions = decodeMessageReactions(message.reactionsJson)
            if (reactions.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                MessageReactionSummaryRow(
                    reactions = reactions,
                    sent = isMine
                )
            }
        }
    }
}

@Composable
private fun MessageQuickReactionsRow(
    backdrop: HazeState?,
    reactions: List<String>,
    alignEnd: Boolean,
    onReactionClick: (String) -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (alignEnd) AbsoluteAlignment.CenterRight else AbsoluteAlignment.CenterLeft
    ) {
        val menuShape = ContinuousRoundedCornerShape(26.dp)
        Box(Modifier.wrapContentWidth().clip(menuShape)) {
            DinoMenuMaterial(menuShape, backdrop, Modifier.matchParentSize())
            Surface(
                modifier = Modifier.wrapContentWidth(),
                shape = menuShape,
                tonalElevation = 8.dp,
                shadowElevation = 8.dp,
                color = Color.Transparent
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    reactions.take(min(reactions.size, 6)).forEach { emoji ->
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = dinoSettings.background,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onReactionClick(emoji) }
                        ) {
                            Text(
                                text = emoji,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                }
            }
        }
    }
}
