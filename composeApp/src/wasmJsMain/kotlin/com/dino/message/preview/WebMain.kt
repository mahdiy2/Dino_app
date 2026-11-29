package com.dino.message.preview

import androidx.compose.runtime.DisposableEffect
import com.dino.message.chatfeature.presentation.component.BrowserAudioRecorder
import com.dino.message.chatfeature.data.IndexedDbConversationHistoryCache
import com.dino.message.chatfeature.data.IndexedDbAttachmentStageStorage
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.toRoute
import io.ktor.http.decodeURLPart
import io.ktor.http.encodeURLPathPart
import com.dino.message.corefeature.data.remote.createAppHttpClient
import com.dino.message.corefeature.data.socket.IndexedDbSocketOutboundQueueStore
import com.dino.message.corefeature.presentation.platform.BrowserVideoSurface
import com.dino.message.corefeature.presentation.platform.createHttpImageRenderer
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.dino.message.threadfeature.presentation.component.StoryImageCodec
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import com.dino.message.corefeature.data.spref.WebAppSettingsStore
import com.dino.message.corefeature.data.upload.BrowserUploadMediaPicker
import com.dino.message.corefeature.data.upload.loadBrowserImagePreview
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.threadfeature.presentation.music.BrowserMediaPlaybackEngine
import com.dino.message.corefeature.presentation.navigation.AuthenticatedApp
import com.dino.message.corefeature.presentation.navigation.AccountKeyWorkflow
import com.dino.message.corefeature.presentation.navigation.ShellRegistrationApi
import com.dino.message.corefeature.data.crypto.createPlatformMessageCrypto
import com.dino.message.corefeature.presentation.navigation.BrowserShellSession
import com.dino.message.authfeature.data.BrowserAccountKeyVault
import io.ktor.client.engine.js.Js
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.flow.collect
import org.w3c.dom.events.Event

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val baseUrl = window.location.origin + "/"
    val http = createAppHttpClient(Js, baseUrl)
    val images = createHttpImageRenderer(http, loadLocalImage = ::loadBrowserImagePreview, video = { source, modifier, zoom, buffering, completed, failed ->
        BrowserVideoSurface(source, modifier, zoom, buffering, completed, failed)
    }) { Image.makeFromEncoded(it).toComposeImageBitmap() }
    val settings = WebAppSettingsStore()
    val picker = BrowserUploadMediaPicker()
    val session = BrowserShellSession(http)
    val outboundQueue = IndexedDbSocketOutboundQueueStore()
    val historyCache = IndexedDbConversationHistoryCache()
    val attachmentStage = IndexedDbAttachmentStageStorage()
    val keys = AccountKeyWorkflow(BrowserAccountKeyVault(), session, ShellRegistrationApi(http), createPlatformMessageCrypto(), true)
    ComposeViewport(requireNotNull(document.body)) {
        AuthenticatedApp(session, keys, http, baseUrl, settings, picker, images, canPickProfileVideo = true, currentTimeMillis = { browserTimeMillis().toLong() }, outboundQueue = outboundQueue, historyCache = historyCache, attachmentStage = attachmentStage,
            createPlaybackEngine = { BrowserMediaPlaybackEngine() },
            audioRecorderFactory = { BrowserAudioRecorder() },
            platformAccountSettings = { BrowserPushSettings(it) },
            storyImageCodec = StoryImageCodec(
                decode = { Image.makeFromEncoded(it).toComposeImageBitmap() },
                encodeJpeg = { bitmap ->
                    val image = Image.makeFromBitmap(bitmap.asSkiaBitmap())
                    try {
                        val encoded = checkNotNull(image.encodeToData(EncodedImageFormat.JPEG, 92))
                        try {
                            encoded.bytes
                        } finally {
                            encoded.close()
                        }
                    } finally {
                        image.close()
                    }
                },
            ),
        ) { navigator, signedIn ->
            val activeSession = rememberUpdatedState(signedIn)
            val initialHash = remember { window.location.hash }
            val history = remember { BrowserRouteHistory() }
            LaunchedEffect(navigator) {
                var firstDestination = true
                navigator.currentBackStackEntryFlow.collect { entry ->
                    val destination = entry.browserRoute() ?: return@collect
                    val hash = destination.hash
                    if (destination.route == AppRoute.Main || destination.route == AppRoute.Login) {
                        if (firstDestination) {
                            firstDestination = false
                            val restored = restoreRoute(initialHash, destination.route == AppRoute.Main)
                            window.history.replaceState(null, "", hash)
                            history.reset(entry, hash)
                            if (restored != null) navigator.navigate(restored)
                        } else {
                            val previousIndex = history.indexOf(entry)
                            if (previousIndex >= 0) history.show(previousIndex)
                            else {
                                window.history.replaceState(null, "", hash)
                                history.reset(entry, hash)
                            }
                        }
                    } else {
                        val previousIndex = history.indexOf(entry)
                        if (previousIndex >= 0) history.show(previousIndex)
                        else history.push(entry, hash)
                    }
                }
            }
            DisposableEffect(navigator) {
                val onHistoryChange: (Event) -> Unit = {
                    val hash = window.location.hash
                    val current = navigator.currentBackStackEntry
                    if (current != null && !current.destination.hasRoute<AppRoute.Splash>()) {
                        val target = history.previousIndex(hash)
                        if (target != null && target < history.index) {
                            val steps = history.index - target
                            history.index = target
                            repeat(steps) { navigator.popBackStack() }
                        } else if (current.browserRoute()?.hash != hash) {
                            val restored = restoreRoute(hash, activeSession.value)
                            if (restored != null) {
                                // The browser already created this history entry.
                                history.acceptNextHash = hash
                                navigator.navigate(restored) { launchSingleTop = true }
                            } else if (!activeSession.value) {
                                window.history.replaceState(null, "", "#login")
                            }
                        }
                    }
                }
                window.addEventListener("popstate", onHistoryChange)
                onDispose { window.removeEventListener("popstate", onHistoryChange) }
            }
        }
    }
}

@JsFun("() => Date.now()")
private external fun browserTimeMillis(): Double

private data class BrowserRoute(val route: AppRoute, val hash: String)

private class BrowserRouteHistory {
    private val entries = mutableListOf<Pair<NavBackStackEntry, String>>()
    var index = 0
    var acceptNextHash: String? = null

    fun reset(entry: NavBackStackEntry, hash: String) {
        entries.clear()
        entries.add(entry to hash)
        index = 0
        acceptNextHash = null
    }

    fun indexOf(entry: NavBackStackEntry) = entries.indexOfLast { it.first === entry }

    fun previousIndex(hash: String): Int? =
        (index - 1 downTo 0).firstOrNull { entries[it].second == hash }

    fun show(target: Int) {
        val steps = target - index
        index = target
        if (steps != 0 && window.location.hash != entries[target].second) window.history.go(steps)
    }

    fun push(entry: NavBackStackEntry, hash: String) {
        entries.subList(index + 1, entries.size).clear()
        entries.add(entry to hash)
        index = entries.lastIndex
        if (acceptNextHash != hash) window.history.pushState(null, "", hash)
        acceptNextHash = null
    }
}

private fun NavBackStackEntry.browserRoute(): BrowserRoute? {
    val route = when {
        destination.hasRoute<AppRoute.Main>() -> AppRoute.Main
        destination.hasRoute<AppRoute.Inbox>() -> AppRoute.Inbox
        destination.hasRoute<AppRoute.Chat>() -> toRoute<AppRoute.Chat>()
        destination.hasRoute<AppRoute.GroupChat>() -> toRoute<AppRoute.GroupChat>()
        destination.hasRoute<AppRoute.CreateGroup>() -> AppRoute.CreateGroup
        destination.hasRoute<AppRoute.GroupMembers>() -> toRoute<AppRoute.GroupMembers>()
        destination.hasRoute<AppRoute.AddGroupMembers>() -> toRoute<AppRoute.AddGroupMembers>()
        destination.hasRoute<AppRoute.Login>() -> AppRoute.Login
        destination.hasRoute<AppRoute.Register>() -> AppRoute.Register()
        destination.hasRoute<AppRoute.Search>() -> AppRoute.Search
        destination.hasRoute<AppRoute.ActivityNotification>() -> AppRoute.ActivityNotification
        destination.hasRoute<AppRoute.Profile>() -> toRoute<AppRoute.Profile>()
        destination.hasRoute<AppRoute.EditProfile>() -> AppRoute.EditProfile
        destination.hasRoute<AppRoute.ProfileSettings>() -> AppRoute.ProfileSettings
        destination.hasRoute<AppRoute.BlockList>() -> AppRoute.BlockList
        destination.hasRoute<AppRoute.Referral>() -> AppRoute.Referral
        destination.hasRoute<AppRoute.AboutUs>() -> AppRoute.AboutUs
        destination.hasRoute<AppRoute.ProfileFollowList>() -> toRoute<AppRoute.ProfileFollowList>()
        destination.hasRoute<AppRoute.ThreadWithStory>() -> toRoute<AppRoute.ThreadWithStory>()
        destination.hasRoute<AppRoute.CreatePost>() -> toRoute<AppRoute.CreatePost>()
        destination.hasRoute<AppRoute.PostMusic>() -> toRoute<AppRoute.PostMusic>()
        destination.hasRoute<AppRoute.SharedPostDetails>() -> toRoute<AppRoute.SharedPostDetails>()
        else -> return null
    }
    val hash = when (route) {
        AppRoute.Main -> "#home"
        AppRoute.Inbox -> "#messages"
        is AppRoute.Chat -> "#chat/${route.chatId.encodeURLPathPart()}"
        is AppRoute.GroupChat -> "#group/${route.groupId}"
        AppRoute.CreateGroup -> "#create-group"
        is AppRoute.GroupMembers -> "#group-members/${route.groupId}"
        is AppRoute.AddGroupMembers -> "#add-group-members/${route.groupId}"
        AppRoute.Login -> "#login"
        is AppRoute.Register -> "#register"
        AppRoute.Search -> "#search"
        AppRoute.ActivityNotification -> "#activity"
        is AppRoute.Profile -> route.username?.let { "#profile/${it.encodeURLPathPart()}" } ?: "#account"
        AppRoute.EditProfile -> "#edit-profile"
        AppRoute.ProfileSettings -> "#settings"
        AppRoute.BlockList -> "#blocks"
        AppRoute.Referral -> "#referral"
        AppRoute.AboutUs -> "#about"
        is AppRoute.ProfileFollowList -> {
            val list = if (route.showFollowers) "followers" else "following"
            "#$list/${route.username.encodeURLPathPart()}"
        }
        is AppRoute.ThreadWithStory -> route.initialStoryId?.let { "#stories/$it" } ?: "#stories"
        is AppRoute.CreatePost -> "#compose/${route.quotedPostId}/${route.editPostId}"
        is AppRoute.PostMusic -> "#compose-audio/${route.quotedPostId}/${route.editPostId}"
        is AppRoute.SharedPostDetails -> "#post/${route.postId}"
        else -> return null
    }
    return BrowserRoute(route, hash)
}

private fun restoreRoute(hash: String, signedIn: Boolean): AppRoute? {
    if (!signedIn) return AppRoute.Register().takeIf { hash == "#register" }
    val section = hash.substringBefore('/')
    val argument = runCatching { hash.substringAfter('/', "").decodeURLPart() }.getOrDefault("")
    return when (section) {
        "#stories" -> AppRoute.ThreadWithStory(argument.toLongOrNull()?.takeIf { it > 0 })
        "#compose", "#compose-audio" -> {
            val quote = argument.substringBefore('/').toLongOrNull()?.coerceAtLeast(0) ?: 0L
            val edit = argument.substringAfter('/', "").toLongOrNull()?.coerceAtLeast(0) ?: 0L
            if (section == "#compose") AppRoute.CreatePost(quote, edit) else AppRoute.PostMusic(quote, edit)
        }
        "#account" -> AppRoute.Profile()
        "#profile" -> argument.takeIf { it.isNotBlank() }?.let { AppRoute.Profile(it) }
        "#post" -> argument.toLongOrNull()?.takeIf { it > 0 }?.let { AppRoute.SharedPostDetails(it) }
        "#followers", "#following" -> argument.takeIf { it.isNotBlank() }?.let {
            AppRoute.ProfileFollowList(it, showFollowers = section == "#followers")
        }
        "#search" -> AppRoute.Search
        "#messages" -> AppRoute.Inbox
        "#chat" -> argument.takeIf { it.isNotBlank() }?.let { AppRoute.Chat(it) }
        "#group" -> argument.toIntOrNull()?.takeIf { it > 0 }?.let { AppRoute.GroupChat(it) }
        "#create-group" -> AppRoute.CreateGroup
        "#group-members" -> argument.toIntOrNull()?.takeIf { it > 0 }?.let { AppRoute.GroupMembers(it) }
        "#add-group-members" -> argument.toIntOrNull()?.takeIf { it > 0 }?.let { AppRoute.AddGroupMembers(it) }
        "#activity" -> AppRoute.ActivityNotification
        "#edit-profile" -> AppRoute.EditProfile
        "#settings" -> AppRoute.ProfileSettings
        "#blocks" -> AppRoute.BlockList
        "#referral" -> AppRoute.Referral
        "#about" -> AppRoute.AboutUs
        else -> null
    }
}
