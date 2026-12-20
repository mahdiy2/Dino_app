package com.dino.message.di

import com.dino.message.activitynotificationfeature.domain.usecase.GetActivityNotificationsUseCase
import com.dino.message.activitynotificationfeature.domain.usecase.GetUnreadCountUseCase
import com.dino.message.activitynotificationfeature.domain.usecase.MarkNotificationsReadUseCase
import com.dino.message.activitynotificationfeature.presentation.viewmodel.ActivityNotificationViewModel
import com.dino.message.authfeature.domain.usecase.ConfirmRegistrationUseCase
import com.dino.message.authfeature.domain.usecase.GetKeyStatusUseCase
import com.dino.message.authfeature.domain.usecase.LoginUseCase
import com.dino.message.authfeature.domain.usecase.RegisterUseCase
import com.dino.message.authfeature.domain.usecase.RotatePublicKeyUseCase
import com.dino.message.authfeature.domain.usecase.SyncDeviceIdUseCase
import com.dino.message.authfeature.domain.usecase.UpdateDeviceIdUseCase
import com.dino.message.authfeature.presentation.viewmodel.LoginScreenViewModel
import com.dino.message.authfeature.presentation.viewmodel.PrivateKeyAlertScreenViewModel
import com.dino.message.authfeature.presentation.viewmodel.RegisterScreenViewModel
import com.dino.message.chatfeature.domain.usecase.ClearMessageFromDBUseCase
import com.dino.message.chatfeature.domain.usecase.GetMessageFromDBUseCase
import com.dino.message.chatfeature.domain.usecase.GetReceiverPublicKeyUseCase
import com.dino.message.chatfeature.domain.usecase.SaveMessageInDbUseCase
import com.dino.message.chatfeature.domain.usecase.UploadAttachmentUseCase
import com.dino.message.chatfeature.presentation.viewmodel.ChatViewModel
import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.corefeature.domain.usecase.ClearLocalSessionUseCase
import com.dino.message.corefeature.presentation.viewmodel.CustomMessageDialogViewModel
import com.dino.message.corefeature.presentation.viewmodel.MainActivityViewModel
import com.dino.message.corefeature.presentation.viewmodel.PrivateKeyResetDialogViewModel
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.groupfeature.domain.usecase.AddGroupMembersUseCase
import com.dino.message.groupfeature.domain.usecase.CreateGroupUseCase
import com.dino.message.groupfeature.domain.usecase.GetGroupDetailUseCase
import com.dino.message.groupfeature.domain.usecase.GetGroupMessagesFromDbUseCase
import com.dino.message.groupfeature.domain.usecase.GetMutualFollowersUseCase
import com.dino.message.groupfeature.domain.usecase.ListGroupsUseCase
import com.dino.message.groupfeature.domain.usecase.SaveGroupMessageUseCase
import com.dino.message.groupfeature.domain.usecase.UploadGroupAttachmentUseCase
import com.dino.message.groupfeature.presentation.viewmodel.AddGroupMembersViewModel
import com.dino.message.groupfeature.presentation.viewmodel.CreateGroupViewModel
import com.dino.message.groupfeature.presentation.viewmodel.GroupChatViewModel
import com.dino.message.groupfeature.presentation.viewmodel.GroupMembersViewModel
import com.dino.message.mainpage.domain.usecase.AddContactUseCase
import com.dino.message.mainpage.domain.usecase.GetContactsDeltaUseCase
import com.dino.message.mainpage.domain.usecase.GetContactsUseCase
import com.dino.message.mainpage.domain.usecase.GetDetailedContactsUseCase
import com.dino.message.mainpage.presentation.viewmodel.MainScreenViewModel
import com.dino.message.corefeature.domain.socket.RealtimeSocketPayloadReader
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import org.json.JSONArray
import org.json.JSONObject
import com.dino.message.profilefeature.domain.usecase.DeleteMyAccountUseCase
import com.dino.message.profilefeature.domain.usecase.FollowUserUseCase
import com.dino.message.profilefeature.domain.usecase.GetAboutUsUseCase
import com.dino.message.profilefeature.domain.usecase.GetBlockedUsersUseCase
import com.dino.message.profilefeature.domain.usecase.GetFollowStatusUseCase
import com.dino.message.profilefeature.domain.usecase.GetFollowersUseCase
import com.dino.message.profilefeature.domain.usecase.GetFollowingUseCase
import com.dino.message.profilefeature.domain.usecase.GetMyProfileUseCase
import com.dino.message.profilefeature.domain.usecase.GetMyReferralSummaryUseCase
import com.dino.message.profilefeature.domain.usecase.GetProfilePostsUseCase
import com.dino.message.profilefeature.domain.usecase.GetProfileUseCase
import com.dino.message.profilefeature.domain.usecase.RemoveFollowerUseCase
import com.dino.message.profilefeature.domain.usecase.UnblockUserUseCase
import com.dino.message.profilefeature.domain.usecase.UnfollowUserUseCase
import com.dino.message.profilefeature.domain.usecase.UpdateMyProfileUseCase
import com.dino.message.profilefeature.presentation.viewmodel.AboutUsViewModel
import com.dino.message.profilefeature.presentation.viewmodel.BlockListViewModel
import com.dino.message.profilefeature.presentation.viewmodel.DeletePostBottomSheetViewModel
import com.dino.message.profilefeature.presentation.viewmodel.EditProfileViewModel
import com.dino.message.profilefeature.presentation.viewmodel.ProfileEditUploader
import com.dino.message.corefeature.data.upload.AndroidMediaOutbox
import com.dino.message.corefeature.data.upload.MediaSubmissionCommand
import com.dino.message.profilefeature.domain.model.Profile
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import com.dino.message.profilefeature.presentation.viewmodel.ProfileFollowListViewModel
import com.dino.message.profilefeature.presentation.viewmodel.ProfileScreenViewModel
import com.dino.message.profilefeature.presentation.viewmodel.ProfileSettingsViewModel
import com.dino.message.profilefeature.presentation.viewmodel.ReferralViewModel
import com.dino.message.reportfeature.domain.usecase.CreatePostReportUseCase
import com.dino.message.reportfeature.domain.usecase.GetReportTypesUseCase
import com.dino.message.reportfeature.presentation.viewmodel.ReportPostBottomSheetViewModel
import com.dino.message.searchfeature.domain.usecase.SearchAllUseCase
import com.dino.message.searchfeature.domain.usecase.SearchPostsUseCase
import com.dino.message.searchfeature.domain.usecase.SearchUsersUseCase
import com.dino.message.searchfeature.presentation.viewmodel.SearchViewModel
import com.dino.message.corefeature.domain.socket.RealtimeSocketGateway
import com.dino.message.corefeature.data.socket.SharedRealtimeGateway.SendResult
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.threadfeature.domain.model.StoryUploadResult
import com.dino.message.threadfeature.domain.usecase.UploadStoryUseCase
import kotlinx.coroutines.flow.first
import com.dino.message.spashscreen.viewmodel.AndroidStartupSession
import com.dino.message.spashscreen.viewmodel.SplashViewModel
import com.dino.message.threadfeature.domain.usecase.AddTrackToPlaylistUseCase
import com.dino.message.threadfeature.domain.usecase.BlockUserUseCase
import com.dino.message.threadfeature.domain.usecase.CreateCommentUseCase
import com.dino.message.threadfeature.domain.usecase.CreatePostUseCase
import com.dino.message.threadfeature.domain.usecase.DeleteCommentUseCase
import com.dino.message.threadfeature.domain.usecase.DeletePostUseCase
import com.dino.message.threadfeature.domain.usecase.DeleteStoryUseCase
import com.dino.message.threadfeature.domain.usecase.EditPostUseCase
import com.dino.message.threadfeature.domain.usecase.GetCommentsUseCase
import com.dino.message.threadfeature.domain.usecase.GetPlaylistTracksUseCase
import com.dino.message.threadfeature.domain.usecase.GetPostUseCase
import com.dino.message.threadfeature.domain.usecase.GetPostsUseCase
import com.dino.message.threadfeature.domain.usecase.GetStoryBundleUseCase
import com.dino.message.threadfeature.domain.usecase.GetStoryFeedUseCase
import com.dino.message.threadfeature.domain.usecase.GetStoryMentionCandidatesUseCase
import com.dino.message.threadfeature.domain.usecase.GetStoryViewersUseCase
import com.dino.message.threadfeature.domain.usecase.IsTrackInPlaylistUseCase
import com.dino.message.threadfeature.domain.usecase.RecordStoryViewUseCase
import com.dino.message.threadfeature.domain.usecase.RemoveTrackFromPlaylistUseCase
import com.dino.message.threadfeature.domain.usecase.ReplyToStoryUseCase
import com.dino.message.threadfeature.domain.usecase.SetStoryLikeUseCase
import com.dino.message.threadfeature.domain.usecase.VoteUseCase
import com.dino.message.threadfeature.presentation.viewmodel.CreatePostOptionsBottomSheetScreenViewModel
import com.dino.message.threadfeature.presentation.viewmodel.CreatePostViewModel
import com.dino.message.threadfeature.presentation.viewmodel.PlaylistBottomSheetViewModel
import com.dino.message.threadfeature.presentation.viewmodel.PostMusicViewModel
import com.dino.message.threadfeature.presentation.viewmodel.SharePostBottomSheetViewModel
import com.dino.message.threadfeature.presentation.viewmodel.SharedPostDetailsViewModel
import com.dino.message.threadfeature.presentation.viewmodel.ThreadCommentsViewModel
import com.dino.message.threadfeature.presentation.viewmodel.ThreadViewModel
import com.dino.message.threadfeature.presentation.viewmodel.TrackPlaylistAddersDialogViewModel
import com.dino.message.updatefeature.presentation.viewmodel.AppUpdateViewModel
import org.koin.core.module.dsl.factoryOf
import org.koin.dsl.module

val viewModelModule = module {
    factory {
        ClearLocalSessionUseCase(
            session = get(),
            localSessionCleaner = get(),
            localMessageStoreCleaner = get(),
            activeConversationStateCleaner = get(),
            appNotificationController = get(),
            fileSystemProvider = get(),
            dispatchers = get(),
        )
    }

    factoryOf(::GetActivityNotificationsUseCase)
    factoryOf(::GetUnreadCountUseCase)
    factoryOf(::MarkNotificationsReadUseCase)
    factoryOf(::ConfirmRegistrationUseCase)
    factoryOf(::GetKeyStatusUseCase)
    factoryOf(::LoginUseCase)
    factoryOf(::RegisterUseCase)
    factoryOf(::RotatePublicKeyUseCase)
    factoryOf(::SyncDeviceIdUseCase)
    factoryOf(::UpdateDeviceIdUseCase)
    factoryOf(::ClearMessageFromDBUseCase)
    factoryOf(::GetMessageFromDBUseCase)
    factoryOf(::GetReceiverPublicKeyUseCase)
    factoryOf(::SaveMessageInDbUseCase)
    factoryOf(::UploadAttachmentUseCase)
    factoryOf(::AddGroupMembersUseCase)
    factoryOf(::CreateGroupUseCase)
    factoryOf(::GetGroupDetailUseCase)
    factoryOf(::GetGroupMessagesFromDbUseCase)
    factoryOf(::GetMutualFollowersUseCase)
    factoryOf(::ListGroupsUseCase)
    factoryOf(::SaveGroupMessageUseCase)
    factoryOf(::UploadGroupAttachmentUseCase)
    factoryOf(::AddContactUseCase)
    factoryOf(::GetContactsDeltaUseCase)
    factoryOf(::GetContactsUseCase)
    factoryOf(::GetDetailedContactsUseCase)
    factoryOf(::DeleteMyAccountUseCase)
    factoryOf(::FollowUserUseCase)
    factoryOf(::GetAboutUsUseCase)
    factoryOf(::GetBlockedUsersUseCase)
    factoryOf(::GetFollowStatusUseCase)
    factoryOf(::GetFollowersUseCase)
    factoryOf(::GetFollowingUseCase)
    factoryOf(::GetMyProfileUseCase)
    factoryOf(::GetMyReferralSummaryUseCase)
    factoryOf(::GetProfilePostsUseCase)
    factoryOf(::GetProfileUseCase)
    factoryOf(::RemoveFollowerUseCase)
    factoryOf(::UnblockUserUseCase)
    factoryOf(::UnfollowUserUseCase)
    factoryOf(::UpdateMyProfileUseCase)
    factoryOf(::CreatePostReportUseCase)
    factoryOf(::GetReportTypesUseCase)
    factoryOf(::SearchAllUseCase)
    factoryOf(::SearchPostsUseCase)
    factoryOf(::SearchUsersUseCase)
    factoryOf(::AddTrackToPlaylistUseCase)
    factoryOf(::BlockUserUseCase)
    factoryOf(::CreateCommentUseCase)
    factoryOf(::CreatePostUseCase)
    factoryOf(::DeleteCommentUseCase)
    factoryOf(::DeletePostUseCase)
    factoryOf(::DeleteStoryUseCase)
    factoryOf(::EditPostUseCase)
    factoryOf(::GetCommentsUseCase)
    factoryOf(::GetPlaylistTracksUseCase)
    factoryOf(::GetPostUseCase)
    factoryOf(::GetPostsUseCase)
    factoryOf(::GetStoryBundleUseCase)
    factoryOf(::GetStoryFeedUseCase)
    factoryOf(::GetStoryMentionCandidatesUseCase)
    factoryOf(::GetStoryViewersUseCase)
    factoryOf(::IsTrackInPlaylistUseCase)
    factoryOf(::RecordStoryViewUseCase)
    factoryOf(::RemoveTrackFromPlaylistUseCase)
    factoryOf(::ReplyToStoryUseCase)
    factoryOf(::SetStoryLikeUseCase)
    factoryOf(::UploadStoryUseCase)
    factoryOf(::VoteUseCase)

    factoryOf(::ActivityNotificationViewModel)
    factoryOf(::LoginScreenViewModel)
    factoryOf(::PrivateKeyAlertScreenViewModel)
    factoryOf(::RegisterScreenViewModel)
    factory { (chatId: String) ->
        ChatViewModel(
            mediaOutbox = get(),
            payloadReader = get(),
            uiEventBus = get(),
            spref = get(),
            getReceiverPublicKeyUseCase = get(),
            getMessageFromDBUseCase = get(),
            saveMessageInDbUseCase = get(),
            clearMessageFromDBUseCase = get(),
            uploadAttachmentUseCase = get(),
            followUserUseCase = get(),
            chatRepository = get(),
            isTrackInPlaylistUseCase = get(),
            appSocketManager = get(),
            appNotificationController = get(),
            stringResolver = get(),
            appLogger = get(),
            activeChatState = get(),
            audioRecorderFactory = get(),
            messageCrypto = get(),
            deduplicator = get(),
            messageSoundPlayer = get(),
            chatId = chatId,
        )
    }
    factoryOf(::CustomMessageDialogViewModel)
    factoryOf(::MainActivityViewModel)
    factoryOf(::PrivateKeyResetDialogViewModel)
    factory { (groupId: Int, groupName: String?) ->
        AddGroupMembersViewModel(
            stringResolver = get(),
            uiEventBus = get(),
            groupId = groupId,
            initialGroupNameArg = groupName,
            getMutualFollowersUseCase = get(),
            getGroupDetailUseCase = get(),
            addGroupMembersUseCase = get(),
        )
    }
    factoryOf(::CreateGroupViewModel)
    factory { (groupId: Int, groupName: String?, isPublicRoom: Boolean) ->
        GroupChatViewModel(
            mediaOutbox = get(),
            payloadReader = get(),
            uiEventBus = get(),
            spref = get(),
            getGroupDetailUseCase = get(),
            uploadGroupAttachmentUseCase = get(),
            saveGroupMessageUseCase = get(),
            getGroupMessagesFromDbUseCase = get(),
            isTrackInPlaylistUseCase = get(),
            groupRepository = get(),
            appSocketManager = get(),
            appNotificationController = get(),
            stringResolver = get(),
            appConfig = get(),
            appClock = get(),
            appLogger = get(),
            activeGroupState = get(),
            audioRecorderFactory = get(),
            messageCrypto = get(),
            messageSoundPlayer = get(),
            groupId = groupId,
            groupName = groupName,
            isPublicRoom = isPublicRoom,
        )
    }
    factory { (groupId: Int, groupName: String?) ->
        GroupMembersViewModel(
            stringResolver = get(),
            uiEventBus = get(),
            groupId = groupId,
            initialGroupName = groupName,
            getGroupDetailUseCase = get(),
            sPrefManager = get(),
        )
    }
    factory<RealtimeSocketPayloadReader> {
        RealtimeSocketPayloadReader { arguments ->
            arguments.firstNotNullOfOrNull { argument ->
                when (argument) {
                    is JsonObject, is JsonArray -> argument
                    is JSONObject, is JSONArray, is String -> runCatching {
                        Json.parseToJsonElement(argument.toString()).takeIf { it is JsonObject || it is JsonArray }
                    }.getOrNull()
                    is Map<*, *> -> runCatching { Json.parseToJsonElement(JSONObject(argument).toString()) as? JsonObject }.getOrNull()
                    else -> null
                }
            }
        }
    }
    factory {
        MainScreenViewModel(
            uiEventBus = get(),
            addContactUseCase = get(),
            getContactsUseCase = get(),
            getContactsDeltaUseCase = get(),
            getDetailedContactsUseCase = get(),
            listGroupsUseCase = get(),
            isTrackInPlaylistUseCase = get(),
            appSocketManager = get<RealtimeSocketGateway>(),
            networkStatusProvider = get(),
            stringResolver = get(),
            appLogger = get(),
            clock = get(),
            payloadReader = get(),
        )
    }
    factoryOf(::AboutUsViewModel)
    factoryOf(::BlockListViewModel)
    factoryOf(::DeletePostBottomSheetViewModel)
    factory {
        val outbox: AndroidMediaOutbox = get()
        val update: UpdateMyProfileUseCase = get()
        val uploader = ProfileEditUploader { edit, onQueued ->
            val media = listOfNotNull(edit.image, edit.video).map { CreatePostMedia(it.file) }
            if (media.isEmpty()) edit.submitWith(update)
            else outbox.submit(
                MediaSubmissionCommand.Profile(
                    edit.name, edit.bio, edit.shape, edit.image != null, edit.video != null,
                    edit.removeImage, edit.removeVideo,
                ),
                media, Profile.serializer(), onQueued = { onQueued() }, legacy = { edit.submitWith(update) },
            )
        }
        EditProfileViewModel(get(), get(), get(), get(), uploader, get())
    }
    factoryOf(::ProfileFollowListViewModel)
    factory {
        ProfileScreenViewModel(
            stringResolver = get(), uiEventBus = get(), dataStoreUtil = get(), sPrefManager = get(),
            getMyProfileUseCase = get(), getProfileUseCase = get(), getProfilePostsUseCase = get(),
            getFollowStatusUseCase = get(), followUserUseCase = get(), unfollowUserUseCase = get(),
            voteUseCase = get(), addTrackToPlaylistUseCase = get(), getStoryFeedUseCase = get(), appClock = get(),
        )
    }
    factory {
        val clearSession: ClearLocalSessionUseCase = get()
        ProfileSettingsViewModel(get(), get(), get(), clearSession::execute, get())
    }
    factoryOf(::ReferralViewModel)
    factoryOf(::ReportPostBottomSheetViewModel)
    factoryOf(::SearchViewModel)
    factory {
        val startup = AndroidStartupSession(get(), get(), get(), get(), get(), get())
        SplashViewModel(get(), get(), get(), get(), startup::prepare)
    }
    factoryOf(::CreatePostOptionsBottomSheetScreenViewModel)
    factory { (quotedPostId: Long, editPostId: Long) ->
        CreatePostViewModel(
            mediaOutbox = get(),
            stringResolver = get(),
            uiEventBus = get(),
            sPrefManager = get(),
            createPostUseCase = get(),
            editPostUseCase = get(),
            getPostUseCase = get(),
            quotedPostIdArg = quotedPostId,
            editPostIdArg = editPostId,
        )
    }
    factoryOf(::PlaylistBottomSheetViewModel)
    factory { (quotedPostId: Long, editPostId: Long) ->
        PostMusicViewModel(
            mediaOutbox = get(),
            stringResolver = get(),
            uiEventBus = get(),
            sPrefManager = get(),
            createPostUseCase = get(),
            editPostUseCase = get(),
            getPostUseCase = get(),
            quotedPostIdArg = quotedPostId,
            editPostIdArg = editPostId,
        )
    }
    factory {
        val socket = get<RealtimeSocketGateway>()
        val session = get<AuthSessionStore>()
        val recipientKey = get<GetReceiverPublicKeyUseCase>()
        val saveGroupMessage = get<SaveGroupMessageUseCase>()
        SharePostBottomSheetViewModel(
            get(), get(), get(), get(),
            loadRecipientKey = { username -> recipientKey.execute(username).first { it !is Resource.Loading } },
            getGroupDetailUseCase = get(),
            saveGroupMessage = { message -> saveGroupMessage.execute(message).collect { } },
            sPrefManager = session,
            ownPublicKey = session::getPublicKey,
            connectSocket = { socket.connect() },
            send = { event, payload, dedupeKey ->
                when (socket.queueWithRetry(event, payload, dedupeKey)) {
                    RealtimeSocketGateway.EmitWithRetryResult.EMITTED -> SendResult.SENT
                    RealtimeSocketGateway.EmitWithRetryResult.QUEUED -> SendResult.QUEUED
                    RealtimeSocketGateway.EmitWithRetryResult.ALREADY_QUEUED -> SendResult.ALREADY_QUEUED
                    RealtimeSocketGateway.EmitWithRetryResult.QUEUE_FULL -> SendResult.QUEUE_FULL
                    RealtimeSocketGateway.EmitWithRetryResult.FAILED -> SendResult.STORAGE_FAILED
                }
            },
            messageCrypto = get(),
        )
    }
    factory { (postId: Long) ->
        SharedPostDetailsViewModel(
            stringResolver = get(),
            uiEventBus = get(),
            dataStoreUtil = get(),
            getPostUseCase = get(),
            voteUseCase = get(),
            addTrackToPlaylistUseCase = get(),
            postId = postId,
            viewerUsername = get<AuthSessionStore>().getUsername(),
        )
    }
    factoryOf(::ThreadCommentsViewModel)
    factory {
        val outbox = get<AndroidMediaOutbox>()
        val uploadStory = get<UploadStoryUseCase>()
        ThreadViewModel(
            stringResolver = get(),
            uiEventBus = get(),
            getPostsUseCase = get(),
            voteUseCase = get(),
            blockUserUseCase = get(),
            addTrackToPlaylistUseCase = get(),
            isTrackInPlaylistUseCase = get(),
            getStoryFeedUseCase = get(),
            getStoryMentionCandidatesUseCase = get(),
            getStoryBundleUseCase = get(),
            deleteStoryUseCase = get(),
            recordStoryViewUseCase = get(),
            setStoryLikeUseCase = get(),
            getStoryViewersUseCase = get(),
            replyToStoryUseCase = get(),
            submitStory = { media, mentions, onQueued ->
                outbox.submit(
                    MediaSubmissionCommand.Story(mentions),
                    listOf(media),
                    StoryUploadResult.serializer(),
                    onQueued = onQueued,
                    legacy = { uploadStory.execute(media, mentions) },
                )
            },
            followUserUseCase = get(),
            getMyProfileUseCase = get(),
            dataStoreUtil = get(),
            sPrefManager = get(),
            getUnreadCountUseCase = get(),
            appSocketManager = get<RealtimeSocketGateway>(),
            appClock = get(),
        )
    }
    factoryOf(::TrackPlaylistAddersDialogViewModel)
    factoryOf(::AppUpdateViewModel)
}
