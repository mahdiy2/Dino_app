package com.dino.message.groupfeature.presentation.screen

import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.style.TextOverflow
import com.dino.message.composeapp.generated.resources.chat_actions
import com.dino.message.corefeature.presentation.ui.dino.*

import com.dino.message.reportfeature.presentation.screen.LocalSafetyControls
import com.dino.message.reportfeature.presentation.screen.SafetyTarget
import com.dino.message.composeapp.generated.resources.safety_report
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.dino.message.corefeature.presentation.viewmodel.rememberStateHolder
import com.dino.message.chatfeature.presentation.component.ChatScreenBottomAppBar
import com.dino.message.chatfeature.presentation.component.ChatContainer
import com.dino.message.chatfeature.presentation.component.MessageReactionSummaryRow
import com.dino.message.chatfeature.presentation.component.MediaViewerDialog
import com.dino.message.chatfeature.domain.model.MessageDeliveryStatus
import com.dino.message.chatfeature.domain.util.decodeMessageReactions
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.corefeature.presentation.navigation.PhoneMessagingUnavailableBar
import com.dino.message.composeapp.generated.resources.group_media_permission_required
import com.dino.message.composeapp.generated.resources.microphone_permission_denied
import com.dino.message.composeapp.generated.resources.copy
import com.dino.message.composeapp.generated.resources.message
import com.dino.message.composeapp.generated.resources.copied_to_clipboard
import com.dino.message.composeapp.generated.resources.nothing_to_copy
import com.dino.message.composeapp.generated.resources.delete
import com.dino.message.composeapp.generated.resources.cancel
import com.dino.message.composeapp.generated.resources.delete_message_title
import com.dino.message.composeapp.generated.resources.group_delete_message_body_owner
import com.dino.message.composeapp.generated.resources.group_delete_message_body_self_only
import com.dino.message.composeapp.generated.resources.for_everyone
import com.dino.message.composeapp.generated.resources.only_for_me
import com.dino.message.composeapp.generated.resources.got_it
import com.dino.message.composeapp.generated.resources.back
import com.dino.message.composeapp.generated.resources.reset_encryption_key
import com.dino.message.composeapp.generated.resources.leave_group
import com.dino.message.composeapp.generated.resources.message_security_info
import com.dino.message.composeapp.generated.resources.unknown_time
import com.dino.message.corefeature.presentation.platform.LocalPlatformUiEffect
import com.dino.message.corefeature.presentation.util.rememberSharedLayoutDirection
import com.dino.message.groupfeature.domain.model.GroupMessageEntity
import com.dino.message.groupfeature.presentation.component.GroupChatSurface
import com.dino.message.groupfeature.presentation.component.OnlineAvatarBubbleCluster
import com.dino.message.groupfeature.presentation.viewmodel.GroupChatViewModel
import com.dino.message.threadfeature.presentation.component.NowPlayingTopBarRow
import kotlin.math.min
import com.dino.message.corefeature.presentation.icons.AppIcons
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import com.dino.message.corefeature.domain.upload.UploadMediaCategory
import com.dino.message.chatfeature.presentation.component.LocalMobileConversationPlatform
import com.dino.message.chatfeature.presentation.component.LocalMicrophonePermission
import com.dino.message.threadfeature.presentation.music.LocalMediaPlaybackController

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupChatScreen(
    groupId: Int,
    groupName: String? = null,
    isPublicRoom: Boolean = false,
    encryptedMessagingReady: Boolean = true,
) {
    val viewModel = rememberStateHolder(
        GroupChatViewModel::class, groupId, groupName, isPublicRoom,
        parameters = listOf(groupId, groupName, isPublicRoom),
    )
    val messages by viewModel.messages.collectAsState()
    val messageDeliveryStatuses by viewModel.messageDeliveryStatuses.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val isLoadingOlderHistory by viewModel.isLoadingOlderHistory.collectAsState()
    val canLoadOlderHistory by viewModel.canLoadOlderHistory.collectAsState()
    val isUploading by viewModel.isUploading.collectAsState()
    val uploadError by viewModel.uploadError.collectAsState()
    val socketError by viewModel.socketError.collectAsState()
    val exitChatReason by viewModel.exitChatReason.collectAsState()
    val isRecording by viewModel.isRecording.collectAsState()
    val recordingDurationMs by viewModel.recordingDurationMs.collectAsState()
    val replyingTo by viewModel.replyingTo.collectAsState()
    val memberProfileImageUrls by viewModel.memberProfileImageUrls.collectAsState()
    val memberProfileImageShapes by viewModel.memberProfileImageShapes.collectAsState()
    val memberBadges by viewModel.memberBadges.collectAsState()
    val onlineGroupUsers by viewModel.onlineGroupUsers.collectAsState()
    val typingGroupUsers by viewModel.typingGroupUsers.collectAsState()
    val isLeavingGroup by viewModel.isLeavingGroup.collectAsState()
    val platformUiEffect = LocalPlatformUiEffect.current
    val platform = LocalMobileConversationPlatform.current
    platform.resizeForKeyboard()
    val textMessage = stringResource(Res.string.message)
    val textCopiedToClipboard = stringResource(Res.string.copied_to_clipboard)
    val textNothingToCopy = stringResource(Res.string.nothing_to_copy)
    val microphone = LocalMicrophonePermission.current
    val microphoneError = stringResource(Res.string.microphone_permission_denied)
    val snackbarHostState = remember { SnackbarHostState() }
    val resolvedName = groupName ?: viewModel.groupName
    val isPublicRoomChat = viewModel.isPublicRoom || isPublicRoom
    val myUsername = viewModel.getMyUsername()
    val playback = requireNotNull(LocalMediaPlaybackController.current)
    val playbackState by playback.playbackState.collectAsState()
    val hasNowPlaying = !playbackState.currentTrackUrl.isNullOrBlank()
    var nowPlayingHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val nowPlayingHeightDp = with(density) { nowPlayingHeightPx.toDp() }
    val reservedNowPlayingHeight = if (!hasNowPlaying) 0.dp else nowPlayingHeightDp.takeIf { it > 0.dp } ?: 64.dp
    val groupListState = rememberLazyListState()

    var mediaViewerUrl by remember { mutableStateOf<String?>(null) }
    var mediaViewerIsVideo by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var savingDraft by remember { mutableStateOf(false) }
    // The full-size conversation is recorded independently of popup and dialog windows.
    val toolbarHaze = rememberDinoGlassButtonBackdrop()
    var selectedMessage by remember { mutableStateOf<GroupMessageEntity?>(null) }
    var selectedMessageAnchor by remember { mutableStateOf<Pair<IntOffset, IntSize>?>(null) }
    var deleteCandidate by remember { mutableStateOf<GroupMessageEntity?>(null) }
    var popupMessage by remember { mutableStateOf<GroupMessageEntity?>(null) }
    var popupMessageAnchor by remember { mutableStateOf<Pair<IntOffset, IntSize>?>(null) }
    var popupSize by remember { mutableStateOf(IntSize.Zero) }
    var popupVisible by remember { mutableStateOf(false) }
    var popupMounted by remember { mutableStateOf(false) }
    var showMessageSecurityDialog by rememberSaveable { mutableStateOf(false) }
    var showGroupMenu by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(uploadError) {
        uploadError?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissUploadError()
        }
    }
    LaunchedEffect(socketError) {
        socketError?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissSocketError()
        }
    }
    LaunchedEffect(exitChatReason) {
        exitChatReason?.let {
            platformUiEffect.showToast(it)
            viewModel.consumeExitChatReason()
            viewModel.navigateUp()
        }
    }
    LaunchedEffect(hasNowPlaying) {
        if (!hasNowPlaying) nowPlayingHeightPx = 0
    }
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
    LaunchedEffect(popupVisible, popupMounted) {
        if (popupMounted && !popupVisible) {
            kotlinx.coroutines.delay(180)
            popupMessage = null
            popupMessageAnchor = null
            popupMounted = false
        }
    }

    val dismissPopup: () -> Unit = {
        selectedMessage = null
        selectedMessageAnchor = null
        popupVisible = false
    }

    val mediaPermissionError = stringResource(Res.string.group_media_permission_required)
    fun chooseAttachment(category: UploadMediaCategory) {
        platform.mediaPicker.pick(setOf(category)) { result ->
            result.onSuccess { file ->
                if (file != null) viewModel.sendAttachment(file, category.mimePrefix)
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

    if (deleteCandidate == null && popupMounted && popupMessage != null && popupMessageAnchor != null) {
        val message = popupMessage!!
        val isMine = message.sender == myUsername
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
                (screenWidthPx - popupSize.width - horizontalMarginPx).coerceAtLeast(horizontalMarginPx)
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
            label = "group_message_popup_transition"
        )
        val popupAlpha by transition.animateFloat(
            transitionSpec = {
                tween(
                    durationMillis = if (targetState) 220 else 140,
                    easing = if (targetState) LinearOutSlowInEasing else FastOutLinearInEasing
                )
            },
            label = "group_popup_alpha"
        ) { visible -> if (visible) 1f else 0f }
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
            label = "group_popup_scale"
        ) { visible -> if (visible) 1f else 0.86f }
        val popupTranslationY by transition.animateFloat(
            transitionSpec = {
                tween(
                    durationMillis = if (targetState) 240 else 140,
                    easing = if (targetState) LinearOutSlowInEasing else FastOutLinearInEasing
                )
            },
            label = "group_popup_translationY"
        ) { visible ->
            when {
                visible -> 0f
                showAbove -> 18f
                else -> -18f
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
            label = "group_preview_alpha"
        ) { visible ->
            if (visible) 1f else 0f
        }
        val previewTranslationY by transition.animateFloat(
            transitionSpec = {
                tween(
                    durationMillis = if (targetState) 220 else 100,
                    easing = LinearOutSlowInEasing
                )
            },
            label = "group_preview_translation"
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
            label = "group_menu_alpha"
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
            label = "group_menu_translation"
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
                    .onGloballyPositioned { popupSize = it.size }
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
                    },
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
                    GroupMessageQuickReactionsRow(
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
                        GroupMessagePopupPreview(
                            message = message,
                            currentUsername = myUsername,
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
                            GroupMessageMenuRow(
                                icon = AppIcons.AccessTime,
                                title = formatMessageSentAt(message.timestamp),
                                onClick = {},
                                enabled = false
                            )
                            GroupMessageMenuRow(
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
                            if (!isMine && reportId.isNotBlank() && safety?.canReport(message.sender) == true) {
                                GroupMessageMenuRow(
                                    icon = AppIcons.WarningAmber,
                                    title = stringResource(Res.string.safety_report),
                                    onClick = {
                                        safety.report(SafetyTarget(
                                            "group_message", reportId, message.sender,
                                            message.content.takeIf { message.messageType == "text" },
                                        ))
                                        dismissPopup()
                                    },
                                )
                            }
                            GroupMessageMenuRow(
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
        }
    }

    DinoSettingsAlert(
        backdrop = toolbarHaze,
        title = "Security Alert",
        onDismiss = { showMessageSecurityDialog = false },
        visible = showMessageSecurityDialog,
        actions = listOf(DinoAlertAction(stringResource(Res.string.got_it), { showMessageSecurityDialog = false })),
    ) {
        DinoText("در این بخش پیام ها به صورت پابلیک می باشد. برخلاف گروه های شخصی فعلا پیام ها بدون رمز نگاری ارسال می شود!")
    }

    val isMenuOpen = selectedMessage != null
    val blurRadius by animateDpAsState(
        targetValue = if (isMenuOpen) 8.dp else 0.dp,
        animationSpec = tween(
            durationMillis = 260,
            easing = LinearOutSlowInEasing
        ),
        label = "group_scaffold_blur"
    )
    val dimAlpha by animateFloatAsState(
        targetValue = if (isMenuOpen) 0.14f else 0f,
        animationSpec = tween(
            durationMillis = 220,
            easing = LinearOutSlowInEasing
        ),
        label = "group_scaffold_dim"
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
        topBar = {
            DinoConversationTopBar(
                onBack = viewModel::navigateUp,
                haze = toolbarHaze,
                onActionAnchor = { toolbarMenuAnchor = it },
                centered = true,
                actionEnabled = isPublicRoomChat || !isLeavingGroup,
                action = if (isPublicRoomChat) {
                    DinoToolbarAction(
                        stringResource(Res.string.message_security_info),
                        { showMessageSecurityDialog = true },
                    ) { DinoIcon(AppIcons.Info, tint = dinoSettings.accent) }
                } else {
                    DinoToolbarAction(chatActionsLabel, { showGroupMenu = true }) {
                        DinoIcon(AppIcons.MoreVert, tint = dinoSettings.accent)
                    }
                },
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                ) {
                    if (onlineGroupUsers.isEmpty()) {
                        Text(
                            text = resolvedName,
                            style = dinoTextStyle(DinoTextStyle.Label),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("group_members_$groupId").clickable(
                                enabled = !isPublicRoomChat
                            ) {
                                viewModel.openGroupMembersScreen(resolvedName)
                            },
                        )
                    } else {
                        Text(
                            text = resolvedName,
                            style = dinoTextStyle(DinoTextStyle.Detail),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = dinoSettings.secondary,
                            modifier = Modifier
                                .padding(bottom = 6.dp)
                                .testTag("group_members_$groupId")
                                .clickable(
                                    enabled = !isPublicRoomChat
                                ) {
                                    viewModel.openGroupMembersScreen(resolvedName)
                                },
                        )
                        OnlineAvatarBubbleCluster(
                            onlineUsers = onlineGroupUsers,
                            typingUsers = typingGroupUsers,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .height(54.dp)
                        )
                    }
                }
            }
        },
        bottomBar = {
            DinoConversationComposerBackdrop(toolbarHaze) {
                Column {
                    com.dino.message.chatfeature.presentation.component.SubmissionControls(viewModel.submissions, viewModel::resolveSubmission)
                    if (!isPublicRoom && !encryptedMessagingReady) {
                        PhoneMessagingUnavailableBar(viewModel::openPrivateKeyResetDialog, glass = true)
                    } else ChatScreenBottomAppBar(
                        draftText = draft,
                        textDirection = { rememberSharedLayoutDirection(it) },
                        onSendClicked = { message ->
                            if (!savingDraft && message.isNotBlank()) {
                                savingDraft = true
                                viewModel.sendTextMessage(message) { saved ->
                                    if (saved && draft == message) draft = ""
                                    savingDraft = false
                                }
                            }
                        },
                        onInputTextChanged = {
                            draft = it
                            viewModel.onComposerTextChanged(it)
                        },
                        onPickImage = { chooseAttachment(UploadMediaCategory.Image) },
                        onPickVideo = { chooseAttachment(UploadMediaCategory.Video) },
                        onVoiceRecordStart = {
                            microphone.request { granted ->
                                if (granted) viewModel.startRecording()
                                else platformUiEffect.showToast(microphoneError)
                            }
                        },
                        onVoiceRecordStop = { viewModel.stopRecordingAndSend() },
                        onVoiceRecordCancel = { viewModel.cancelRecording() },
                        isRecording = isRecording,
                        recordingDurationMs = recordingDurationMs,
                        enabled = !isUploading,
                        replySenderName = replyingTo?.sender,
                        replyPreviewText = replyingTo?.content,
                        onDismissReply = { viewModel.clearReply() }
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { innerPadding ->
            val direction = LocalLayoutDirection.current
            val topInset = innerPadding.calculateTopPadding()
            val bottomInset = innerPadding.calculateBottomPadding()
            val listPadding = PaddingValues(
                top = topInset,
                bottom = bottomInset,
            )
            Box(
                modifier = Modifier.fillMaxSize()
                    .padding(start = innerPadding.calculateStartPadding(direction), end = innerPadding.calculateEndPadding(direction))
                    .consumeWindowInsets(innerPadding)
                    .conversationToolbarBackdropSource(toolbarHaze)
                    .background(dinoSettings.background)
            ) {
                when {
                    isLoading -> Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) { DinoProgress() }

                    isUploading -> {
                        Column(Modifier.fillMaxSize()) {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = dinoSettings.accent,
                                trackColor = dinoSettings.divider,
                            )
                            Box(modifier = Modifier.fillMaxSize()) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    GroupChatSurface(
                                        modifier = Modifier.fillMaxSize(),
                                        state = groupListState,
                                        items = messages,
                                        topOverlaySpacerHeight = reservedNowPlayingHeight,
                                        contentPadding = listPadding,
                                        messageDeliveryStatuses = messageDeliveryStatuses,
                                        canLoadOlder = canLoadOlderHistory,
                                        isLoadingOlder = isLoadingOlderHistory,
                                        currentUsername = viewModel.getMyUsername(),
                                        senderProfileImageUrls = memberProfileImageUrls,
                                        senderProfileImageShapes = memberProfileImageShapes,
                                        senderBadges = memberBadges,
                                        onMessageClick = { msg, offset, size ->
                                            selectedMessage = msg
                                            selectedMessageAnchor = offset to size
                                        },
                                        onAttachmentClick = { msg ->
                                            val url = msg.attachmentUrl
                                            if (!url.isNullOrBlank()) {
                                                when (msg.messageType) {
                                                    "image" -> { mediaViewerUrl = url; mediaViewerIsVideo = false }
                                                    "video" -> { mediaViewerUrl = url; mediaViewerIsVideo = true }
                                                }
                                            }
                                        },
                                        onSwipeToReply = { viewModel.setReplyingTo(it) },
                                        onPostShareClick = { postId ->
                                            viewModel.openSharedPost(postId)
                                        },
                                        onViewed = viewModel::sendGroupRead,
                                        onLoadOlder = viewModel::loadOlderHistoryIfNeeded
                                    )
                                }
                            }
                        }
                    }

                    else -> CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        GroupChatSurface(
                            modifier = Modifier.fillMaxSize(),
                            state = groupListState,
                            items = messages,
                            topOverlaySpacerHeight = reservedNowPlayingHeight,
                            contentPadding = listPadding,
                            messageDeliveryStatuses = messageDeliveryStatuses,
                            canLoadOlder = canLoadOlderHistory,
                            isLoadingOlder = isLoadingOlderHistory,
                            currentUsername = viewModel.getMyUsername(),
                            senderProfileImageUrls = memberProfileImageUrls,
                            senderProfileImageShapes = memberProfileImageShapes,
                            senderBadges = memberBadges,
                            onMessageClick = { msg, offset, size ->
                                selectedMessage = msg
                                selectedMessageAnchor = offset to size
                            },
                            onAttachmentClick = { msg ->
                                val url = msg.attachmentUrl
                                if (!url.isNullOrBlank()) {
                                    when (msg.messageType) {
                                        "image" -> { mediaViewerUrl = url; mediaViewerIsVideo = false }
                                        "video" -> { mediaViewerUrl = url; mediaViewerIsVideo = true }
                                    }
                                }
                            },
                            onSwipeToReply = { viewModel.setReplyingTo(it) },
                            onPostShareClick = { postId ->
                                viewModel.openSharedPost(postId)
                            },
                            onViewed = viewModel::sendGroupRead,
                            onLoadOlder = viewModel::loadOlderHistoryIfNeeded
                        )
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
        }
    }

    DinoGlassMenu(
        expanded = showGroupMenu && !isPublicRoomChat,
        anchor = toolbarMenuAnchor,
        title = chatActionsLabel,
        haze = toolbarHaze,
        onDismiss = { showGroupMenu = false },
    ) {
        DinoMenuAction(
            stringResource(Res.string.reset_encryption_key),
            AppIcons.VpnKey,
            onClick = {
                showGroupMenu = false
                viewModel.openPrivateKeyResetDialog()
            },
        )
        DinoMenuAction(
            stringResource(Res.string.leave_group),
            AppIcons.ExitToApp,
            enabled = !isLeavingGroup,
            destructive = true,
            onClick = {
                showGroupMenu = false
                viewModel.leaveGroup()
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
        val isMine = message.sender == myUsername
        DinoSettingsAlert(
            title = stringResource(Res.string.delete_message_title),
            onDismiss = { deleteCandidate = null },
            backdrop = toolbarHaze,
            backedSurface = true,
            actions = buildList {
                if (isMine) add(DinoAlertAction(stringResource(Res.string.for_everyone), {
                    viewModel.deleteMessageForEveryone(message)
                    deleteCandidate = null
                }, DinoAlertRole.Destructive))
                add(DinoAlertAction(stringResource(Res.string.only_for_me), {
                    viewModel.deleteMessageOnlyForMe(message)
                    deleteCandidate = null
                }, DinoAlertRole.Destructive))
                add(DinoAlertAction(stringResource(Res.string.cancel), { deleteCandidate = null }, DinoAlertRole.Cancel))
            },
        ) {
            DinoText(stringResource(
                if (isMine) Res.string.group_delete_message_body_owner
                else Res.string.group_delete_message_body_self_only,
            ))
        }
    }
}

@Composable
private fun formatMessageSentAt(timestamp: String?): String {
    if (timestamp.isNullOrBlank()) return stringResource(Res.string.unknown_time)
    return LocalMobileConversationPlatform.current.formatTimestamp(timestamp)
}

@Composable
private fun GroupMessageMenuRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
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
private fun GroupMessagePopupPreview(
    message: GroupMessageEntity,
    currentUsername: String,
    messageDeliveryStatuses: Map<String, MessageDeliveryStatus>
) {
    val isMine = message.sender == currentUsername

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(4.dp)
            .wrapContentWidth(
                if (isMine) AbsoluteAlignment.Right else AbsoluteAlignment.Left
            )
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
                attachmentType = null,
                attachmentUrl = message.attachmentUrl,
                attachmentMimeType = message.attachmentMimeType,
                attachmentFileName = message.attachmentFileName,
                deliveryStatus = if (isMine) {
                    message.messageId.takeIf { it.isNotBlank() }?.let { messageDeliveryStatuses[it] }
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
private fun GroupMessageQuickReactionsRow(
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
