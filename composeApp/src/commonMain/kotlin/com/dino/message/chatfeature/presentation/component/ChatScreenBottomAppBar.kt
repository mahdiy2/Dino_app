package com.dino.message.chatfeature.presentation.component


import com.dino.message.corefeature.presentation.ui.dino.*
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.ic_send_filled
import com.dino.message.composeapp.generated.resources.attach
import com.dino.message.composeapp.generated.resources.chat_audio_attachment
import com.dino.message.composeapp.generated.resources.cancel_recording
import com.dino.message.composeapp.generated.resources.message
import com.dino.message.composeapp.generated.resources.photo
import com.dino.message.composeapp.generated.resources.record_voice
import com.dino.message.composeapp.generated.resources.send
import com.dino.message.composeapp.generated.resources.send_voice
import com.dino.message.composeapp.generated.resources.video
import com.dino.message.corefeature.presentation.ui.theme.DPMedium
import com.dino.message.corefeature.presentation.ui.theme.DPSmall
import com.dino.message.corefeature.presentation.util.rememberSharedLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import org.jetbrains.compose.resources.painterResource
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import com.dino.message.corefeature.presentation.icons.AppIcons

@Composable
fun ChatScreenBottomAppBar(
    modifier: Modifier = Modifier,
    onSendClicked: (String) -> Unit,
    onInputTextChanged: (String) -> Unit = {},
    onPickImage: () -> Unit = {},
    onPickVideo: () -> Unit = {},
    onVoiceRecordStart: () -> Unit = {},
    onVoiceRecordStop: () -> Unit = {},
    onVoiceRecordCancel: () -> Unit = {},
    isRecording: Boolean = false,
    recordingDurationMs: Long = 0L,
    enabled: Boolean = true,
    replySenderName: String? = null,
    replyPreviewText: String? = null,
    onDismissReply: () -> Unit = {},
    draftText: String? = null,
    attachmentReady: Boolean = false,
    showVoiceControl: Boolean = true,
    onPickAudio: (() -> Unit)? = null,
    textDirection: @Composable (String) -> LayoutDirection = { rememberSharedLayoutDirection(it) },
) {
    val value = remember { mutableStateOf("") }
    var showAttachMenu by remember { mutableStateOf(false) }

    Column(modifier = modifier) {
        AnimatedVisibility(
            visible = replySenderName != null && replyPreviewText != null,
            enter = expandVertically(),
            exit = shrinkVertically()
        ) {
            ReplyPreviewBanner(
                senderName = replySenderName ?: "",
                previewText = replyPreviewText ?: "",
                onDismiss = onDismissReply
            )
        }
        Surface(
            color = Color.Transparent,
            modifier = Modifier
                .padding(horizontal = DPMedium)
                .navigationBarsPadding()
                .imePadding()
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                AnimatedContent(
                    targetState = isRecording,
                    label = "bottom_bar_mode"
                ) { recording ->
                    if (recording) {
                        RecordingBar(
                            durationMs = recordingDurationMs,
                            onStop = onVoiceRecordStop,
                            onCancel = onVoiceRecordCancel
                        )
                    } else {
                        InputBar(
                            text = draftText ?: value.value,
                            attachmentReady = attachmentReady,
                            showVoiceControl = showVoiceControl,
                            textDirection = textDirection,
                            onTextChange = {
                                value.value = it
                                onInputTextChanged(it)
                            },
                            onSend = {
                                onSendClicked(draftText ?: value.value)
                                if (draftText == null) value.value = ""
                            },
                            showAttachMenu = showAttachMenu,
                            onToggleAttachMenu = { showAttachMenu = !showAttachMenu },
                            onDismissAttachMenu = { showAttachMenu = false },
                            onPickImage = {
                                showAttachMenu = false
                                onPickImage()
                            },
                            onPickVideo = {
                                showAttachMenu = false
                                onPickVideo()
                            },
                            onPickAudio = onPickAudio?.let { pick ->
                                {
                                    showAttachMenu = false
                                    pick()
                                }
                            },
                            onMicClick = onVoiceRecordStart,
                            enabled = enabled
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InputBar(
    text: String,
    attachmentReady: Boolean,
    showVoiceControl: Boolean,
    textDirection: @Composable (String) -> LayoutDirection,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    showAttachMenu: Boolean,
    onToggleAttachMenu: () -> Unit,
    onDismissAttachMenu: () -> Unit,
    onPickImage: () -> Unit,
    onPickVideo: () -> Unit,
    onPickAudio: (() -> Unit)?,
    onMicClick: () -> Unit,
    enabled: Boolean
) {
    val glass = LocalDinoChatStyle.current
    val composerElementColor = if (glass) dinoSettings.surface else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.62f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .animateContentSize()
            .padding(horizontal = 2.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {

        val rotation by animateFloatAsState(
            targetValue = if (showAttachMenu) 45f else 0f,
            animationSpec = tween(220, easing = FastOutSlowInEasing),
            label = "attach_icon_rotation"
        )

        val scale by animateFloatAsState(
            targetValue = if (showAttachMenu) 1.1f else 1f,
            animationSpec = tween(220, easing = FastOutSlowInEasing),
            label = "attach_icon_scale"
        )
        Box {
            ChatControl(
                label = stringResource(Res.string.attach),
                modifier = Modifier
                    .size(38.dp),
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = composerElementColor
                ),
                onClick = onToggleAttachMenu,
                enabled = enabled
            ) {
                Icon(
                    imageVector = AppIcons.Add,
                    contentDescription = stringResource(Res.string.attach),
                    modifier = Modifier
                        .rotate(rotation)
                        .scale(scale),
                    tint = if (enabled)
                        MaterialTheme.colorScheme.onSecondaryContainer
                    else
                        MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.38f)
                )
            }
            if (glass) {
                val shape = ContinuousRoundedCornerShape(26.dp)
                DropdownMenu(
                    expanded = showAttachMenu,
                    onDismissRequest = onDismissAttachMenu,
                    shape = shape,
                    containerColor = Color.Transparent,
                    tonalElevation = 0.dp,
                ) {
                    Box {
                        DinoMenuMaterial(shape, LocalDinoComposerBackdrop.current, Modifier.matchParentSize())
                        Column {
                            DinoMenuAction(stringResource(Res.string.photo), AppIcons.Image, onPickImage)
                            DinoMenuAction(stringResource(Res.string.video), AppIcons.Videocam, onPickVideo)
                            if (onPickAudio != null) {
                                DinoMenuAction(stringResource(Res.string.chat_audio_attachment), AppIcons.Mic, onPickAudio)
                            }
                        }
                    }
                }
            } else {
                DropdownMenu(
                    shape = MaterialTheme.shapes.extraLarge,
                    expanded = showAttachMenu,
                    onDismissRequest = onDismissAttachMenu
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.photo)) },
                        onClick = onPickImage,
                        leadingIcon = {
                            Icon(AppIcons.Image, contentDescription = null)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.video)) },
                        onClick = onPickVideo,
                        leadingIcon = {
                            Icon(AppIcons.Videocam, contentDescription = null)
                        }
                    )
                    if (onPickAudio != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.chat_audio_attachment)) },
                            onClick = onPickAudio,
                            leadingIcon = { Icon(AppIcons.Mic, contentDescription = null) },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.width(6.dp))

        CompositionLocalProvider(LocalLayoutDirection provides textDirection(text)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 42.dp, max = 120.dp)
                    .clip(if (glass) ContinuousRoundedCornerShape(24.dp) else MaterialTheme.shapes.extraLarge)
                    .then(if (glass) Modifier else Modifier.background(composerElementColor))
            ) {
                if (glass) DinoComposerMaterial(Modifier.matchParentSize())
                BasicTextField(
                    value = text,
                    onValueChange = onTextChange,
                    enabled = enabled,
                    singleLine = false,
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(
                        imeAction = ImeAction.Default
                    ),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("conversation_draft")
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    decorationBox = { innerTextField ->
                        if (text.isEmpty()) {
                            Text(
                                text = stringResource(Res.string.message),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        innerTextField()
                    }
                )
            }
        }

        Spacer(Modifier.width(6.dp))

        AnimatedContent(
            targetState = text.isNotBlank() || attachmentReady,
            label = "send_mic_animation",
            transitionSpec = {
                fadeIn() + scaleIn() togetherWith fadeOut() + scaleOut()
            }
        ) { hasText ->
            if (hasText) {
                ChatControl(
                    label = stringResource(Res.string.send),
                    modifier = Modifier.size(38.dp).testTag("conversation_send"),
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = composerElementColor
                    ),
                    enabled = enabled,
                    onClick = onSend
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_send_filled),
                        contentDescription = stringResource(Res.string.send),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            } else if (showVoiceControl) {
                ChatControl(
                    label = stringResource(Res.string.record_voice),
                    modifier = Modifier.size(38.dp),
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = composerElementColor
                    ),
                    enabled = enabled,
                    onClick = onMicClick
                ) {
                    Icon(
                        imageVector = AppIcons.Mic,
                        contentDescription = stringResource(Res.string.record_voice),
                        tint = if (enabled)
                            MaterialTheme.colorScheme.onSurfaceVariant
                        else
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                    )
                }
            }
        }
    }
}

@Composable
private fun RecordingBar(
    durationMs: Long,
    onStop: () -> Unit,
    onCancel: () -> Unit
) {
    val glass = LocalDinoChatStyle.current
    val composerElementColor = if (glass) dinoSettings.surface else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.62f)
    val totalSeconds = (durationMs / 1000).toInt()
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    val timeText = "$minutes:${seconds.toString().padStart(2, '0')}"

    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.3f,
        animationSpec = infiniteRepeatable(
            animation = tween(600),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .animateContentSize()
            .padding(horizontal = 2.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        ChatControl(
            label = stringResource(Res.string.cancel_recording),
            onClick = onCancel,
            modifier = Modifier.size(38.dp),
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = composerElementColor
            )
        ) {
            Icon(
                imageVector = AppIcons.Close,
                contentDescription = stringResource(Res.string.cancel_recording),
                tint = MaterialTheme.colorScheme.error
            )
        }

        Spacer(Modifier.width(6.dp))

        Box(
            Modifier.weight(1f).height(42.dp)
                .clip(if (glass) ContinuousRoundedCornerShape(24.dp) else MaterialTheme.shapes.extraLarge)
                .then(if (glass) Modifier else Modifier.background(composerElementColor)),
            contentAlignment = Alignment.Center,
        ) {
            if (glass) DinoComposerMaterial(Modifier.matchParentSize())
            Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .scale(pulseScale)
                        .background(
                            color = MaterialTheme.colorScheme.error,
                            shape = CircleShape
                        )
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }

        Spacer(Modifier.width(6.dp))

        ChatControl(
            label = stringResource(Res.string.send_voice),
            modifier = Modifier
                .size(38.dp),
            onClick = onStop,
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = composerElementColor
            )
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_send_filled),
                contentDescription = stringResource(Res.string.send_voice),
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}
