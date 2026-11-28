package com.dino.message.chatfeature.presentation.component

import androidx.compose.runtime.staticCompositionLocalOf
import com.dino.message.corefeature.presentation.util.parseSharedServerInstant

class ConversationListPlatform(
    val dateKey: (String?) -> String?,
    val dateLabel: (String) -> String,
    val reportDuplicateKeys: (String, Int, Int, Int) -> Unit = { _, _, _, _ -> },
)

@OptIn(kotlin.time.ExperimentalTime::class)
val LocalConversationListPlatform = staticCompositionLocalOf {
    ConversationListPlatform(
        dateKey = { value -> parseSharedServerInstant(value)?.toString()?.substringBefore('T') },
        dateLabel = { it },
    )
}
