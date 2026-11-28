package com.dino.message.chatfeature.presentation.viewmodel

import com.dino.message.chatfeature.domain.model.MessageAttachment
import com.dino.message.corefeature.data.socket.SharedRealtimeGateway
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.update
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import com.dino.message.corefeature.domain.crypto.MessageCrypto
import com.dino.message.corefeature.domain.crypto.RsaPrivateKey
import com.dino.message.corefeature.domain.model.StringResourceContent
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.presentation.navigation.AppRoute
import com.dino.message.corefeature.presentation.util.UIEvent
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.corefeature.presentation.viewmodel.ScopedStateHolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class ConversationHistoryStateHolder(
    private val fetch: suspend (String?) -> Resource<Page>,
    private val crypto: MessageCrypto,
    private val events: UiEventBus,
    private val gateway: SharedRealtimeGateway? = null,
    private val sendText: (suspend (String, String) -> SharedRealtimeGateway.SendResult)? = null,
) : ScopedStateHolder() {
    data class Row(
        val id: String?,
        val sender: String,
        val timestamp: String,
        val body: String?,
        val encryptedKey: String?,
        val plaintext: Boolean,
        val attachment: MessageAttachment?,
    )

    data class Page(val rows: List<Row>, val nextCursor: String?)
    data class DisplayRow(val row: Row, val text: String?)
    data class State(
        val rows: List<DisplayRow> = emptyList(),
        val cursor: String? = null,
        val loading: Boolean = false,
        val error: StringResourceContent? = null,
        val sending: Boolean = false,
        val sendStatus: String? = null,
    )

    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()

    val canSend = sendText != null
    private val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val messageChanges = changes.asSharedFlow()

    @OptIn(ExperimentalUuidApi::class)
    suspend fun observeMessages(route: AppRoute.Screen) {
        val connection = gateway ?: return
        val owner = Uuid.random().toString()
        val events = if (route is AppRoute.GroupChat) {
            listOf("new_group_message", "group_message_sent", "pending_group_messages")
        } else {
            listOf("new_message", "message_sent", "pending_messages")
        }
        try {
            for (event in events) {
                connection.registerListener(owner, event) { changes.tryEmit(Unit) }
            }
            connection.connectionState.collect { state ->
                if (state == SharedRealtimeGateway.State.CONNECTED) {
                    if (route is AppRoute.GroupChat) {
                        connection.send("join_group", kotlinx.serialization.json.buildJsonObject {
                            put("group_id", kotlinx.serialization.json.JsonPrimitive(route.groupId))
                        })
                    }
                    changes.tryEmit(Unit)
                }
            }
        } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                connection.unregisterOwner(owner)
            }
        }
    }

    fun send(body: String, publicKey: String, onAccepted: () -> Unit) {
        val operation = sendText ?: return
        val text = body.trim()
        if (text.isEmpty() || state.value.sending) return
        mutableState.update { it.copy(sending = true, sendStatus = null) }
        scope.launch {
            try {
                val result = operation(text, publicKey)
                val accepted = result in listOf(
                    SharedRealtimeGateway.SendResult.QUEUED, SharedRealtimeGateway.SendResult.SENT,
                    SharedRealtimeGateway.SendResult.ALREADY_QUEUED,
                )
                if (accepted) onAccepted()
                mutableState.update {
                    it.copy(sendStatus = if (accepted) "Message queued for delivery." else "Could not queue message. Try again.")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.update { it.copy(sendStatus = "Could not encrypt or queue message. Try again.") }
            } finally {
                mutableState.update { it.copy(sending = false) }
            }
        }
    }

    fun load(privateKey: String?, older: Boolean = false) {
        val previous = state.value
        if (previous.loading || (older && previous.cursor == null)) return
        mutableState.value = previous.copy(loading = true, error = null)
        scope.launch {
            try {
                when (val result = fetch(previous.cursor.takeIf { older })) {
                    is Resource.Success -> {
                        val key = privateKey?.let { decryptSafely { crypto.decodePrivateKey(it) } }
                        val rows = result.data.rows.map { row -> DisplayRow(row, decode(row, key)) }
                        val combined = if (older) previous.rows + rows else rows
                        mutableState.update { it.copy(
                            rows = combined.distinctBy { it.row.id ?: it.row },
                            cursor = result.data.nextCursor,
                        ) }
                    }
                    is Resource.Error -> mutableState.update { it.copy(error = result.message) }
                    is Resource.Loading -> Unit
                }
            } finally {
                mutableState.value = mutableState.value.copy(loading = false)
            }
        }
    }

    private suspend fun decode(row: Row, key: RsaPrivateKey?): String? {
        val body = row.body?.takeIf { it.isNotBlank() } ?: return null
        if (row.plaintext) return body
        val wrappedKey = row.encryptedKey?.takeIf { it.isNotBlank() }
        if (key == null || wrappedKey == null) return "Encrypted message"
        return decryptSafely { crypto.decryptMessage(body, wrappedKey, key) } ?: "Unable to decrypt message"
    }

    private suspend fun <T> decryptSafely(block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    fun open(route: AppRoute.Screen) {
        scope.launch { events.mutableUIEventFlow.emit(UIEvent.Navigate(route)) }
    }
}
