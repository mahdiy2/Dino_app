package com.dino.message.corefeature.presentation.navigation

import androidx.compose.runtime.CompositionLocalProvider

import com.dino.message.chatfeature.presentation.component.LocalDinoChatStyle

import androidx.compose.runtime.Composable
import com.dino.message.authfeature.presentation.screen.LoginScreen
import com.dino.message.authfeature.presentation.screen.RegisterScreen
import com.dino.message.corefeature.presentation.screen.PrivateKeyResetDialogScreen
import com.dino.message.spashscreen.screen.SplashScreen
import com.dino.message.updatefeature.presentation.screen.AppUpdateScreen
import com.dino.message.chatfeature.presentation.screen.ChatScreen
import com.dino.message.groupfeature.presentation.screen.GroupChatScreen
import com.dino.message.activitynotificationfeature.presentation.screen.ActivityNotificationScreen
import com.dino.message.corefeature.domain.upload.UploadMediaPicker
import com.dino.message.groupfeature.presentation.screen.AddGroupMembersScreen
import com.dino.message.groupfeature.presentation.screen.CreateGroupScreen
import com.dino.message.groupfeature.presentation.screen.GroupMembersScreen
import com.dino.message.mainpage.presentation.screen.MainScreen
import com.dino.message.profilefeature.presentation.screen.AboutUsScreen
import com.dino.message.profilefeature.presentation.screen.BlockListScreen
import com.dino.message.profilefeature.presentation.screen.DeletePostBottomSheetScreen
import com.dino.message.profilefeature.presentation.screen.EditProfileScreen
import com.dino.message.profilefeature.presentation.screen.ProfileFollowListScreen
import com.dino.message.profilefeature.presentation.screen.ProfileScreen
import com.dino.message.profilefeature.presentation.screen.ProfileSettingsScreen
import com.dino.message.profilefeature.presentation.screen.ReferralScreen
import com.dino.message.reportfeature.presentation.screen.ReportPostBottomSheetScreen
import com.dino.message.searchfeature.presentation.screen.SearchScreen
import com.dino.message.threadfeature.presentation.screen.SharePostBottomSheetScreen
import com.dino.message.threadfeature.presentation.screen.CreatePostOptionsBottomSheetScreen
import com.dino.message.threadfeature.presentation.screen.TrackPlaylistAddersDialogScreen
import com.dino.message.threadfeature.presentation.screen.ThreadScreen
import com.dino.message.threadfeature.presentation.screen.PlaylistBottomSheetScreen
import com.dino.message.threadfeature.presentation.screen.CreatePostScreen
import com.dino.message.threadfeature.presentation.screen.PostMediaPicker
import com.dino.message.threadfeature.presentation.screen.PostMusicScreen
import com.dino.message.threadfeature.presentation.component.PostCardMenuHost
import com.dino.message.threadfeature.presentation.screen.SharedPostDetailsScreen
import com.dino.message.threadfeature.presentation.screen.ThreadCommentsBottomSheetScreen

/** Renders the Android-reference UI for all mobile routes. */
@Composable
fun MobileRouteContent(
    route: AppRoute,
    mediaPicker: @Composable () -> UploadMediaPicker,
    observeResume: @Composable (() -> Unit) -> Unit,
    storyPicker: @Composable () -> UploadMediaPicker = mediaPicker,
    postPicker: @Composable () -> PostMediaPicker,
    audioPicker: @Composable () -> UploadMediaPicker = mediaPicker,
    mediaSubmissions: @Composable (() -> Unit) -> Unit,
    encryptedMessagingReady: Boolean = true,
    conversationGate: @Composable (AppRoute.Screen, @Composable () -> Unit) -> Unit = { _, content -> content() },
    accountRoute: @Composable (AppRoute) -> Unit = { MobileAccountRouteContent(it) },
) {
    when (route) {
        is AppRoute.Chat -> conversationGate(route) {
            CompositionLocalProvider(LocalDinoChatStyle provides true) {
                ChatScreen(
                    route.chatId, route.displayName, route.badge,
                    route.profileImageUrl, route.profileImageShape, route.profileVideoUrl, encryptedMessagingReady,
                )
            }
        }
        is AppRoute.GroupChat -> conversationGate(route) {
            CompositionLocalProvider(LocalDinoChatStyle provides true) {
                GroupChatScreen(route.groupId, route.groupName, route.isPublicRoom, encryptedMessagingReady)
            }
        }
        AppRoute.Main, AppRoute.Inbox -> MainScreen()
        AppRoute.Thread -> PostCardMenuHost { ThreadScreen(null, storyPicker(), observeResume) }
        is AppRoute.ThreadWithStory -> PostCardMenuHost {
            ThreadScreen(route.initialStoryId, storyPicker(), observeResume)
        }
        AppRoute.PlaylistSheet -> PlaylistBottomSheetScreen()
        is AppRoute.CreatePost -> CreatePostScreen(route.quotedPostId, route.editPostId, postPicker())
        is AppRoute.PostMusic -> PostMusicScreen(route.quotedPostId, route.editPostId, audioPicker())
        AppRoute.Search -> PostCardMenuHost { SearchScreen() }
        AppRoute.ActivityNotification -> ActivityNotificationScreen()
        AppRoute.CreateGroup -> CreateGroupScreen()
        is AppRoute.GroupMembers -> GroupMembersScreen(route.groupId, route.groupName, observeResume)
        is AppRoute.AddGroupMembers -> AddGroupMembersScreen(route.groupId, route.groupName)
        is AppRoute.Profile -> PostCardMenuHost { ProfileScreen(route.username, mobileDesign = true) }
        AppRoute.EditProfile -> EditProfileScreen(mediaPicker())
        AppRoute.ProfileSettings -> ProfileSettingsScreen(mediaSubmissions = mediaSubmissions)
        AppRoute.BlockList -> BlockListScreen()
        AppRoute.AboutUs -> AboutUsScreen()
        AppRoute.Referral -> ReferralScreen()
        is AppRoute.ProfileFollowList -> ProfileFollowListScreen(route.username, route.showFollowers, mobileDesign = true)
        is AppRoute.SharedPostDetails -> PostCardMenuHost { SharedPostDetailsScreen(route.postId) }
        is AppRoute.ThreadCommentsSheet -> ThreadCommentsBottomSheetScreen(route.postId)
        is AppRoute.SharePostSheet -> SharePostBottomSheetScreen(route.postId, route.authorUsername, route.postText)
        is AppRoute.CreatePostOptionsSheet -> CreatePostOptionsBottomSheetScreen(route.quotedPostId)
        is AppRoute.TrackPlaylistAddersDialog -> TrackPlaylistAddersDialogScreen(route.trackTitle, route.playlistAddersJson)
        is AppRoute.ReportPostSheet -> ReportPostBottomSheetScreen(route.postId)
        is AppRoute.DeletePostSheet -> DeletePostBottomSheetScreen(route.postId)
        AppRoute.Splash, AppRoute.Login, is AppRoute.Register, AppRoute.PrivateKeyAlert,
        AppRoute.PrivateKeyResetDialog, is AppRoute.AppUpdate -> accountRoute(route)
    }
}

@Composable
private fun MobileAccountRouteContent(route: AppRoute) {
    when (route) {
        AppRoute.Splash -> SplashScreen()
        AppRoute.Login -> LoginScreen()
        is AppRoute.Register -> RegisterScreen(route)
        AppRoute.PrivateKeyAlert -> RegisterScreen(AppRoute.Register())
        is AppRoute.AppUpdate -> AppUpdateScreen(route.isForceUpdate, route.title, route.message, route.downloadUrl)
        AppRoute.PrivateKeyResetDialog -> PrivateKeyResetDialogScreen()
        else -> error("Unexpected account route: $route")
    }
}
