@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.dino.message.chatfeature.presentation.viewmodel

import com.dino.message.corefeature.data.socket.TextSubmission
import kotlin.time.Instant

/** A screen may display cached canonical rows only after verifying the peer.
 * Old servers without a cutoff must confirm each ID during this visit. */
internal class PrivateHistoryWindow(
    binding: String?, timestamp: String?, val cachedOnly: Boolean = false,
) {
    private val verified = TextSubmission.validBinding(binding)
    private val floor = timestamp?.takeIf { TextSubmission.validBinding(binding) != null }
        ?.let { runCatching { Instant.parse(it) }.getOrNull() }
    private val confirmed = mutableSetOf<String>()

    fun acceptsPending(binding: String?): Boolean = verified == binding

    fun confirm(ids: Collection<String>) {
        if (!cachedOnly && floor == null) confirmed.addAll(ids)
    }

    fun visible(id: String?, timestamp: String, peerBinding: String? = null): Boolean {
        // Only an exact server-stamped identity can bypass timestamp and visit checks.
        if (peerBinding != null) return !id.isNullOrBlank() && verified == peerBinding
        if (cachedOnly || id.isNullOrBlank()) return false
        val earliest = floor ?: return id in confirmed
        return runCatching { Instant.parse(timestamp) >= earliest }.getOrDefault(false)
    }
}
