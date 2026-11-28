package com.dino.message.chatfeature.data.notification

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dino.message.corefeature.domain.notification.NotificationPayload
import com.dino.message.corefeature.presentation.activity.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotificationPayloadTest {
    @Test
    fun deniedPermissionSuppressesSystemNotification() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        assumeTrue(context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_DENIED)
        val manager = context.getSystemService(NotificationManager::class.java)
        val sender = "task6-denied"
        val id = sender.hashCode()
        try {
            NotificationHelper(context).show(NotificationPayload.PrivateMessage(sender, "Permission test"))
            assertTrue(manager.activeNotifications.none { it.id == id })
        } finally {
            manager.cancel(id)
        }
    }

    @Test
    fun postNotificationsForLauncherSmoke() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("notificationLauncherSmoke") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val helper = NotificationHelper(context)
        helper.show(NotificationPayload.PrivateMessage("taskalice", "Task 6 private tap"))
        helper.show(NotificationPayload.GroupMessage(1, "Task 6 group", "Task 6 group tap"))
        helper.show(NotificationPayload.Activity("Task 6 activity", "Task 6 activity tap", 6050))
    }

    @Test
    fun warmNotificationContentIntentsOpenTheirDestinations() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("notificationLauncherSmoke") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val helper = NotificationHelper(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )

        fun await(description: String, condition: () -> Boolean) {
            val deadline = SystemClock.elapsedRealtime() + 10_000
            while (!condition() && SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(50)
            }
            assertTrue(description, condition())
        }

        fun displayed(text: String): Boolean {
            fun containsLabel(node: AccessibilityNodeInfo): Boolean {
                if (node.packageName == context.packageName &&
                    (node.text?.toString() == text || node.contentDescription?.toString() == text)
                ) return true
                return (0 until node.childCount).any { node.getChild(it)?.let(::containsLabel) == true }
            }
            return instrumentation.uiAutomation.rootInActiveWindow?.let(::containsLabel) == true
        }

        fun sendPostedIntent(id: Int) {
            await("Notification $id was not posted") { manager.activeNotifications.any { it.id == id } }
            manager.activeNotifications.first { it.id == id }.notification.contentIntent.send()
        }

        try {
            await("Signed-in feed did not open") { displayed("Search") }
            helper.show(NotificationPayload.Activity("Task 6 activity", "Warm activity tap", 6050))
            sendPostedIntent(6050)
            await("Activity notification did not open its screen") { displayed("Notifications") && !displayed("Search") }
            helper.show(NotificationPayload.PrivateMessage("taskalice", "Warm private tap"))
            sendPostedIntent("taskalice".hashCode())
            await("Private notification did not open its conversation") { displayed("taskalice") }
            assertTrue(!activity.isFinishing)
        } finally {
            manager.cancel(6050)
            helper.clearPrivateChat("taskalice")
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test
    fun payloadsPostOnExistingChannelsWithStableIdsAndTapActions() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val helper = NotificationHelper(context)
        val sender = "task14-smoke"
        val groupId = 1401
        val activityId = 1402L
        val privateId = sender.hashCode()
        val groupNotificationId = "group_$groupId".hashCode()
        try {
            helper.ensureAppChannels()
            helper.show(NotificationPayload.PrivateMessage(sender, "Private message"))
            helper.show(NotificationPayload.GroupMessage(groupId, "Smoke group", "Group message"))
            helper.show(NotificationPayload.Activity("Activity", "Activity update", activityId))

            val expected = mapOf(
                privateId to ("messages" to "Private message"),
                groupNotificationId to ("messages" to "Group message"),
                activityId.toInt() to ("activity_notifications" to "Activity update"),
            )
            val deadline = SystemClock.elapsedRealtime() + 3_000
            var posted = manager.activeNotifications.associateBy { it.id }
            while (!posted.keys.containsAll(expected.keys) && SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(50)
                posted = manager.activeNotifications.associateBy { it.id }
            }
            for ((id, channelAndBody) in expected) {
                val (channel, body) = channelAndBody
                val notification = requireNotNull(posted[id]) { "Missing notification $id" }.notification
                assertEquals(channel, notification.channelId)
                assertEquals(body, notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
                assertNotNull(notification.contentIntent)
            }
        } finally {
            helper.clearPrivateChat(sender)
            helper.clearGroupChat(groupId)
            manager.cancel(activityId.toInt())
        }
    }
}
