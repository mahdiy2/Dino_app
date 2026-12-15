package com.dino.message.authfeature

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LauncherPhoneMessagingTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun glassFeedControlsKeepTheirComposeActions() {
        assumeTrue("Requires a signed-in English feed fixture",
            InstrumentationRegistry.getArguments().getString("glassFeed") == "true")
        val context = instrumentation.targetContext
        val intent = checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        // Compose exposes the label on a child and the tab or button state on its parent.
        fun AccessibilityNodeInfo.label() = (contentDescription ?: text)?.toString()?.takeIf(String::isNotBlank)
        fun AccessibilityNodeInfo.controlLabel() = label() ?: (0 until childCount).firstNotNullOfOrNull {
            getChild(it)?.label()
        }
        fun control(label: String) = waitFor(label) { it.isClickable && it.controlLabel() == label }
        val original = checkNotNull(waitFor("selected feed mode") {
            it.isSelected && it.controlLabel() in listOf("Following", "Mixed", "Music")
        }.controlLabel())
        val target = if (original == "Mixed") "Music" else "Mixed"
        click(control(target))
        waitFor("new selection") { it.isSelected && it.controlLabel() == target }
        click(control(original))
        waitFor("restored selection") { it.isSelected && it.controlLabel() == original }
        click(control("Create"))
        waitFor("create options") { it.text?.toString() == "Post Music" }
        instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        control("Messages")
    }

    @Test
    fun declinesSwitchAndActivatesFromEncryptedChat() {
        val arguments = InstrumentationRegistry.getArguments()
        val account = arguments.getString("phoneSwitchAccount")
        assumeTrue("Enable only for a fresh disposable QA account", account != null)
        checkNotNull(account)
        launchAndChooseLanguage()
        val entry = waitFor("registration or login") {
            it.text?.toString() == "Already have an account?" || it.contentDescription?.toString() == "Login"
        }
        if (entry.text?.toString() == "Already have an account?") click(entry)
        waitFor("login screen") { it.contentDescription?.toString() == "Login" }
        enterCredentials(account)
        click(waitFor("login submit") { it.contentDescription?.toString() == "Login" && it.isEnabled })

        waitFor("phone switch prompt") { it.text?.toString() == "Use this phone for encrypted messages?" }
        click(waitFor("decline action") { it.text?.toString() == "Not now" })
        openFixtureChat()
        click(waitFor("phone switch entry in chat") { it.text?.toString() == "Use this phone" })
        waitFor("phone switch prompt") { it.text?.toString() == "Use this phone for encrypted messages?" }
        click(waitFor("password field") { it.isEditable && it.isPassword })
        waitFor("password focus") { it.isEditable && it.isPassword && it.isFocused }
        instrumentation.sendStringSync(password)
        waitFor("entered switch password") { it.isEditable && it.isPassword && it.text?.length == password.length }
        click(waitFor("confirm switch") {
            it.text?.toString() == "Use this phone" && it.parent?.isClickable == true && it.parent?.isEnabled == true
        })
        waitFor("encrypted conversation composer") { it.isEditable && !it.isPassword }
    }

    @Test
    fun signsUpAndOpensFeedWithoutExposingAKey() {
        val account = InstrumentationRegistry.getArguments().getString("phoneSignupAccount")
        assumeTrue("Enable only for a fresh disposable QA account", account != null)
        checkNotNull(account)
        launchAndChooseLanguage()
        enterCredentials(account)
        click(waitFor("signup submit") { it.contentDescription?.toString() == "Register" && it.isEnabled })
        waitFor("shared feed") { it.contentDescription?.toString() == "Chat" }
        assertTrue("A backup prompt must stay absent", find(1_000) {
            it.text?.toString() == "Tap to copy your private key"
        } == null)
    }

    private val password = "Disposable123!"

    private fun launchAndChooseLanguage() {
        val context = instrumentation.targetContext
        val intent = checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        val entry = waitFor("language choice or auth form") {
            it.text?.toString() == "English" || it.isEditable
        }
        if (entry.text?.toString() == "English") click(entry)
    }

    private fun enterCredentials(account: String) {
        click(waitFor("username field") { it.isEditable && !it.isPassword })
        waitFor("username focus") { it.isEditable && !it.isPassword && it.isFocused }
        instrumentation.sendStringSync(account)
        waitFor("entered username") { it.isEditable && !it.isPassword && it.text?.toString() == account }
        click(waitFor("password field") { it.isEditable && it.isPassword })
        waitFor("password focus") { it.isEditable && it.isPassword && it.isFocused }
        instrumentation.sendStringSync(password)
        waitFor("entered password") { it.isEditable && it.isPassword && it.text?.length == password.length }
        instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
    }

    private fun openFixtureChat() {
        click(waitFor("shared feed's inbox action") { it.contentDescription?.toString() == "Chat" })
        find(3_000) { it.text?.toString() == "Got it" }?.let(::click)
        click(waitFor("fixture contact") { it.text?.toString() == "taskandroid" })
    }

    private fun click(node: AccessibilityNodeInfo) {
        val bounds = Rect().also(node::getBoundsInScreen)
        val downTime = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, bounds.exactCenterX(), bounds.exactCenterY(), 0)
            try {
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                assertTrue("Could not tap the control", instrumentation.uiAutomation.injectInputEvent(event, true))
            } finally {
                event.recycle()
            }
        }
    }

    private fun waitFor(label: String, matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo =
        checkNotNull(find(20_000, matches)) { "Could not find $label" }

    private fun find(timeoutMs: Long, matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val packageName = instrumentation.targetContext.packageName
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        do {
            val pending = ArrayDeque<AccessibilityNodeInfo>()
            instrumentation.uiAutomation.rootInActiveWindow?.let(pending::addLast)
            while (pending.isNotEmpty()) {
                val node = pending.removeFirst()
                if (node.packageName?.toString() == packageName && matches(node)) return node
                for (index in 0 until node.childCount) node.getChild(index)?.let(pending::addLast)
            }
            SystemClock.sleep(200)
        } while (SystemClock.uptimeMillis() < deadline)
        return null
    }
}
