package com.dino.message.chatfeature.presentation.viewmodel

import com.dino.message.corefeature.data.socket.PendingSubmission
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PendingPreviewsTest {
    @Test fun identicalMessagesResolveIndependentlyAndStopObservingWhenDone() = runTest {
        val previews = PendingPreviews()
        val a = PendingSubmission("a", "1", null, 1)
        val b = PendingSubmission("b", "2", null, 2)
        val rows = MutableStateFlow(listOf(a, b))
        previews.track(this, rows, a.clientId, "hello")
        previews.track(this, rows, b.clientId, "hello")
        runCurrent()
        assertEquals(1, rows.subscriptionCount.value)
        assertEquals(setOf("1", "2"), previews.values.keys.toSet())
        rows.value = listOf(a)
        runCurrent()
        assertEquals(mapOf("1" to "hello"), previews.values.toMap())
        rows.value = emptyList()
        runCurrent()
        assertTrue(previews.values.isEmpty())
        assertEquals(0, rows.subscriptionCount.value)
    }

    @Test fun alreadyConfirmedSendLeavesNoStalePreview() = runTest {
        val previews = PendingPreviews()
        previews.track(this, MutableStateFlow(emptyList()), "id", "hello")
        runCurrent()
        assertTrue(previews.values.isEmpty())
    }
}
