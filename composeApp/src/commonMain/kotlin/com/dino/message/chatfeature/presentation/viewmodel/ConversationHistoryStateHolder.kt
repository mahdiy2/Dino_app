package com.dino.message.chatfeature.presentation.viewmodel

import com.dino.message.chatfeature.domain.model.MessageAttachment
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
    )

    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()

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
                        mutableState.value = State(
                            rows = combined.distinctBy { it.row.id ?: it.row },
                            cursor = result.data.nextCursor,
                        )
                    }
                    is Resource.Error -> mutableState.value = previous.copy(error = result.message)
                    is Resource.Loading -> mutableState.value = previous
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
