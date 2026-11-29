@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.dino.message.preview

import com.dino.message.chatfeature.presentation.screen.iosConversationListPlatform
import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeZoneForSecondsFromGMT
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class IosConversationDateTest {
    @Test
    fun conversationDatesUseLocalMidnightAndAcceptLegacyServerTimestamps() {
        val now = Instant.parse("2026-11-28T17:00:00Z")
        val local = iosConversationListPlatform(
            todayLabel = "Today", yesterdayLabel = "Yesterday",
            timeZone = NSTimeZone.timeZoneForSecondsFromGMT(28_800),
            now = { NSDate.dateWithTimeIntervalSince1970(now.epochSeconds.toDouble()) },
        )

        val yesterday = local.dateKey("2026-11-28T15:59:59.999Z")
        val today = local.dateKey("2026-11-28 16:00:00.000001")
        assertEquals("2026-11-28", yesterday)
        assertEquals("2026-11-29", today)
        assertEquals("Yesterday", local.dateLabel(checkNotNull(yesterday)))
        assertEquals("Today", local.dateLabel(checkNotNull(today)))
        assertNull(local.dateKey("invalid"))
    }
}
