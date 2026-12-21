package com.dino.message.chatfeature.presentation.component

import androidx.compose.runtime.*

/** Owned by one composition and login. All edits and completions run on the UI dispatcher. */
internal class ConversationDraft(private val current: () -> Boolean) {
    var text by mutableStateOf("")
        private set
    private var revision = 0L
    private var saving: Any? = null
    private var disposed = false

    fun edit(value: String) {
        revision++
        text = value
    }

    fun dispose() { disposed = true }

    fun accepted(): () -> Unit {
        val sent = revision
        return {
            if (!disposed && sent == revision && current()) edit("")
        }
    }

    // A picker can send an empty caption. Read the text and capture the
    // revision in the same UI callback, even before Compose renders the edit.
    fun submitCurrent(send: (String, () -> Unit) -> Unit) {
        if (disposed || !current()) return
        send(text, accepted())
    }

    fun submit(value: String, send: (String, (Boolean) -> Unit) -> Unit) {
        if (disposed || !current() || saving != null || value != text || value.isBlank()) return
        val attempt = Any()
        saving = attempt
        val clear = accepted()
        send(value) { saved ->
            if (saving === attempt) {
                saving = null
                if (saved) clear()
            }
        }
    }
}

@Composable
internal fun rememberConversationDraft(owner: Any, destination: Any, current: () -> Boolean): ConversationDraft {
    val draft = remember(owner, destination) { ConversationDraft(current) }
    DisposableEffect(draft) { onDispose { draft.dispose() } }
    return draft
}
