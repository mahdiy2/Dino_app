package com.dino.message.chatfeature.presentation.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.dino.message.composeapp.generated.resources.Res
import com.dino.message.composeapp.generated.resources.conversation_today
import com.dino.message.composeapp.generated.resources.conversation_yesterday
import org.jetbrains.compose.resources.stringResource
import com.dino.message.corefeature.presentation.util.parseSharedServerInstant

@Composable
fun conversationDayLabels(): Pair<String, String> =
    stringResource(Res.string.conversation_today) to stringResource(Res.string.conversation_yesterday)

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
