package com.dino.message.mainpage.presentation

import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.socket.RealtimeSocketSubscriptions
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.mainpage.domain.model.*
import com.dino.message.mainpage.domain.repository.MainRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class InboxStateHolderTest {
    @Test
    fun liveReadSurvivesOlderPageAndRetiredInboxIgnoresUpdates() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val response = CompletableDeferred<PaginatedContacts>()
        val repository = object : MainRepository {
            override suspend fun getDetailedContacts(page: Int, limit: Int) = Resource.Success(response.await())
            override suspend fun getContactsDelta(usernames: List<String>) = error("unused")
            override suspend fun addContact(contact: String) = error("unused")
            override suspend fun getContacts(username: String) = error("unused")
        }
        val listeners = mutableMapOf<String, (Array<out Any>) -> Unit>()
        val socket = object : RealtimeSocketSubscriptions {
            override fun connect(forceReconnect: Boolean) = true
            override fun registerListener(owner: String, event: String, listener: (Array<out Any>) -> Unit) {
                listeners[event] = listener
            }
            override fun unregisterOwner(owner: String) { listeners.clear() }
        }
        var active = true
        val holder = InboxStateHolder(repository, { Resource.Success(emptyList()) }, UiEventBus(), socket) { active }
        fun signal(unread: Boolean) {
            listeners.getValue("contacts_updated")(arrayOf(buildJsonObject {
                put("contact", "bob")
                put("from", "alice")
                put("type", "image")
                put("timestamp", "2026-04-20T10:00:00Z")
                put("has_unread", unread)
            }))
        }
        try {
            holder.refresh()
            runCurrent()
            signal(false)
            runCurrent()
            response.complete(PaginatedContacts(listOf(
                DetailedContact("carol", lastMessage = ContactLastMessage("carol", "text", "2026-04-20T11:00:00Z")),
                DetailedContact("bob", name = "Bob", hasMessage = true),
            ), 1, 20, 2))
            runCurrent()
            val contacts = holder.state.value.contacts
            assertEquals(listOf("carol", "bob"), contacts.map { it.username })
            assertEquals("Bob", contacts.last().name)
            assertFalse(contacts.last().hasMessage)
            assertEquals("image", contacts.last().lastMessage?.type)
            signal(true)
            active = false
            runCurrent()
            assertEquals(contacts, holder.state.value.contacts)
        } finally {
            holder.clear()
            Dispatchers.resetMain()
        }
        assertTrue(listeners.isEmpty())
    }
}
