package com.dino.message.chatfeature.presentation.component

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.dino.message.DinoOrderApplication
import com.dino.message.corefeature.presentation.util.parseServerInstant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val chatDateLabelFormatter = DateTimeFormatter.ofPattern("EEE, MMM d")

@Composable
fun rememberAndroidConversationListPlatform(): ConversationListPlatform {
    val reporter = (LocalContext.current.applicationContext as? DinoOrderApplication)?.crashReporter
    val (today, yesterday) = conversationDayLabels()
    return remember(reporter, today, yesterday) {
        ConversationListPlatform(
            dateKey = { timestampToLocalDate(it)?.toString() },
            dateLabel = { humanizedDateLabel(LocalDate.parse(it), today, yesterday) },
            reportDuplicateKeys = { list, duplicates, total, unique ->
                val tag = if (list == "chat") "ChatSurface" else "GroupChatSurface"
                Log.w(tag, "Dropped $duplicates duplicate $list message key(s)")
                reporter?.addBreadcrumb("ui_list_keys", "$list dup=$duplicates total=$total unique=$unique")
            },
        )
    }
}

private fun humanizedDateLabel(date: LocalDate, todayLabel: String, yesterdayLabel: String): String {
    val today = LocalDate.now()
    return when (date) {
        today -> todayLabel
        today.minusDays(1) -> yesterdayLabel
        else -> date.format(chatDateLabelFormatter)
    }
}

private fun timestampToLocalDate(timestamp: String?): LocalDate? {
    val instant = parseServerInstant(timestamp) ?: return null
    return instant.atZone(ZoneId.systemDefault()).toLocalDate()
}
