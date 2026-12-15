package com.dino.message.chatfeature.presentation.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import com.dino.message.corefeature.presentation.ui.dino.dinoSettings
import com.dino.message.corefeature.presentation.ui.dino.dinoGlassSource
import com.dino.message.corefeature.presentation.ui.dino.rememberDinoGlassButtonBackdrop
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.platform.LocalPlatformMediaRenderer
import com.dino.message.corefeature.presentation.platform.PlatformBackHandler
import com.dino.message.corefeature.presentation.platform.SharedPlatformImage

@Composable
fun ChatMediaViewerDialog(
    url: String,
    isVideo: Boolean,
    onDismiss: () -> Unit,
    onSave: (() -> Unit)? = null,
    saveDescription: String = "Save media",
    inlineBackHandler: PlatformBackHandler? = null,
    videoContent: @Composable (String, Modifier) -> Unit = { source, modifier ->
        LocalPlatformMediaRenderer.current.video(source, modifier, false, {}, {}, {})
    },
) {
    val controlTint = if (LocalDinoChatStyle.current) dinoSettings.text else Color.White
    val content: @Composable () -> Unit = {
        // Video may be hosted on a separate native surface. Only sample Compose images.
        val imageBackdrop = if (!isVideo && LocalDinoChatStyle.current) rememberDinoGlassButtonBackdrop() else null
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (isVideo) {
                videoContent(url, Modifier.fillMaxSize())
            } else {
                SharedPlatformImage(
                    source = url,
                    contentDescription = "Image",
                    modifier = Modifier.fillMaxSize().dinoGlassSource(imageBackdrop).background(Color.Black),
                    contentScale = ContentScale.Fit,
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .then(if (inlineBackHandler != null) Modifier.statusBarsPadding() else Modifier)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (onSave != null) {
                    ChatControl(
                        label = saveDescription,
                        backdrop = imageBackdrop,
                        onClick = onSave,
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = Color.Black.copy(alpha = 0.5f)
                        )
                    ) {
                        Icon(
                            imageVector = AppIcons.Download,
                            contentDescription = saveDescription,
                            tint = controlTint,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                ChatControl(
                    label = "Close",
                    backdrop = imageBackdrop,
                    onClick = onDismiss,
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = Color.Black.copy(alpha = 0.5f)
                    )
                ) {
                    Icon(
                        imageVector = AppIcons.Close,
                        contentDescription = "Close",
                        tint = controlTint,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
    if (inlineBackHandler != null) {
        inlineBackHandler.Handle(enabled = true, onBack = onDismiss)
        content()
    } else {
        Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false), content = content)
    }
}
