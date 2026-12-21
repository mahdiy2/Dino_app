package com.dino.message.mainpage.presentation

import com.dino.message.corefeature.domain.model.StringResourceContent
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.corefeature.presentation.util.UIEvent
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import com.dino.message.groupfeature.domain.model.Group
import com.dino.message.mainpage.domain.model.DetailedContact
import com.dino.message.mainpage.domain.model.ContactLastMessage
import com.dino.message.mainpage.presentation.util.ContactsDeltaReducer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import com.dino.message.mainpage.domain.repository.MainRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import com.dino.message.corefeature.domain.socket.RealtimeSocketSubscriptions
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class InboxStateHolder(
    private val contacts: MainRepository,
    private val listGroups: suspend () -> Resource<List<Group>>,
    private val events: UiEventBus,
    private val socket: RealtimeSocketSubscriptions? = null,
    private val current: () -> Boolean = { true },
) : ScopedStateHolder() {
    data class State(
        val contacts: List<DetailedContact> = emptyList(),
        val groups: List<Group> = emptyList(),
        val nextPage: Int? = null,
        val loading: Boolean = false,
        val contactError: StringResourceContent? = null,
        val groupError: StringResourceContent? = null,
    )

    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()

    private val owner = "inbox:" + com.dino.message.corefeature.data.remote.util.CommonUuid.randomUuidString()
    private var groupGeneration = 0L
    private val liveDuringPage = mutableSetOf<String>()

    init {
        if (socket != null) {
            socket.registerListener(owner, "contacts_updated") { args ->
                val data = args.firstOrNull() as? JsonObject ?: return@registerListener
                scope.launch { if (current()) applyContact(data) }
            }
            val groups = GroupSummaryRefresh(scope) {
                state.first { !it.loading }
                if (current()) {
                    val request = ++groupGeneration
                    val result = listGroups()
                    if (current() && request == groupGeneration && result is Resource.Success) {
                        mutableState.update { it.copy(groups = result.data, groupError = null) }
                    }
                }
            }
            for (event in listOf("groups_updated", "new_notification", "connected")) {
                socket.registerListener(owner, event) { groups.request() }
            }
        }
    }

    private fun applyContact(data: JsonObject) {
        fun field(name: String) = (data[name] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val name = field("contact") ?: return
        val unread = (data["has_unread"] as? JsonPrimitive)?.booleanOrNull ?: return
        val latest = ContactLastMessage(field("from") ?: return, field("type") ?: return, field("timestamp") ?: return)
        if (state.value.loading) liveDuringPage += name
        mutableState.update { state ->
            val rows = state.contacts.associateByTo(linkedMapOf()) { it.username }
            rows[name] = (rows[name] ?: DetailedContact(name)).copy(hasMessage = unread, lastMessage = latest)
            state.copy(contacts = ContactsDeltaReducer.byLatest(rows.values.toList()) { it.lastMessage?.timestamp })
        }
    }

    override fun clear() {
        socket?.unregisterOwner(owner)
        super.clear()
    }

    fun refresh() = load(page = 1, refreshGroups = true)

    fun loadMore() {
        val page = state.value.nextPage ?: return
        load(page, refreshGroups = false)
    }

    private fun load(page: Int, refreshGroups: Boolean) {
        if (!current() || state.value.loading) return
        liveDuringPage.clear()
        if (refreshGroups) groupGeneration++
        mutableState.update {
            it.copy(loading = true, contactError = null, groupError = if (refreshGroups) null else it.groupError)
        }
        scope.launch {
            val groupsRequest = if (refreshGroups) async { listGroups() } else null
            try {
                val contactsResult = contacts.getDetailedContacts(page)
                if (!current()) return@launch
                when (val result = contactsResult) {
                    is Resource.Success -> mutableState.update {
                        val previous = it.contacts.filter { item -> page != 1 || item.username in liveDuringPage }
                        val rows = previous.associateByTo(linkedMapOf()) { item -> item.username }
                        for (contact in result.data.contacts) {
                            val existing = rows[contact.username]
                            rows[contact.username] = if (existing == null) contact else contact.copy(
                                hasMessage = existing.hasMessage, lastMessage = existing.lastMessage,
                            )
                        }
                        val nextPage = if (result.data.hasMore) result.data.page + 1 else null
                        it.copy(contacts = ContactsDeltaReducer.byLatest(rows.values.toList()) { item ->
                            item.lastMessage?.timestamp
                        }, nextPage = nextPage)
                    }
                    is Resource.Error -> mutableState.update { it.copy(contactError = result.message) }
                    is Resource.Loading -> Unit
                }
                val groupsResult = groupsRequest?.await()
                if (!current()) return@launch
                when (val result = groupsResult) {
                    is Resource.Success -> mutableState.update { it.copy(groups = result.data) }
                    is Resource.Error -> mutableState.update { it.copy(groupError = result.message) }
                    else -> Unit
                }
            } finally {
                mutableState.update { it.copy(loading = false) }
            }
        }
    }

    fun open(route: AppRoute.Screen) {
        scope.launch { events.mutableUIEventFlow.emit(UIEvent.Navigate(route)) }
    }
}
