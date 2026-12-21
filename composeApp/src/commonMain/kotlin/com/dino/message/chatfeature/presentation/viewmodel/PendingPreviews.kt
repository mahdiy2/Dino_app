package com.dino.message.chatfeature.presentation.viewmodel

import androidx.compose.runtime.mutableStateMapOf
import com.dino.message.corefeature.data.socket.PendingSubmission
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** Keep preview text only in this conversation, until the durable queue resolves the send. */
internal class PendingPreviews {
    private var observer: Job? = null
    private val texts = mutableStateMapOf<String, String>()
    val values: Map<String, String> get() = texts

    fun track(scope: CoroutineScope, queue: Flow<List<PendingSubmission>>, id: String, text: String) {
        if (text.isBlank()) return
        // Subscribe after admission so an older snapshot cannot drop the new preview.
        observer?.cancel()
        texts[id] = text
        observer = scope.launch {
            queue.takeWhile { rows ->
                val active = rows.mapTo(mutableSetOf()) { it.clientId }
                texts.keys.toList().filterNot(active::contains).forEach(texts::remove)
                texts.isNotEmpty()
            }.collect()
        }
    }
}
