package com.dino.message.corefeature.data.upload

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/** One wake loop per signed-in native shell. Durable manifests are the source of truth. */
internal class ChatMediaRecovery(
    scope: CoroutineScope,
    currentLogin: () -> Boolean,
    drain: suspend () -> Boolean,
) {
    private val wake = Channel<Unit>(Channel.CONFLATED)

    fun request() { wake.trySend(Unit) }

    init {
        scope.launch {
            for (signal in wake) {
                var delayMs = 2_000L
                while (currentLogin()) {
                    val done = try {
                        drain()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        false
                    }
                    if (done || !currentLogin()) break
                    val notified = withTimeoutOrNull(Random.nextLong(delayMs, delayMs * 2)) { wake.receive() }
                    delayMs = if (notified != null) 2_000L else minOf(120_000L, delayMs * 2)
                }
                if (!currentLogin()) break
            }
        }
    }
}
