package com.dino.message.corefeature.presentation.navigation

import com.dino.message.reportfeature.data.remote.SafetyApi
import com.dino.message.reportfeature.presentation.screen.SafetyControls
import com.dino.message.authfeature.domain.model.AccountKeyRecord
import com.dino.message.chatfeature.data.notification.ActiveChatTracker
import com.dino.message.chatfeature.data.notification.ActiveGroupTracker
import com.dino.message.chatfeature.domain.model.MessageAttachment
import com.dino.message.chatfeature.data.repository.ChatRepositoryImpl
import com.dino.message.chatfeature.data.socket.toSocketAttachment
import com.dino.message.chatfeature.domain.util.MessageDeduplicator
import com.dino.message.chatfeature.domain.usecase.ClearMessageFromDBUseCase
import com.dino.message.chatfeature.domain.usecase.GetMessageFromDBUseCase
import com.dino.message.chatfeature.domain.usecase.GetReceiverPublicKeyUseCase
import com.dino.message.chatfeature.domain.usecase.SaveMessageInDbUseCase
import com.dino.message.chatfeature.domain.usecase.UploadAttachmentUseCase
import com.dino.message.chatfeature.presentation.viewmodel.ChatViewModel
import com.dino.message.groupfeature.data.repository.GroupRepositoryImpl
import com.dino.message.groupfeature.domain.usecase.GetGroupMessagesFromDbUseCase
import com.dino.message.groupfeature.domain.usecase.SaveGroupMessageUseCase
import com.dino.message.groupfeature.domain.usecase.UploadGroupAttachmentUseCase
import com.dino.message.groupfeature.presentation.viewmodel.GroupChatViewModel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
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
import com.dino.message.corefeature.data.socket.SocketRetryPolicy
import com.dino.message.corefeature.data.socket.SharedRealtimeGateway
import com.dino.message.corefeature.data.socket.SocketOutboundQueueStore
import com.dino.message.corefeature.data.upload.ChatMediaRecovery
import com.dino.message.corefeature.data.upload.ForegroundMediaReplay
import com.dino.message.corefeature.data.upload.ForegroundMediaSubmissionOutbox
import com.dino.message.corefeature.data.upload.ApiMediaSubmissionExecutor
import com.dino.message.corefeature.data.upload.PendingFeatureMedia
import com.dino.message.corefeature.data.upload.MediaSubmissionCommand
import com.dino.message.corefeature.data.upload.mediaReplayCapability
import com.dino.message.corefeature.domain.model.asStringResourceContent
import com.dino.message.profilefeature.domain.model.ProfileUpdateImage
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import com.dino.message.threadfeature.domain.model.StoryUploadResult
import kotlinx.coroutines.withContext
import com.dino.message.corefeature.data.upload.MediaReplayRequest
import com.dino.message.corefeature.data.socket.createSharedRealtimeGateway
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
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
import com.dino.message.corefeature.domain.network.NetworkStatusProvider
import com.dino.message.corefeature.domain.resource.StringResolver
import com.dino.message.corefeature.domain.socket.RealtimeSocketPayloadReader
import com.dino.message.corefeature.data.socket.SharedSocketGatewayAdapter
import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.corefeature.domain.session.visibleWhileLoggedIn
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
import com.dino.message.threadfeature.presentation.viewmodel.ThreadViewModel
import com.dino.message.threadfeature.presentation.viewmodel.PlaylistBottomSheetViewModel
import com.dino.message.groupfeature.data.remote.GroupApiServiceImpl
import com.dino.message.groupfeature.domain.repository.GroupMessageStore
import com.dino.message.groupfeature.domain.usecase.AddGroupMembersUseCase
import com.dino.message.groupfeature.domain.usecase.CreateGroupUseCase
import com.dino.message.groupfeature.domain.usecase.GetGroupDetailUseCase
import com.dino.message.groupfeature.domain.usecase.GetMutualFollowersUseCase
import com.dino.message.groupfeature.domain.usecase.ListGroupsUseCase
import com.dino.message.groupfeature.presentation.viewmodel.AddGroupMembersViewModel
import com.dino.message.groupfeature.presentation.viewmodel.CreateGroupViewModel
import com.dino.message.groupfeature.presentation.viewmodel.GroupMembersViewModel
import com.dino.message.mainpage.data.remote.MainApiServiceImpl
import com.dino.message.mainpage.data.repository.MainRepositoryImpl
import com.dino.message.mainpage.presentation.InboxStateHolder
import com.dino.message.mainpage.domain.usecase.AddContactUseCase
import com.dino.message.mainpage.domain.usecase.GetContactsUseCase
import com.dino.message.mainpage.domain.usecase.GetContactsDeltaUseCase
import com.dino.message.mainpage.domain.usecase.GetDetailedContactsUseCase
import com.dino.message.mainpage.presentation.viewmodel.MainScreenViewModel
import com.dino.message.threadfeature.presentation.viewmodel.SharePostBottomSheetViewModel
import com.dino.message.threadfeature.presentation.viewmodel.CreatePostOptionsBottomSheetScreenViewModel
import com.dino.message.threadfeature.presentation.viewmodel.CreatePostViewModel
import com.dino.message.threadfeature.presentation.viewmodel.PostMusicViewModel
import com.dino.message.threadfeature.presentation.viewmodel.TrackPlaylistAddersDialogViewModel
import io.ktor.client.HttpClient
import kotlin.reflect.KClass
import kotlin.time.TimeSource
import kotlinx.serialization.json.JsonElement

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
    private val networkStatus: NetworkStatusProvider? = null,
    groupMessageStore: GroupMessageStore? = null,
    private val strings: StringResolver = FeatureStrings,
    private val conversationServices: MobileConversationServices? = null,
    private val previousDraftKey: (suspend (String, String) -> String?)? = null,
    private val accountKey: () -> AccountKeyRecord? = { null },
    private val canSendEncrypted: () -> Boolean = { true },
    private val onAccountKeyChanged: (() -> Unit)? = null,
) : StateHolderFactory {
    private val groupMessageStore = conversationServices?.groupMessages ?: groupMessageStore
    private val login = session.featureLogin()
    private val partition = checkNotNull(session.messagingAccount(username))
    private fun currentLogin() = featureIdentity.value === (login ?: sessionValues) && session.featureLogin() === login && session.messagingAccount(username) == partition &&
        session.ownsFeatureSession(username)
    private val sessionValues = SPrefManager(FeatureMemoryStore()).apply { setUsername(username) }
    private val featureIdentity = kotlinx.coroutines.flow.MutableStateFlow(login ?: sessionValues)
    private val auth = object : AuthSessionStore by sessionValues, com.dino.message.corefeature.domain.session.LoginChangeSource {
        override val verifiedPeers get() = session.verifiedPeers
        override val loginChanges get() = featureIdentity
        override fun loginIdentity(): Any = login ?: sessionValues
        override fun messagingAccount() = partition.takeIf { currentLogin() }
        override fun getUsername() = username.takeIf { currentLogin() }
        override fun getToken() = session.featureAccessToken(username).takeIf { currentLogin() }.orEmpty()
        override fun setToken(token: String) = Unit
        override fun acceptRefreshedToken(token: String) = currentLogin() && token == getToken()
        override fun getPrivateKey() = if (currentLogin()) accountKey()?.privateKey ?: sessionValues.getPrivateKey() else null
        override fun canSendEncryptedMessages() = currentLogin() && canSendEncrypted()
        override fun allowsLegacyEncryptedQueue() = accountKey()?.replacedOnPhone != true
        override fun getPublicKey() = if (currentLogin()) accountKey()?.publicKey ?: sessionValues.getPublicKey() else null
    }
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
            if (!currentLogin()) throw ShellSessionExpiredException()
            session.renewFeatureAccessToken(previous, username).also {
                if (it.isBlank()) expireSession()
                if (!currentLogin()) throw ShellSessionExpiredException()
            }
        })
    val safetyControls = SafetyControls(SafetyApi(http, auth, api) { username }, baseUrl)
    private val codec = KmpBase64Codec()
    private val threadApi = ThreadApiServiceImpl(
        http, auth, api, NoOpNetworkIssueReporter, strings,
        storyReplies = (outboundQueue as? com.dino.message.corefeature.data.socket.StoryReplyStore)?.let {
            com.dino.message.corefeature.data.socket.StoryReplyJournal(it, createPlatformMessageCrypto(), previousDraftKey)
        },
        appClock = clock, appLogger = logger, base64Codec = codec,
    )
    private val thread = ThreadRepositoryImpl(threadApi)
    private fun createMediaReplay(id: String) = MediaReplayRequest(
        id, { auth.getToken() },
        { token -> currentLogin() && (token.isNotBlank() || session.usesBrowserCookie) },
        expectedAccount = username,
        attachmentTransport = session.attachmentTransport,
    )

    val pendingMedia = attachmentStage?.let { PendingFeatureMedia(it, partition) }

    private fun foregroundReplay(slot: PendingFeatureMedia.Slot) =
        ForegroundMediaReplay({ http.mediaReplayCapability() }, pendingMedia, slot, ::createMediaReplay)

    private fun mobileMediaOutbox(slot: PendingFeatureMedia.Slot) =
        ForegroundMediaSubmissionOutbox(foregroundReplay(slot), mediaExecutor,
            scheduleRecovery = { chatMediaRecovery?.request() }, finish = ::finishMediaSubmission)

    private suspend fun finishMediaSubmission(command: MediaSubmissionCommand, id: String, result: String): Boolean {
        if (!currentLogin()) return false
        val (event, prepared) = when (command) {
            is MediaSubmissionCommand.PrivateAttachment -> "send_message" to command.preparedMessage
            is MediaSubmissionCommand.GroupAttachment -> "send_group_message" to command.preparedMessage
            else -> return true
        }
        val original = Json.parseToJsonElement(prepared).jsonObject
        val message = if (com.dino.message.corefeature.data.socket.TextSubmission.DRAFT in original) {
            com.dino.message.corefeature.data.socket.TextSubmission.renewAttachment(
                original, auth, createPlatformMessageCrypto(), previousDraftKey) ?: return false
        } else original
        if (!currentLogin()) return false
        if (onAccountKeyChanged != null && SocketRetryPolicy.requiresMessagingKey(event, message) &&
            (!canSendEncrypted() || !SocketRetryPolicy.canReplayWithKey(
                message, auth.getPublicKey(), auth.allowsLegacyEncryptedQueue(),
            ))
        ) return false
        val attachment = Json.decodeFromString<MessageAttachment>(result)
        val payload = buildJsonObject {
            message.forEach { (key, value) -> put(key, value) }
            put("type", message["type"] ?: JsonPrimitive(attachment.type))
            put("attachment", attachment.toSocketAttachment())
            put("client_message_id", message["client_message_id"] ?: JsonPrimitive(id))
        }
        return when (checkNotNull(realtime).send(event, payload)) {
            SharedRealtimeGateway.SendResult.SENT, SharedRealtimeGateway.SendResult.QUEUED,
            SharedRealtimeGateway.SendResult.ALREADY_QUEUED -> true
            else -> false
        }
    }

    private var mediaRecovery: Deferred<Boolean>? = null

    fun retryPendingMedia() {
        startPendingMediaRecovery()
    }

    suspend fun waitForPendingMedia(): Boolean {
        if (!currentLogin() || networkStatus?.isConnected() != true) return false
        val recovery = startPendingMediaRecovery()
        return kotlinx.coroutines.coroutineScope {
            val replies = async {
                try {
                    currentLogin() && threadApi.recoverSavedReplies()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
            }
            val gateway = realtime
            gateway?.connect()
            // The foreground may be awaiting this same application-owned job.
            // Closing the feature scope still cancels it on a login change.
            val uploaded = recovery?.await() ?: (pendingMedia == null)
            val flushed = gateway == null || withTimeoutOrNull(10_000) {
                gateway.queuedOutboundCount.first { it == 0 }
            } != null
            replies.await() && uploaded && flushed && currentLogin()
        }
    }

    private fun startPendingMediaRecovery(): Deferred<Boolean>? {
        mediaRecovery?.takeIf { it.isActive }?.let { return it }
        if (!currentLogin() || networkStatus?.isConnected() != true) return null
        val storage = pendingMedia ?: return null
        return messagingScope.async {
            var completed = true
            val slots = PendingFeatureMedia.Slot.entries.sortedBy {
                it != PendingFeatureMedia.Slot.PrivateAttachment && it != PendingFeatureMedia.Slot.GroupAttachment
            }
            for (slot in slots) {
                val ids = try {
                    storage.listIds(slot)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    logger.error("Media", "Could not read staged uploads", error)
                    completed = false
                    continue
                }
                for (id in ids) {
                    try {
                        if (retryMedia(slot, id) != null) completed = false
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        logger.error("Media", "Could not recover a staged upload", error)
                        completed = false
                    }
                }
            }
            completed
        }.also { mediaRecovery = it }
    }

    suspend fun retryMedia(slot: PendingFeatureMedia.Slot, id: String): String? {
        val storage = checkNotNull(pendingMedia)
        return storage.exclusive {
            val entry = storage.read(slot, id) ?: return@exclusive null
            val error = resumeMedia(entry)
            if (error == null) storage.remove(slot, id)
            error
        }
    }

    suspend fun discardMedia(slot: PendingFeatureMedia.Slot, id: String) {
        val storage = checkNotNull(pendingMedia)
        storage.exclusive { storage.remove(slot, id) }
    }

    suspend fun resumeMedia(entry: PendingFeatureMedia.Entry): String? {
        if (!currentLogin()) return "Sign in to the original account to resume uploading."
        val slot = when (entry.submission.command) {
            is MediaSubmissionCommand.PrivateAttachment -> PendingFeatureMedia.Slot.PrivateAttachment
            is MediaSubmissionCommand.GroupAttachment -> PendingFeatureMedia.Slot.GroupAttachment
            else -> null
        }
        val cached = slot?.let { pendingMedia?.uploaded(it, entry.id) }
        if (cached != null) {
            return if (finishMediaSubmission(entry.submission.command, entry.id, cached)) null
            else "Could not queue the uploaded attachment."
        }
        when (http.mediaReplayCapability()) {
            false -> return "This server does not support recovering the upload."
            null -> return "Could not check upload support. Check your connection and retry."
            true -> Unit
        }
        val files = checkNotNull(pendingMedia).files(entry)
        val result = withContext(createMediaReplay(entry.id)) {
            mediaExecutor.submit(entry.submission.command, files)
        }
        return when (result) {
            is Resource.Success -> {
                if (slot != null) pendingMedia?.checkpoint(slot, entry.id, result.data)
                if (!finishMediaSubmission(entry.submission.command, entry.id, result.data)) {
                    return "Could not queue the uploaded attachment."
                }
                if (entry.submission.command is MediaSubmissionCommand.Post) auth.markThreadRefreshAfterPost()
                null
            }
            is Resource.Error -> result.message.resolveWith(strings)
            is Resource.Loading -> "Upload has not completed."
        }
    }

    private val chats = ChatApiServiceImpl(http, auth, api, strings, clock, logger, codec)
    private val contacts = MainRepositoryImpl(MainApiServiceImpl(http, auth, api))
    private val groups = GroupApiServiceImpl(http, auth, api, strings, clock, logger, codec)
    private val messagingScope = MainScope()
    private val chatMediaRecovery by lazy {
        pendingMedia?.takeIf { it.independentFiles }?.let { storage ->
            ChatMediaRecovery(messagingScope, ::currentLogin) {
                var complete = true
                for (slot in listOf(PendingFeatureMedia.Slot.PrivateAttachment, PendingFeatureMedia.Slot.GroupAttachment)) {
                    for (id in storage.listIds(slot)) {
                        if (!currentLogin() || networkStatus?.isConnected() != true) return@ChatMediaRecovery false
                        try {
                            if (retryMedia(slot, id) != null) complete = false
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            complete = false
                        }
                    }
                }
                complete
            }
        }
    }
    private val realtime = outboundQueue?.let {
        createSharedRealtimeGateway(
            baseUrl, auth, it, messagingScope, currentTimeMillis, session.usesBrowserCookie,
            manageMessagingKey = onAccountKeyChanged != null,
            preparer = com.dino.message.corefeature.data.socket.TextPreparer(auth, createPlatformMessageCrypto(), chats, groups, previousDraftKey),
        )
    }

    private val socketAdapter = realtime?.let { SharedSocketGatewayAdapter(it, messagingScope) }
    private val socketPayloadReader = RealtimeSocketPayloadReader { args ->
        args.firstOrNull { it is JsonElement } as? JsonElement
    }
    private val deduplicator = conversationServices?.let { MessageDeduplicator(it.deduplication) }

    private fun socketSubscriptions() = checkNotNull(socketAdapter) { "Mobile routes require the realtime gateway" }

    fun startMessaging() {
        val gateway = realtime ?: return
        chatMediaRecovery?.request()
        messagingScope.launch {
            onAccountKeyChanged?.let { refresh ->
                gateway.registerListener("phone-key", "account_public_key_updated") { refresh() }
            }
            var storyRecovery: kotlinx.coroutines.Job? = null
            gateway.registerListener("story-recovery", "connected") { args ->
                val data = args.firstOrNull() as? JsonObject ?: return@registerListener
                if (currentLogin() && data["username"] == JsonPrimitive(username)) {
                    storyRecovery?.cancel()
                    storyRecovery = messagingScope.launch {
                        threadApi.onStoryReplyCapability(partition, data["story_reply_v2"] == JsonPrimitive(true)) {
                            currentLogin() && gateway.connectionState.value == SharedRealtimeGateway.State.CONNECTED
                        }
                    }
                }
            }
            gateway.connect()
            gateway.connectionState.collect { state ->
                if (state == SharedRealtimeGateway.State.CONNECTED) {
                    chatMediaRecovery?.request()
                    onAccountKeyChanged?.invoke()
                } else storyRecovery?.cancel()
                if (state == SharedRealtimeGateway.State.AUTH_REJECTED) {
                    if (!currentLogin()) return@collect
                    val previous = session.featureAccessToken(username)
                    val refreshed = session.renewFeatureAccessToken(previous, username)
                    if (refreshed.isBlank()) expireSession()
                    else if (refreshed != previous) gateway.connect()
                }
            }
        }
    }

    fun close() {
        featureIdentity.value = Any()
        messagingScope.cancel()
        conversationServices?.close?.invoke()
    }

    private suspend fun expireSession() {
        clearMessagingSession()
        conversationServices?.clear?.invoke()
        onSessionExpired()
    }

    private suspend fun clearMessagingSession() {
        featureIdentity.value = Any()
        try {
            realtime?.disconnect(clearListeners = true)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logger.error("Messaging", "Could not clear the signed-out account's message queue", error)
        }
    }

    private val profileApi = ProfileApiServiceImpl(http, auth, api, clock, logger, codec)
    private val profiles = ProfileRepositoryImpl(profileApi)
    private val mediaExecutor = ApiMediaSubmissionExecutor(chats, groups, profileApi, threadApi)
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
            ChatViewModel::class -> {
                val services = checkNotNull(conversationServices)
                val repository = ChatRepositoryImpl(chats, services.privateMessages)
                ChatViewModel(
                    uiEventBus = events,
                    spref = auth,
                    getReceiverPublicKeyUseCase = GetReceiverPublicKeyUseCase(repository),
                    getMessageFromDBUseCase = GetMessageFromDBUseCase(repository),
                    saveMessageInDbUseCase = SaveMessageInDbUseCase(repository),
                    clearMessageFromDBUseCase = ClearMessageFromDBUseCase(repository),
                    mediaOutbox = mobileMediaOutbox(PendingFeatureMedia.Slot.PrivateAttachment),
                    payloadReader = socketPayloadReader,
                    uploadAttachmentUseCase = UploadAttachmentUseCase(repository),
                    followUserUseCase = follow,
                    chatRepository = repository,
                    isTrackInPlaylistUseCase = IsTrackInPlaylistUseCase(thread),
                    appSocketManager = socketSubscriptions(),
                    appNotificationController = services.notifications,
                    stringResolver = strings,
                    appLogger = logger,
                    activeChatState = ActiveChatTracker,
                    audioRecorderFactory = services.recorderFactory,
                    messageCrypto = createPlatformMessageCrypto(),
                    deduplicator = checkNotNull(deduplicator),
                    messageSoundPlayer = services.sounds,
                    chatId = parameters.single() as String,
                )
            }
            GroupChatViewModel::class -> {
                val services = checkNotNull(conversationServices)
                val repository = GroupRepositoryImpl(groups, services.groupMessages)
                GroupChatViewModel(
                    uiEventBus = events,
                    spref = auth,
                    getGroupDetailUseCase = GetGroupDetailUseCase(repository),
                    mediaOutbox = mobileMediaOutbox(PendingFeatureMedia.Slot.GroupAttachment),
                    payloadReader = socketPayloadReader,
                    uploadGroupAttachmentUseCase = UploadGroupAttachmentUseCase(repository),
                    saveGroupMessageUseCase = SaveGroupMessageUseCase(repository),
                    getGroupMessagesFromDbUseCase = GetGroupMessagesFromDbUseCase(repository),
                    isTrackInPlaylistUseCase = IsTrackInPlaylistUseCase(thread),
                    groupRepository = repository,
                    appSocketManager = socketSubscriptions(),
                    appNotificationController = services.notifications,
                    stringResolver = strings,
                    appConfig = config,
                    appClock = clock,
                    appLogger = logger,
                    activeGroupState = ActiveGroupTracker,
                    audioRecorderFactory = services.recorderFactory,
                    messageCrypto = createPlatformMessageCrypto(),
                    messageSoundPlayer = services.sounds,
                    groupId = parameters[0] as Int,
                    groupName = parameters[1] as String?,
                    isPublicRoom = parameters[2] as Boolean,
                )
            }
            InboxStateHolder::class -> InboxStateHolder(contacts, groups::listGroups, events, socketAdapter, ::currentLogin)
            MainScreenViewModel::class -> MainScreenViewModel(
                events, AddContactUseCase(contacts), GetContactsUseCase(contacts),
                GetContactsDeltaUseCase(contacts), GetDetailedContactsUseCase(contacts),
                ListGroupsUseCase(groups), IsTrackInPlaylistUseCase(thread), socketSubscriptions(),
                checkNotNull(networkStatus) { "Mobile inbox requires network status" },
                strings, logger, clock, socketPayloadReader,
            )
            SharePostBottomSheetViewModel::class -> {
                val gateway = checkNotNull(realtime) { "Post sharing requires the realtime gateway" }
                val store = checkNotNull(groupMessageStore) { "Post sharing requires the group message store" }
                val keyApi = session as AccountKeyApi
                SharePostBottomSheetViewModel(
                    strings, events, GetDetailedContactsUseCase(contacts), ListGroupsUseCase(groups),
                    useDurableDrafts = onAccountKeyChanged != null,
                    loadRecipientKey = chats::getReceiverPublicKey,
                    getGroupDetailUseCase = GetGroupDetailUseCase(groups),
                    saveGroupMessage = store::saveGroupMessage,
                    sPrefManager = auth,
                    ownPublicKey = { if (onAccountKeyChanged != null) auth.getPublicKey() else keyApi.currentKey().publicKey },
                    connectSocket = { messagingScope.launch { gateway.connect() } },
                    send = { event, payload, key -> gateway.send(event, payload, key) },
                    messageCrypto = createPlatformMessageCrypto(),
                )
            }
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
            PlaylistBottomSheetViewModel::class -> PlaylistBottomSheetViewModel(
                strings, settings, GetPlaylistTracksUseCase(thread), RemoveTrackFromPlaylistUseCase(thread), addTrack,
            )
            CreatePostOptionsBottomSheetScreenViewModel::class -> CreatePostOptionsBottomSheetScreenViewModel(events)
            CreatePostViewModel::class -> CreatePostViewModel(
                strings, events, auth, mobileMediaOutbox(PendingFeatureMedia.Slot.Post),
                CreatePostUseCase(thread), EditPostUseCase(thread), GetPostUseCase(thread),
                parameters[0] as Long, parameters[1] as Long,
            )
            PostMusicViewModel::class -> PostMusicViewModel(
                strings, events, auth, mobileMediaOutbox(PendingFeatureMedia.Slot.Post),
                CreatePostUseCase(thread), EditPostUseCase(thread), GetPostUseCase(thread),
                parameters[0] as Long, parameters[1] as Long,
            )
            TrackPlaylistAddersDialogViewModel::class -> TrackPlaylistAddersDialogViewModel(events)
            StoriesStateHolder::class -> StoriesStateHolder(thread, strings, foregroundReplay(PendingFeatureMedia.Slot.Story))
            PostComposerStateHolder::class -> PostComposerStateHolder(
                thread, strings, parameters[0] as Long?, parameters[1] as Long?, parameters[2] as Boolean, foregroundReplay(PendingFeatureMedia.Slot.Post),
            )
            FeedStateHolder::class -> FeedStateHolder(events, feed, unread, vote, strings, blockUser = BlockUserUseCase(thread), addTrack = addTrack, myProfile = myProfile)
            ThreadViewModel::class -> {
                val outbox = mobileMediaOutbox(PendingFeatureMedia.Slot.Story)
                ThreadViewModel(
                    stringResolver = strings,
                    uiEventBus = events,
                    getPostsUseCase = feed,
                    voteUseCase = vote,
                    blockUserUseCase = BlockUserUseCase(thread),
                    addTrackToPlaylistUseCase = addTrack,
                    isTrackInPlaylistUseCase = IsTrackInPlaylistUseCase(thread),
                    getStoryFeedUseCase = GetStoryFeedUseCase(thread),
                    getStoryMentionCandidatesUseCase = GetStoryMentionCandidatesUseCase(thread),
                    getStoryBundleUseCase = GetStoryBundleUseCase(thread),
                    deleteStoryUseCase = DeleteStoryUseCase(thread),
                    recordStoryViewUseCase = RecordStoryViewUseCase(thread),
                    setStoryLikeUseCase = SetStoryLikeUseCase(thread),
                    getStoryViewersUseCase = GetStoryViewersUseCase(thread),
                    replyToStoryUseCase = ReplyToStoryUseCase(thread),
                    submitStory = { media, mentions, onQueued ->
                        outbox.submit(
                            MediaSubmissionCommand.Story(mentions), listOf(media),
                            StoryUploadResult.serializer(), onQueued = onQueued,
                            legacy = { UploadStoryUseCase(thread).execute(media, mentions) },
                        )
                    },
                    followUserUseCase = follow,
                    getMyProfileUseCase = myProfile,
                    dataStoreUtil = settings,
                    sPrefManager = auth,
                    getUnreadCountUseCase = unread,
                    appSocketManager = socketSubscriptions(),
                    appClock = clock,
                )
            }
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
                    mediaRecovery?.cancelAndJoin()
                    clearMessagingSession()
                    try {
                        conversationServices?.clear?.invoke()
                        // Retain account-scoped staged files until committed handoff or explicit cancellation.
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        logger.error("Messaging", "Could not clear all signed-out account data", error)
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
                        } else replay.exclusive {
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
                            } catch (_: Exception) {
                                emit(Resource.Error(AppStringKey.ProfileMediaPrepareFailed.asStringResourceContent()))
                                return@exclusive
                            }
                            val submission = edit.copy(
                                image = edit.image?.let { ProfileUpdateImage(prepared.files.first().file) },
                                video = edit.video?.let { ProfileUpdateImage(prepared.files.last().file) },
                            )
                            emitAll(submission.submitWith(update).flowOn(prepared.context).onEach {
                                if (it is Resource.Success) replay.completed(prepared)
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
                        }, page.nextBefore.takeIf { page.hasMore }, page.recipientBinding)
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
            currentLogin = ::currentLogin,
            account = partition,
            submissions = realtime?.let {
                auth.visibleWhileLoggedIn(auth.loginIdentity(), partition, it.submissions(partition, conversation))
            },
            cachedRecipient = (route as? AppRoute.Chat)?.let { auth.verifiedPeers?.read(partition, it.chatId) },
            recordRecipient = { binding ->
                if (route is AppRoute.Chat && currentLogin()) auth.verifiedPeers?.record(partition, route.chatId, binding)
            },
            verifyRecipient = if (route !is AppRoute.Chat) null else ({
                chats.getReceiverPublicKey(route.chatId)
            }),
            readCache = if (historyCache == null) null else ({ suffix -> historyCache.read(partition, conversation + suffix) }),
            writeCache = if (historyCache == null) null else ({ suffix, page -> historyCache.write(partition, conversation + suffix, page) }),
            attachmentStage = attachmentStage?.let { EncryptedConversationAttachmentStage(it, partition, conversation) },
            receipts = realtime?.let { ConversationReceipts(route, username, it) },
            gateway = realtime,
            sendMessage = realtime?.let { gateway ->
                val sender = ConversationSender(
                    chats, groups, createPlatformMessageCrypto(), gateway, auth,
                    attachmentReplay = attachmentStage?.let { ::createMediaReplay },
                )
                val send: suspend (String, String, String, ReadableMediaFile?, String?) -> SharedRealtimeGateway.SendResult =
                    { id, body, key, file, binding -> sender.send(route, id, body, key, file, binding) }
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
    is Resource.Error -> Resource.Error(message, httpStatus = httpStatus)
    is Resource.Loading -> Resource.Loading()
}

internal object FeatureLogger : AppLogger {
    override fun debug(tag: String, message: String) = Unit
    override fun warning(tag: String, message: String, throwable: Throwable?) = Unit
    override fun error(tag: String, message: String, throwable: Throwable?) = Unit
}

internal object FeatureStrings : StringResolver {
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
