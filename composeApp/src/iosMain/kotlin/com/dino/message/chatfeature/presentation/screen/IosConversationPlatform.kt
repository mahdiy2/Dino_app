@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.dino.message.chatfeature.presentation.screen

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import com.dino.message.chatfeature.presentation.component.ConversationListPlatform
import com.dino.message.chatfeature.presentation.component.MobileConversationPlatform
import com.dino.message.corefeature.domain.upload.UploadMediaPicker
import com.dino.message.corefeature.presentation.platform.PlatformBackHandler
import com.dino.message.corefeature.presentation.util.parseSharedServerInstant
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarIdentifierGregorian
import platform.Foundation.NSCalendarUnitDay
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.defaultTimeZone
import platform.Foundation.timeIntervalSinceNow

internal fun iosConversationPlatform(picker: UploadMediaPicker): MobileConversationPlatform {
    val clockTime = NSDateFormatter().apply { dateFormat = "HH:mm" }
    val dateAndTime = NSDateFormatter().apply { dateFormat = "yyyy-MM-dd HH:mm" }
    return MobileConversationPlatform(
        mediaPicker = picker,
        formatTimestamp = { timestamp ->
            val date = parseConversationDate(timestamp)
            if (date == null) timestamp
            else (if (date.timeIntervalSinceNow > -86_400) clockTime else dateAndTime).stringFromDate(date)
        },
        supportsBlur = true,
        // Compose 1.8.2 cannot embed a UIKit view controller in a dialog layer.
        inlineVideoBackHandler = object : PlatformBackHandler {
            @OptIn(ExperimentalComposeUiApi::class)
            @Composable
            override fun Handle(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled, onBack)
        },
    )
}

internal fun iosConversationListPlatform(
    todayLabel: String,
    yesterdayLabel: String,
    timeZone: NSTimeZone = NSTimeZone.defaultTimeZone,
    now: () -> NSDate = { NSDate() },
): ConversationListPlatform {
    val calendar = checkNotNull(NSCalendar.calendarWithIdentifier(NSCalendarIdentifierGregorian)).apply {
        this.timeZone = timeZone
    }
    val dateKey = NSDateFormatter().apply {
        locale = NSLocale(localeIdentifier = "en_US_POSIX")
        this.calendar = calendar
        this.timeZone = timeZone
        dateFormat = "yyyy-MM-dd"
    }
    val dateLabel = NSDateFormatter().apply {
        this.calendar = calendar
        this.timeZone = timeZone
        dateFormat = "EEE, MMM d"
    }
    return ConversationListPlatform(
        dateKey = { timestamp -> parseConversationDate(timestamp)?.let(dateKey::stringFromDate) },
        dateLabel = { key ->
            val today = now()
            val yesterday = calendar.dateByAddingUnit(NSCalendarUnitDay, value = -1, toDate = today, options = 0u)
            when {
                key == dateKey.stringFromDate(today) -> todayLabel
                yesterday != null && key == dateKey.stringFromDate(yesterday) -> yesterdayLabel
                else -> dateKey.dateFromString(key)?.let(dateLabel::stringFromDate) ?: key
            }
        },
    )
}

private fun parseConversationDate(timestamp: String?): NSDate? = parseSharedServerInstant(timestamp)?.let {
    NSDate.dateWithTimeIntervalSince1970(it.toEpochMilliseconds() / 1_000.0)
}
