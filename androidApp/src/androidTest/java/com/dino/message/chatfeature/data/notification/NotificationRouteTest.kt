package com.dino.message.chatfeature.data.notification

import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dino.message.corefeature.presentation.navigation.AndroidIntentDeepLinkHandler
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.corefeature.presentation.navigation.NotificationClearTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotificationRouteTest {
    private val handler = AndroidIntentDeepLinkHandler()

    @Test
    fun groupTapIsConsumedOnceEvenWhenTheIntentContainsAUri() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("secmessage://group/1401")).apply {
            putExtra(AndroidIntentDeepLinkHandler.EXTRA_OPEN_GROUP_ID, 1401)
            putExtra(AndroidIntentDeepLinkHandler.EXTRA_OPEN_GROUP_NAME, "Smoke group")
        }

        val command = requireNotNull(handler.consume(intent))
        assertEquals(AppRoute.GroupChat(groupId = 1401, groupName = "Smoke group"), command.route)
        assertEquals(NotificationClearTarget.GroupChat(1401), command.notificationClearTarget)
        assertNull(handler.consume(intent))
    }

    @Test
    fun numericExternalUriDoesNotOpenAGroup() {
        assertNull(handler.consume(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/1401"))))
    }
}
