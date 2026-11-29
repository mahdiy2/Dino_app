package com.dino.message.chatfeature.presentation.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.dino.message.corefeature.domain.upload.UploadMediaPicker
import com.dino.message.corefeature.presentation.platform.PlatformBackHandler

class MobileConversationPlatform(
    val mediaPicker: UploadMediaPicker,
    val resizeForKeyboard: @Composable () -> Unit = {},
    val formatTimestamp: (String) -> String = { it },
    val supportsBlur: Boolean = true,
    val inlineVideoBackHandler: PlatformBackHandler? = null,
)

val LocalMobileConversationPlatform = staticCompositionLocalOf<MobileConversationPlatform> {
    error("Mobile conversation adapters are missing")
}
