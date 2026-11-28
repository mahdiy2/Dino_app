package com.dino.message.crashfeature

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dino.message.crashfeature.data.local.CrashLogDao
import com.dino.message.crashfeature.data.service.CrashReporter
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

@RunWith(AndroidJUnit4::class)
class CrashQueueRestartTest {
    @Test
    fun queueCrashWhenBackendIsUnavailable() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("crashQueuePhase") == "stage")
        val koin = GlobalContext.get()
        val queue = koin.get<CrashLogDao>()
        koin.get<CrashReporter>().reportNonFatalIssue(
            issueType = FIXTURE_TYPE,
            message = "Crash queue restart fixture",
            details = "Task 6 instrumentation",
            category = "test",
        )
        withTimeout(10_000) {
            while (queue.getOldestPending(100).none { it.exceptionType == FIXTURE_TYPE }) {
                delay(50)
            }
        }
    }

    @Test
    fun restartedAppRemovesCrashAfterBackendAcceptance() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("crashQueuePhase") == "retry")
        val queue = GlobalContext.get().get<CrashLogDao>()
        assertTrue(queue.getOldestPending(100).any { it.exceptionType == FIXTURE_TYPE })
        withTimeout(30_000) {
            while (queue.getOldestPending(100).any { it.exceptionType == FIXTURE_TYPE }) {
                delay(100)
            }
        }
    }

    companion object {
        private const val FIXTURE_TYPE = "Task6CrashQueueRestart"
    }
}
