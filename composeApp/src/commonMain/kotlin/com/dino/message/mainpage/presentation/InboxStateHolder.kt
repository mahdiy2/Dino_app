package com.dino.message.mainpage.presentation

import com.dino.message.corefeature.domain.model.StringResourceContent
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.corefeature.presentation.util.UIEvent
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import com.dino.message.groupfeature.domain.model.Group
import com.dino.message.mainpage.domain.model.DetailedContact
import com.dino.message.mainpage.domain.repository.MainRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class InboxStateHolder(
    private val contacts: MainRepository,
    private val listGroups: suspend () -> Resource<List<Group>>,
    private val events: UiEventBus,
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

    fun refresh() = load(page = 1, refreshGroups = true)

    fun loadMore() {
        val page = state.value.nextPage ?: return
        load(page, refreshGroups = false)
    }

    private fun load(page: Int, refreshGroups: Boolean) {
        if (state.value.loading) return
        mutableState.update {
            it.copy(loading = true, contactError = null, groupError = if (refreshGroups) null else it.groupError)
        }
        scope.launch {
            val groupsRequest = if (refreshGroups) async { listGroups() } else null
            try {
                when (val result = contacts.getDetailedContacts(page)) {
                    is Resource.Success -> mutableState.update {
                        val previous = if (page == 1) emptyList() else it.contacts
                        val nextPage = if (result.data.hasMore) result.data.page + 1 else null
                        it.copy(contacts = (previous + result.data.contacts).distinctBy { contact -> contact.username }, nextPage = nextPage)
                    }
                    is Resource.Error -> mutableState.update { it.copy(contactError = result.message) }
                    is Resource.Loading -> Unit
                }
                when (val result = groupsRequest?.await()) {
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
