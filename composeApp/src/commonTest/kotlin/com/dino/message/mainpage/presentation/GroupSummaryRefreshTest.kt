package com.dino.message.mainpage.presentation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class GroupSummaryRefreshTest {
    @Test
    fun coalescesReadsAndKeepsOneReloadDuringSuspendedRequest() = runTest {
        val finish = CompletableDeferred<Unit>()
        var calls = 0
        val refresh = GroupSummaryRefresh(backgroundScope) { calls++; finish.await() }
        repeat(100) { refresh.request() }
        advanceTimeBy(351)
        assertEquals(1, calls)
        repeat(100) { refresh.request() }
        advanceTimeBy(1_000)
        assertEquals(1, calls)
        finish.complete(Unit)
        advanceTimeBy(351)
        assertEquals(2, calls)
        advanceTimeBy(1_000)
        assertEquals(2, calls)
    }
}
