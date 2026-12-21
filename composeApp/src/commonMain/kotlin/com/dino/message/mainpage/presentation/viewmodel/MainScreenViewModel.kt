package com.dino.message.mainpage.presentation.viewmodel

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import com.dino.message.corefeature.domain.model.AppStringKey
import com.dino.message.corefeature.domain.logging.AppLogger
import com.dino.message.corefeature.domain.network.NetworkStatusProvider
import com.dino.message.corefeature.domain.resource.StringResolver
import com.dino.message.corefeature.domain.socket.RealtimeSocketEvents
import com.dino.message.corefeature.domain.socket.RealtimeSocketSubscriptions
import com.dino.message.corefeature.domain.socket.RealtimeSocketPayloadReader
import com.dino.message.corefeature.presentation.platform.PlatformUiEffect
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEvent
import com.dino.message.corefeature.presentation.viewmodel.HaveUIEventImpl
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import com.dino.message.groupfeature.domain.model.Group
import com.dino.message.groupfeature.domain.usecase.ListGroupsUseCase
import com.dino.message.mainpage.domain.model.DetailedContact
import com.dino.message.mainpage.domain.model.MessageList
import com.dino.message.mainpage.domain.usecase.AddContactUseCase
import com.dino.message.mainpage.domain.usecase.GetContactsUseCase
import com.dino.message.mainpage.domain.usecase.GetContactsDeltaUseCase
import com.dino.message.mainpage.domain.usecase.GetDetailedContactsUseCase
import com.dino.message.mainpage.presentation.util.ContactsDeltaReducer
import com.dino.message.threadfeature.domain.usecase.IsTrackInPlaylistUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import com.dino.message.corefeature.domain.system.AppClock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import com.dino.message.corefeature.presentation.navigation.AppRoute

class MainScreenViewModel constructor(
    uiEventBus: UiEventBus,
    private val addContactUseCase: AddContactUseCase,
    private val getContactsUseCase: GetContactsUseCase,
    private val getContactsDeltaUseCase: GetContactsDeltaUseCase,
    private val getDetailedContactsUseCase: GetDetailedContactsUseCase,
    private val listGroupsUseCase: ListGroupsUseCase,
    private val isTrackInPlaylistUseCase: IsTrackInPlaylistUseCase,
    private val appSocketManager: RealtimeSocketSubscriptions,
    private val networkStatusProvider: NetworkStatusProvider,
    private val stringResolver: StringResolver,
    private val appLogger: AppLogger,
    private val clock: AppClock,
    private val payloadReader: RealtimeSocketPayloadReader,
) : ScopedStateHolder(),
    HaveUIEvent by HaveUIEventImpl(uiEventBus) {

    companion object {
        private const val TAG = "MainScreenVM"
        private const val PAGE_SIZE = 20
        private const val FULL_REFRESH_STALE_MS = 90_000L
        private const val DELTA_EVENTS_BEFORE_FULL_REFRESH = 40
    }

    private val socketOwner = "MainScreenViewModel:" +
        com.dino.message.corefeature.data.remote.util.CommonUuid.randomUuidString()
    private val liveDuringPage = mutableSetOf<String>()
    private val openedDuringPage = mutableSetOf<String>()
    private var pageGeneration = 0L
    private var groupGeneration = 0L
    private val groupRefresh = com.dino.message.mainpage.presentation.GroupSummaryRefresh(viewModelScope) {
        loadGroups().join()
    }
    private val groupChanges = mutableMapOf<Int, Boolean>()

    private val _isError = mutableStateOf(false)
    val isError: State<Boolean> = _isError

    private val _isBottomSheetVisible = MutableStateFlow(false)
    val isBottomSheetVisible = _isBottomSheetVisible.asStateFlow()

    private val _addUserTextField = mutableStateOf("")
    val addUserTextField: State<String> = _addUserTextField

    private val _contactList = mutableStateListOf<MessageList?>(null)
    val contactList: List<MessageList?> get() = _contactList

    private val _groupList = mutableStateListOf<Group>()
    val groupList: List<Group> get() = _groupList

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _isLoadingMore = MutableStateFlow(false)
    val isLoadingMore: StateFlow<Boolean> = _isLoadingMore.asStateFlow()

    private val _hasMore = MutableStateFlow(true)
    val hasMore: StateFlow<Boolean> = _hasMore.asStateFlow()

    private var currentPage = 1
    private var totalContacts = 0
    private var isGettingContacts = false
    private var isAddingContacts = false
    private var lastFullRefreshAtMs = 0L
    private var pendingReconnectRefresh = false
    private var pendingDeltaEvents = 0
    private val pendingDeltaContactFetches = mutableSetOf<String>()

    init {
        refreshFromServer(force = true)
        connectSocket()
    }

    fun refresh() {
        refreshFromServer(force = true)
    }

    fun loadNextPage() {
        if (_isLoadingMore.value || !_hasMore.value || isGettingContacts) return
        getDetailedContacts(page = currentPage + 1, isRefresh = false)
    }

    private fun refreshFromServer(force: Boolean = false) {
        val now = clock.currentTimeMillis()
        val isStale = now - lastFullRefreshAtMs >= FULL_REFRESH_STALE_MS
        val shouldRefreshContacts = force || pendingReconnectRefresh || isStale

        if (shouldRefreshContacts && !isGettingContacts) {
            getDetailedContacts(page = 1, isRefresh = true)
        }
        if (shouldRefreshContacts) {
            loadGroups()
        }
    }

    private fun addContact(contact: String, platformUiEffect: PlatformUiEffect) = viewModelScope.launch {
        addContactUseCase.execute(contact).collect { res ->
            when (res) {
                is Resource.Success -> {
                    platformUiEffect.showToast(stringResolver.resolve(AppStringKey.Success))
                    hideBottomSheet()
                    getDetailedContacts(page = 1, isRefresh = true)
                    isAddingContacts = false
                }

                is Resource.Loading -> {
                    isAddingContacts = true
                }

                is Resource.Error -> {
                    platformUiEffect.showToast(res.message.resolveWith(stringResolver))
                    isAddingContacts = false
                }
            }
        }
    }

    private fun getDetailedContacts(page: Int, isRefresh: Boolean) = viewModelScope.launch {
        val generation = ++pageGeneration
        liveDuringPage.clear()
        openedDuringPage.clear()
        getDetailedContactsUseCase.execute(page = page, limit = PAGE_SIZE).collect { res ->
            if (generation != pageGeneration) return@collect
            when (res) {
                is Resource.Success -> {
                    val paginated = res.data
                    val mapped = paginated.contacts.map { contact ->
                        MessageList(
                            username = contact.username,
                            displayName = contact.name?.takeIf { it.isNotBlank() } ?: contact.username,
                            badge = contact.badge,
                            time = contact.lastMessage?.timestamp ?: "",
                            newMessage = contact.hasMessage,
                            online = contact.online,
                            lastMessageType = contact.lastMessage?.type,
                            profileImageUrl = contact.profileImageUrl,
                            profileImageShape = contact.profileImageShape,
                            profileVideoUrl = contact.profileVideoUrl,
                        )
                    }

                    val merged = ContactsDeltaReducer.mergePage(
                        _contactList, mapped, isRefresh, liveDuringPage, openedDuringPage,
                    )
                    _contactList.clear()
                    _contactList.addAll(merged)

                    currentPage = paginated.page
                    totalContacts = paginated.total
                    _hasMore.value = paginated.hasMore
                    if (isRefresh) {
                        lastFullRefreshAtMs = clock.currentTimeMillis()
                        pendingReconnectRefresh = false
                        pendingDeltaEvents = 0
                    }

                    isGettingContacts = false
                    _isLoadingMore.value = false
                    showRefreshing()
                }

                is Resource.Loading -> {
                    if (isRefresh) {
                        isGettingContacts = true
                    } else {
                        _isLoadingMore.value = true
                    }
                    showRefreshing()
                }

                is Resource.Error -> {
                    isGettingContacts = false
                    _isLoadingMore.value = false
                    showRefreshing()
                }
            }
        }
    }

    private fun loadGroups() = viewModelScope.launch {
        val generation = ++groupGeneration
        groupChanges.clear()
        listGroupsUseCase.execute().collect { res ->
            if (generation != groupGeneration) return@collect
            when (res) {
                is Resource.Success -> {
                    _groupList.clear()
                    _groupList.addAll(
                        res.data.map { group ->
                            group.copy(hasUnread = groupChanges[group.id] ?: group.hasUnread)
                        }
                    )
                }
                is Resource.Loading -> { }
                is Resource.Error -> {
                    appLogger.error(TAG, "Failed to load groups")
                }
            }
        }
    }

    private fun connectSocket() {
        registerSocketListeners()
        appSocketManager.connect()
    }

    private fun registerSocketListeners() {
        appSocketManager.registerListener(socketOwner, "groups_updated") { groupRefresh.request() }
        appSocketManager.registerListener(socketOwner, "contacts_updated") { args ->
            viewModelScope.launch {
                try {
                    val payload = payloadReader.read(args) ?: return@launch
                    applyContactsDelta(payload)
                } catch (e: Exception) {
                    appLogger.error(TAG, "contacts_updated handling error", e)
                }
            }
        }

        appSocketManager.registerListener(socketOwner, "new_notification") { args ->
            viewModelScope.launch {
                try {
                    val payload = payloadReader.read(args) ?: return@launch
                    val groupId = payload.optInt("group_id", -1)
                    if (groupId > 0) {
                        updateGroupUnreadIndicator(groupId = groupId, hasUnread = true)
                    }
                } catch (e: Exception) {
                    appLogger.error(TAG, "new_notification handling error", e)
                }
            }
        }

        appSocketManager.registerListener(socketOwner, "pending_group_messages") { args ->
            viewModelScope.launch {
                try {
                    val payload = payloadReader.read(args) ?: return@launch
                    val groupId = payload.optInt("group_id", -1)
                    if (groupId > 0) {
                        updateGroupUnreadIndicator(groupId = groupId, hasUnread = true)
                    }
                } catch (e: Exception) {
                    appLogger.error(TAG, "pending_group_messages handling error", e)
                }
            }
        }

        appSocketManager.registerListener(socketOwner, "user_status") { args ->
            viewModelScope.launch {
                try {
                    val payload = payloadReader.read(args)
                    if (payload != null) {
                        val username = payload.optString("username")
                        val online = payload.optBoolean("online", false)
                        val index = _contactList.indexOfFirst { it?.username == username }
                        if (index >= 0) {
                            _contactList[index] = _contactList[index]?.copy(online = online)
                        }
                    }
                } catch (e: Exception) {
                    appLogger.error(TAG, "user_status handling error", e)
                }
            }
        }

        appSocketManager.registerListener(socketOwner, RealtimeSocketEvents.CONNECT) {
            appLogger.debug(TAG, "Socket connected")
            viewModelScope.launch {
                refreshFromServer(force = false)
            }
        }

        appSocketManager.registerListener(socketOwner, RealtimeSocketEvents.DISCONNECT) {
            appLogger.debug(TAG, "Socket disconnected")
            viewModelScope.launch { pendingReconnectRefresh = true }
        }
    }

    private fun disconnectSocket() {
        appSocketManager.unregisterOwner(socketOwner)
    }

    private fun updateGroupUnreadIndicator(groupId: Int, hasUnread: Boolean) {
        groupChanges[groupId] = hasUnread
        val index = _groupList.indexOfFirst { it.id == groupId }
        if (index >= 0) {
            _groupList[index] = _groupList[index].copy(hasUnread = hasUnread)
        }
    }

    private fun applyContactsDelta(payload: JsonObject) {
        val contactUsername = resolveContactUsername(payload)
        if (contactUsername.isBlank()) return

        if (isGettingContacts || _isLoadingMore.value) {
            liveDuringPage += contactUsername
            openedDuringPage -= contactUsername
        }
        val messageTimestamp = payload.optString("timestamp").trim()
        val messageType = payload.optString("type").trim().ifBlank { null }
        val existingIndex = _contactList.indexOfFirst { it?.username == contactUsername }
        val existingItem = if (existingIndex >= 0) _contactList[existingIndex] else null

        val hasUnread = if (payload.containsKey("has_unread")) {
            payload.optBoolean("has_unread", existingItem?.newMessage == true)
        } else {
            inferLegacyUnreadState(payload, contactUsername, existingItem)
        }
        val reduced = ContactsDeltaReducer.apply(
            currentContacts = _contactList,
            contactUsername = contactUsername,
            hasUnread = hasUnread,
            messageTimestamp = messageTimestamp,
            messageType = messageType,
        )
        _contactList.clear()
        _contactList.addAll(reduced.contacts)
        if (reduced.insertedNewContact) {
            totalContacts += 1
            fetchMissingContactDetails(contactUsername)
        }

        pendingDeltaEvents += 1
        if (pendingDeltaEvents >= DELTA_EVENTS_BEFORE_FULL_REFRESH) {
            refreshFromServer(force = true)
        }
    }

    private fun fetchMissingContactDetails(contactUsername: String) {
        if (!pendingDeltaContactFetches.add(contactUsername)) return

        viewModelScope.launch {
            try {
                getContactsDeltaUseCase.execute(listOf(contactUsername)).collect { res ->
                    when (res) {
                        is Resource.Success -> {
                            val detailed = res.data.firstOrNull { it.username == contactUsername }
                            if (detailed != null) {
                                mergeContactDeltaDetails(detailed)
                            }
                        }
                        is Resource.Loading -> Unit
                        is Resource.Error -> Unit
                    }
                }
            } finally {
                pendingDeltaContactFetches.remove(contactUsername)
            }
        }
    }

    private fun mergeContactDeltaDetails(detailed: DetailedContact) {
        val index = _contactList.indexOfFirst { it?.username == detailed.username }
        if (index < 0) return

        val item = _contactList[index] ?: return
        _contactList[index] = item.copy(
            displayName = detailed.name?.takeIf { it.isNotBlank() } ?: item.displayName,
            badge = detailed.badge ?: item.badge,
            profileImageUrl = detailed.profileImageUrl ?: item.profileImageUrl,
            profileImageShape = detailed.profileImageShape ?: item.profileImageShape,
            profileVideoUrl = detailed.profileVideoUrl ?: item.profileVideoUrl,
            online = detailed.online,
            // The profile lookup may finish after a live read or a newer message.
            lastMessageType = item.lastMessageType ?: detailed.lastMessage?.type,
            time = item.time.ifBlank { detailed.lastMessage?.timestamp.orEmpty() },
        )
    }

    private fun resolveContactUsername(payload: JsonObject): String {
        val directContact = payload.optString("contact").trim()
        if (directContact.isNotBlank()) return directContact

        val from = payload.optString("from").trim()
        val to = payload.optString("to").trim()

        val fromIndex = _contactList.indexOfFirst { it?.username == from }
        val toIndex = _contactList.indexOfFirst { it?.username == to }

        return when {
            from.isNotBlank() && to.isBlank() -> from
            to.isNotBlank() && from.isBlank() -> to
            fromIndex >= 0 && toIndex < 0 -> from
            toIndex >= 0 && fromIndex < 0 -> to
            from.isNotBlank() -> from
            else -> to
        }
    }

    private fun inferLegacyUnreadState(
        payload: JsonObject,
        contactUsername: String,
        existingItem: MessageList?,
    ): Boolean {
        val from = payload.optString("from").trim()
        return when {
            from.isBlank() -> existingItem?.newMessage == true
            from == contactUsername -> true
            else -> existingItem?.newMessage == true
        }
    }

    private fun clearLocalUnreadForContact(username: String) {
        val index = _contactList.indexOfFirst { it?.username == username }
        if (index < 0) return
        val item = _contactList[index] ?: return
        if (isGettingContacts || _isLoadingMore.value) openedDuringPage += username
        _contactList[index] = item.copy(newMessage = false)
    }

    fun isConnected(): Boolean = networkStatusProvider.isConnected()

    fun navigateToProfileScreen() {
        navigateToDestination(AppRoute.Profile(), viewModelScope)
    }

    fun navigateToChatScreen(username: String) {
        val contact = _contactList.firstOrNull { it?.username == username }
        clearLocalUnreadForContact(username)
        navigateToDestination(
            AppRoute.Chat(
                chatId = username,
                displayName = contact?.displayName,
                badge = contact?.badge,
                profileImageUrl = contact?.profileImageUrl,
                profileImageShape = contact?.profileImageShape,
                profileVideoUrl = contact?.profileVideoUrl
            ),
            viewModelScope
        )
    }

    fun navigateToCreateGroupScreen() {
        navigateToDestination(AppRoute.CreateGroup, viewModelScope)
    }

    fun openPlaylistBottomSheet() {
        navigateToDestination(AppRoute.PlaylistSheet, viewModelScope)
    }

    fun openPlaylistBottomSheetIfTrackExists(trackUrl: String) = viewModelScope.launch {
        val normalizedUrl = trackUrl.trim()
        if (normalizedUrl.isBlank()) return@launch

        isTrackInPlaylistUseCase.execute(trackUrl = normalizedUrl).collect { res ->
            if (res is Resource.Success) {
                if (res.data) {
                    openPlaylistBottomSheet()
                }
            }
        }
    }

    fun navigateToGroupChatScreen(group: Group) {
        updateGroupUnreadIndicator(group.id, hasUnread = false)
        navigateToDestination(
            AppRoute.GroupChat(
                groupId = group.id,
                groupName = group.name,
                isPublicRoom = group.isPublicRoom,
            ),
            viewModelScope
        )
    }

    fun showBottomSheet() {
        _isBottomSheetVisible.value = true
    }

    fun hideBottomSheet() {
        _isBottomSheetVisible.value = false
        _addUserTextField.value = ""
    }

    fun updateAddUserText(value: String) {
        _addUserTextField.value = value
    }

    fun onAddNewUserBtnClicked(platformUiEffect: PlatformUiEffect) {
        addContact(
            contact = _addUserTextField.value,
            platformUiEffect = platformUiEffect,
        )
    }

    private fun showRefreshing() {
        _isRefreshing.value = isGettingContacts || isAddingContacts
    }

    fun navigateUp() {
        navigateUp(viewModelScope)
    }

    override fun clear() {
        disconnectSocket()
        super.clear()
    }
}


private fun JsonObject.optString(name: String): String = (get(name) as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun JsonObject.optInt(name: String, default: Int): Int = (get(name) as? JsonPrimitive)?.intOrNull ?: default
private fun JsonObject.optBoolean(name: String, default: Boolean): Boolean =
    (get(name) as? JsonPrimitive)?.booleanOrNull ?: default
