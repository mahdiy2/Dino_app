package com.dino.message.mainpage.presentation

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Collapse a receipt burst but keep a trailing reload if a read commits during the request. */
internal class GroupSummaryRefresh(scope: CoroutineScope, reload: suspend () -> Unit) {
    private val signals = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch {
            for (signal in signals) {
                delay(350)
                signals.tryReceive()
                reload()
            }
        }
    }

    fun request() { signals.trySend(Unit) }
}
