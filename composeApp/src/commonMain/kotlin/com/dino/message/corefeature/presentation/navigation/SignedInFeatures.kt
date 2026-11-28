package com.dino.message.corefeature.presentation.navigation

import com.dino.message.threadfeature.presentation.viewmodel.PostComposerStateHolder
import com.dino.message.threadfeature.presentation.viewmodel.StoriesStateHolder
import com.dino.message.threadfeature.presentation.viewmodel.PlaylistStateHolder
import com.dino.message.activitynotificationfeature.data.remote.ActivityNotificationApiServiceImpl
import com.dino.message.activitynotificationfeature.data.repository.ActivityNotificationRepositoryImpl
import com.dino.message.activitynotificationfeature.domain.usecase.GetActivityNotificationsUseCase
import com.dino.message.activitynotificationfeature.domain.usecase.GetUnreadCountUseCase
import com.dino.message.activitynotificationfeature.domain.usecase.MarkNotificationsReadUseCase
import com.dino.message.activitynotificationfeature.presentation.viewmodel.ActivityNotificationViewModel
import com.dino.message.chatfeature.data.remote.ChatApiServiceImpl
import com.dino.message.chatfeature.presentation.viewmodel.ConversationHistoryStateHolder
import com.dino.message.chatfeature.presentation.viewmodel.ConversationHistoryCache
import com.dino.message.chatfeature.presentation.viewmodel.AttachmentStageStorage
import com.dino.message.chatfeature.presentation.viewmodel.EncryptedConversationAttachmentStage
import com.dino.message.chatfeature.presentation.viewmodel.ConversationSender
import com.dino.message.chatfeature.presentation.viewmodel.ConversationReceipts
import com.dino.message.corefeature.data.socket.SharedRealtimeGateway
import com.dino.message.corefeature.data.socket.SocketOutboundQueueStore
import com.dino.message.corefeature.data.upload.ForegroundMediaReplay
import com.dino.message.corefeature.data.upload.PendingFeatureMedia
import com.dino.message.corefeature.data.upload.MediaSubmissionCommand
import com.dino.message.corefeature.data.upload.mediaReplayCapability
import com.dino.message.corefeature.domain.model.asStringResourceContent
import com.dino.message.profilefeature.domain.model.ProfileUpdateImage
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import kotlinx.coroutines.withContext
import com.dino.message.corefeature.data.upload.MediaReplayRequest
import com.dino.message.corefeature.data.socket.createSharedRealtimeGateway
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import com.dino.message.corefeature.data.crypto.KmpBase64Codec
import com.dino.message.corefeature.data.crypto.createPlatformMessageCrypto
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.data.remote.CommonNetworkExceptionClassifier
import com.dino.message.corefeature.data.remote.NoOpNetworkIssueReporter
import com.dino.message.corefeature.data.remote.util.HttpAPIUtil
import com.dino.message.corefeature.data.spref.SPrefManager
import com.dino.message.corefeature.data.spref.SecureKeyValueStore
import com.dino.message.corefeature.domain.config.AppConfig
import com.dino.message.corefeature.domain.logging.AppLogger
import com.dino.message.corefeature.domain.model.AppStringKey
import com.dino.message.corefeature.domain.resource.StringResolver
import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.corefeature.domain.settings.AppSettingsStore
import com.dino.message.corefeature.domain.system.AppClock
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.StateHolderFactory
import com.dino.message.profilefeature.data.remote.ProfileApiServiceImpl
import com.dino.message.profilefeature.data.repository.ProfileRepositoryImpl
import com.dino.message.profilefeature.domain.share.ReferralShareLauncher
import com.dino.message.profilefeature.domain.usecase.*
import com.dino.message.profilefeature.presentation.viewmodel.*
import com.dino.message.reportfeature.data.remote.ReportApiServiceImpl
import com.dino.message.reportfeature.data.repository.ReportRepositoryImpl
import com.dino.message.reportfeature.domain.usecase.CreatePostReportUseCase
import com.dino.message.reportfeature.domain.usecase.GetReportTypesUseCase
import com.dino.message.reportfeature.presentation.viewmodel.ReportPostBottomSheetViewModel
import com.dino.message.searchfeature.data.remote.SearchApiServiceImpl
import com.dino.message.searchfeature.data.repository.SearchRepositoryImpl
import com.dino.message.searchfeature.domain.usecase.SearchAllUseCase
import com.dino.message.searchfeature.domain.usecase.SearchPostsUseCase
import com.dino.message.searchfeature.domain.usecase.SearchUsersUseCase
import com.dino.message.searchfeature.presentation.viewmodel.SearchViewModel
import com.dino.message.threadfeature.data.remote.ThreadApiServiceImpl
import com.dino.message.threadfeature.data.repository.ThreadRepositoryImpl
import com.dino.message.threadfeature.domain.usecase.*
import com.dino.message.threadfeature.presentation.viewmodel.SharedPostDetailsViewModel
import com.dino.message.threadfeature.presentation.viewmodel.FeedStateHolder
import com.dino.message.threadfeature.presentation.viewmodel.ThreadCommentsViewModel
import com.dino.message.groupfeature.data.remote.GroupApiServiceImpl
import com.dino.message.groupfeature.domain.usecase.AddGroupMembersUseCase
import com.dino.message.groupfeature.domain.usecase.CreateGroupUseCase
import com.dino.message.groupfeature.domain.usecase.GetGroupDetailUseCase
import com.dino.message.groupfeature.domain.usecase.GetMutualFollowersUseCase
import com.dino.message.groupfeature.presentation.viewmodel.AddGroupMembersViewModel
import com.dino.message.groupfeature.presentation.viewmodel.CreateGroupViewModel
import com.dino.message.groupfeature.presentation.viewmodel.GroupMembersViewModel
import com.dino.message.mainpage.data.remote.MainApiServiceImpl
import com.dino.message.mainpage.data.repository.MainRepositoryImpl
import com.dino.message.mainpage.presentation.InboxStateHolder
import io.ktor.client.HttpClient
import kotlin.reflect.KClass
import kotlin.time.TimeSource

internal class SignedInFeatures(
    private val http: HttpClient,
    baseUrl: String,
    private val session: ShellSession,
    private val username: String,
    private val settings: AppSettingsStore,
    private val events: UiEventBus,
    private val share: ReferralShareLauncher,
    currentTimeMillis: () -> Long,
    private val onSessionExpired: () -> Unit,
    private val endSession: (suspend () -> Unit) -> Unit,
    outboundQueue: SocketOutboundQueueStore?,
    private val historyCache: ConversationHistoryCache?,
    private val attachmentStage: AttachmentStageStorage?,
) : StateHolderFactory {
    private val sessionValues = SPrefManager(FeatureMemoryStore()).apply { setUsername(username) }
    private val auth = object : AuthSessionStore by sessionValues {
        override fun getToken() = session.featureAccessToken()
        override fun setToken(token: String) = Unit
    }
    private val strings = FeatureStrings
    private val logger = FeatureLogger
    private val clock = object : AppClock {
        private val start = TimeSource.Monotonic.markNow()
        override fun currentTimeMillis() = currentTimeMillis.invoke()
        override fun uptimeMillis() = start.elapsedNow().inWholeMilliseconds
    }
    private val config = object : AppConfig {
        override val baseUrl = baseUrl
        override val isDebug = false
        override val versionName = ""
        override val versionCode = 0
        override val buildType = ""
        override val authPasswordRequireSymbol = false
    }
    private val api = HttpAPIUtil(auth, CommonNetworkExceptionClassifier, logger, events, appConfig = config,
        renewFeatureSession = { previous ->
            session.renewFeatureAccessToken(previous).also { if (it.isBlank()) expireSession() }
        })
    private val codec = KmpBase64Codec()
    private val thread = ThreadRepositoryImpl(
        ThreadApiServiceImpl(http, auth, api, NoOpNetworkIssueReporter, strings,
            appClock = clock, appLogger = logger, base64Codec = codec),
    )
    private fun createMediaReplay(id: String) = MediaReplayRequest(
        id, session::featureAccessToken,
        { token -> token.isNotBlank() || session.usesBrowserCookie },
        expectedAccount = username,
    )

    val pendingMedia = attachmentStage?.let { PendingFeatureMedia(it, username) }

    private fun foregroundReplay(slot: PendingFeatureMedia.Slot) =
        ForegroundMediaReplay(http, pendingMedia, slot, ::createMediaReplay)

    suspend fun resumeMedia(entry: PendingFeatureMedia.Entry): String? {
        when (http.mediaReplayCapability()) {
            false -> return "This server does not support recovering the upload."
            null -> return "Could not check upload support. Check your connection and retry."
            true -> Unit
        }
        val files = checkNotNull(pendingMedia).files(entry)
        val result = withContext(createMediaReplay(entry.id)) {
            when (val command = entry.submission.command) {
                is MediaSubmissionCommand.Post -> if (command.postId == null) {
                    thread.createPost(command.text, files, command.followersOnly == true, command.quotedPostId)
                } else {
                    thread.editPost(command.postId, command.text, files, command.keepMediaIds, command.followersOnly)
                }
                is MediaSubmissionCommand.Story -> thread.uploadStory(files.single(), command.mentions)
                is MediaSubmissionCommand.Profile -> profiles.updateMyProfile(
                    command.name, command.bio, command.shape,
                    if (command.hasImage) ProfileUpdateImage(files.first().file) else null,
                    if (command.hasVideo) ProfileUpdateImage(files.last().file) else null,
                    command.removeImage, command.removeVideo,
                )
                else -> error("Unsupported pending upload")
            }
        }
        return when (result) {
            is Resource.Success -> null
            is Resource.Error -> result.message.resolveWith(strings)
            is Resource.Loading -> "Upload has not completed."
        }
    }

    private val chats = ChatApiServiceImpl(http, auth, api, strings, clock, logger, codec)
    private val contacts = MainRepositoryImpl(MainApiServiceImpl(http, auth, api))
    private val groups = GroupApiServiceImpl(http, auth, api, strings, clock, logger, codec)
    private val messagingScope = MainScope()
    private val realtime = outboundQueue?.let {
        createSharedRealtimeGateway(baseUrl, auth, it, messagingScope, currentTimeMillis, session.usesBrowserCookie)
    }

    fun startMessaging() {
        val gateway = realtime ?: return
        messagingScope.launch {
            gateway.connect()
            gateway.connectionState.collect { state ->
                if (state == SharedRealtimeGateway.State.AUTH_REJECTED) {
                    val previous = session.featureAccessToken()
                    val refreshed = session.renewFeatureAccessToken(previous)
                    if (refreshed.isBlank()) expireSession()
                    else if (refreshed != previous) gateway.connect()
                }
            }
        }
    }

    fun close() = messagingScope.cancel()

    private suspend fun expireSession() {
        clearMessagingSession()
        onSessionExpired()
    }

    private suspend fun clearMessagingSession() {
        try {
            realtime?.disconnect(clearListeners = true)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logger.error("Messaging", "Could not clear the signed-out account's message queue", error)
        }
    }

    private val profiles = ProfileRepositoryImpl(ProfileApiServiceImpl(http, auth, api, clock, logger, codec))
    private val search = SearchRepositoryImpl(SearchApiServiceImpl(http, auth, api))
    private val reports = ReportRepositoryImpl(ReportApiServiceImpl(http, auth, api))
    private val activity = ActivityNotificationRepositoryImpl(ActivityNotificationApiServiceImpl(http, auth, api))
    private val follow = FollowUserUseCase(profiles)
    private val unfollow = UnfollowUserUseCase(profiles)
    private val followStatus = GetFollowStatusUseCase(profiles)
    private val createComment = CreateCommentUseCase(thread)
    private val vote = VoteUseCase(thread)
    private val addTrack = AddTrackToPlaylistUseCase(thread)
    private val myProfile = GetMyProfileUseCase(profiles)
    private val unread = GetUnreadCountUseCase(activity)
    private val feed = GetPostsUseCase(thread)

    override fun <T : Any> create(holderClass: KClass<T>, parameters: List<Any?>): T {
        val holder = when (holderClass) {
            ConversationHistoryStateHolder::class -> conversationHistory(parameters.single() as AppRoute.Screen)
            InboxStateHolder::class -> InboxStateHolder(contacts, groups::listGroups, events)
            CreateGroupViewModel::class -> CreateGroupViewModel(
                strings, events, CreateGroupUseCase(groups), GetMutualFollowersUseCase(groups),
            )
            GroupMembersViewModel::class -> GroupMembersViewModel(
                strings, events, parameters[0] as Int, parameters[1] as String?, GetGroupDetailUseCase(groups), auth,
            )
            AddGroupMembersViewModel::class -> AddGroupMembersViewModel(
                strings, events, parameters[0] as Int, parameters[1] as String?,
                GetMutualFollowersUseCase(groups), GetGroupDetailUseCase(groups), AddGroupMembersUseCase(groups),
            )
            PlaylistStateHolder::class -> PlaylistStateHolder(thread, strings)
            StoriesStateHolder::class -> StoriesStateHolder(thread, strings, foregroundReplay(PendingFeatureMedia.Slot.Story))
            PostComposerStateHolder::class -> PostComposerStateHolder(
                thread, strings, parameters[0] as Long?, parameters[1] as Long?, parameters[2] as Boolean, foregroundReplay(PendingFeatureMedia.Slot.Post),
            )
            FeedStateHolder::class -> FeedStateHolder(events, feed, unread, vote, strings, blockUser = BlockUserUseCase(thread), addTrack = addTrack)
            SearchViewModel::class -> SearchViewModel(
                strings, events, settings, SearchUsersUseCase(search), SearchPostsUseCase(search),
                SearchAllUseCase(search), vote, addTrack,
            )
            ActivityNotificationViewModel::class -> ActivityNotificationViewModel(
                strings, events, GetActivityNotificationsUseCase(activity), MarkNotificationsReadUseCase(activity),
                followStatus, follow, createComment,
            )
            ProfileScreenViewModel::class -> ProfileScreenViewModel(
                strings, events, settings, auth, myProfile, GetProfileUseCase(profiles),
                GetProfilePostsUseCase(profiles), followStatus, follow, unfollow, vote, addTrack, null, clock,
            )
            ProfileFollowListViewModel::class -> ProfileFollowListViewModel(
                strings, events, auth, GetFollowersUseCase(profiles), GetFollowingUseCase(profiles),
                RemoveFollowerUseCase(profiles), unfollow,
            )
            ProfileSettingsViewModel::class -> ProfileSettingsViewModel(
                strings, events, DeleteMyAccountUseCase(profiles), { endSession {
                    clearMessagingSession()
                    val storage = pendingMedia
                    if (storage != null) {
                        try {
                            for (slot in PendingFeatureMedia.Slot.entries) {
                                storage.read(slot)?.let { storage.remove(slot, it.id) }
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            logger.error("Media", "Could not clear pending uploads for the signed-out account", error)
                        }
                    }
                } },
                settings, endSessionNavigates = true,
            )
            BlockListViewModel::class -> BlockListViewModel(
                strings, events, GetBlockedUsersUseCase(profiles), UnblockUserUseCase(profiles),
            )
            AboutUsViewModel::class -> AboutUsViewModel(strings, events, GetAboutUsUseCase(profiles))
            ReferralViewModel::class -> ReferralViewModel(strings, events, settings, GetMyReferralSummaryUseCase(profiles), share, clock)
            SharedPostDetailsViewModel::class -> SharedPostDetailsViewModel(
                strings, events, settings, GetPostUseCase(thread), vote, addTrack, parameters.single() as Long, auth.getUsername(),
            )
            ThreadCommentsViewModel::class -> ThreadCommentsViewModel(
                strings, events, GetCommentsUseCase(thread), createComment, DeleteCommentUseCase(thread), vote, auth,
            )
            ReportPostBottomSheetViewModel::class -> ReportPostBottomSheetViewModel(
                strings, events, GetReportTypesUseCase(reports), CreatePostReportUseCase(reports),
            )
            DeletePostBottomSheetViewModel::class -> DeletePostBottomSheetViewModel(strings, events, DeletePostUseCase(thread))
            EditProfileViewModel::class -> {
                val update = UpdateMyProfileUseCase(profiles)
                val replay = foregroundReplay(PendingFeatureMedia.Slot.Profile)
                val uploader = ProfileEditUploader { edit, _ ->
                    flow {
                        if (edit.image == null && edit.video == null) {
                            emitAll(edit.submitWith(update))
                        } else {
                            val prepared = try {
                                replay.prepare(
                                    edit,
                                    MediaSubmissionCommand.Profile(
                                        edit.name, edit.bio, edit.shape, edit.image != null, edit.video != null,
                                        edit.removeImage, edit.removeVideo,
                                    ),
                                    listOfNotNull(edit.image, edit.video).map { CreatePostMedia(it.file) },
                                )
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                emit(Resource.Error((failure.message ?: "Could not prepare the upload. Try again.").asStringResourceContent()))
                                return@flow
                            }
                            val submission = edit.copy(
                                image = edit.image?.let { ProfileUpdateImage(prepared.files.first().file) },
                                video = edit.video?.let { ProfileUpdateImage(prepared.files.last().file) },
                            )
                            emitAll(submission.submitWith(update).flowOn(prepared.context).onEach {
                                if (it is Resource.Success) replay.completed()
                            })
                        }
                    }
                }
                EditProfileViewModel(strings, events, settings, myProfile, uploader, clock)
            }
            else -> error("Unsupported signed-in state holder: ${holderClass.simpleName}")
        }
        @Suppress("UNCHECKED_CAST")
        return holder as T
    }
    private fun conversationHistory(route: AppRoute.Screen): ConversationHistoryStateHolder {
        val conversation = when (route) {
            is AppRoute.Chat -> "private:${route.chatId}"
            is AppRoute.GroupChat -> "group:${route.groupId}"
            else -> error("Unsupported conversation route")
        }
        return ConversationHistoryStateHolder(
            fetch = { before ->
                when (route) {
                    is AppRoute.Chat -> chats.getPrivateHistory(route.chatId, 50, before).mapPage { page ->
                        ConversationHistoryStateHolder.Page(page.messages.map { row ->
                            ConversationHistoryStateHolder.Row(
                                row.messageId, row.from, row.timestamp, row.message, row.encryptedKey,
                                isPlaintextStoryMessage(row.attachment?.type, row.encryptedKey), row.attachment, row.type, row.reactions,
                            )
                        }, page.nextBefore.takeIf { page.hasMore })
                    }
                    is AppRoute.GroupChat -> groups.getGroupHistory(route.groupId, 50, before).mapPage { page ->
                        ConversationHistoryStateHolder.Page(page.messages.map { row ->
                            ConversationHistoryStateHolder.Row(
                                row.messageId, row.from, row.timestamp, row.message,
                                row.encryptedKeys?.get(auth.getUsername()) ?: row.encryptedKey,
                                row.encryptionMode == "none", row.attachment, row.type, row.reactions,
                            )
                        }, page.nextBefore.takeIf { page.hasMore })
                    }
                    else -> error("Unsupported conversation route")
                }
            },
            crypto = createPlatformMessageCrypto(),
            events = events,
            readCache = if (historyCache == null) null else ({ historyCache.read(username, conversation) }),
            writeCache = if (historyCache == null) null else ({ page -> historyCache.write(username, conversation, page) }),
            attachmentStage = attachmentStage?.let { EncryptedConversationAttachmentStage(it, username, conversation) },
            receipts = realtime?.let { ConversationReceipts(route, username, it) },
            gateway = realtime,
            sendMessage = realtime?.let { gateway ->
                val sender = ConversationSender(
                    chats, groups, createPlatformMessageCrypto(), gateway,
                    attachmentReplay = attachmentStage?.let { ::createMediaReplay },
                )
                val send: suspend (String, String, String, ReadableMediaFile?) -> SharedRealtimeGateway.SendResult =
                    { id, body, key, file -> sender.send(route, id, body, key, file) }
                send
            },
        )
    }

}

private fun isPlaintextStoryMessage(attachmentType: String?, encryptedKey: String?): Boolean {
    val storyTypes = setOf("story_reply", "story_mention")
    return attachmentType?.trim()?.lowercase() in storyTypes || encryptedKey?.trim()?.lowercase() in storyTypes
}

private inline fun <T, R> Resource<T>.mapPage(transform: (T) -> R): Resource<R> = when (this) {
    is Resource.Success -> Resource.Success(transform(data))
    is Resource.Error -> Resource.Error(message)
    is Resource.Loading -> Resource.Loading()
}

private object FeatureLogger : AppLogger {
    override fun debug(tag: String, message: String) = Unit
    override fun warning(tag: String, message: String, throwable: Throwable?) = Unit
    override fun error(tag: String, message: String, throwable: Throwable?) = Unit
}

private object FeatureStrings : StringResolver {
    override fun resolve(key: AppStringKey, vararg args: Any): String = when (key) {
        AppStringKey.ErrorUnauthorized -> "Sign-in required."
        AppStringKey.ErrorForbidden -> "You do not have permission to do this."
        AppStringKey.ErrorNotFound -> "This item could not be found."
        AppStringKey.NetworkError -> "Could not reach the server. Try again."
        AppStringKey.ErrorRequestTimedOut -> "The request timed out. Try again."
        AppStringKey.ReportPostSelectTypeError -> "Select a report reason."
        else -> "The request could not be completed. Try again."
    }
}

private class FeatureMemoryStore : SecureKeyValueStore {
    private val values = mutableMapOf<String, Any>()
    override fun putString(key: String, value: String) { values[key] = value }
    override fun getString(key: String, defaultValue: String?) = values[key] as? String ?: defaultValue
    override fun putBoolean(key: String, value: Boolean) { values[key] = value }
    override fun getBoolean(key: String, defaultValue: Boolean) = values[key] as? Boolean ?: defaultValue
    override fun putLong(key: String, value: Long) { values[key] = value }
    override fun getLong(key: String, defaultValue: Long) = values[key] as? Long ?: defaultValue
    override fun remove(key: String): SecureKeyValueStore = apply { values.remove(key) }
    override fun clear() { values.clear() }
    override fun apply() = Unit
}
