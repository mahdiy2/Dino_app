package com.dino.message.corefeature.data.socket

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlin.test.*

class FileStoryReplyClaimsTest {
    @Test
    fun competingProcessAndCancelledCoroutineReleaseTheSameClaim() = runBlocking {
        val root = Files.createTempDirectory("reply-claims")
        val key = "operation:fixture"
        val claims = FileStoryReplyClaims { root.toFile() }
        try {
            assertEquals(true, claims.claim(key) { true })
            val stripe = Files.list(root).use { it.findFirst().get() }
            val helper = root.resolve("LockHolder.java")
            Files.writeString(helper, """
                import java.io.RandomAccessFile;
                public class LockHolder {
                    public static void main(String[] args) throws Exception {
                        try (var file = new RandomAccessFile(args[0], "rw");
                             var claim = file.getChannel().lock()) {
                            System.out.println("ready");
                            System.in.read();
                        }
                    }
                }
            """.trimIndent())
            val child = ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                helper.toString(), stripe.toString()).start()
            try {
                assertEquals("ready", child.inputStream.bufferedReader().readLine())
                assertNull(claims.claim<Boolean>(key) { fail("cross-process claim was lost") })
            } finally {
                child.outputStream.close()
                if (!child.waitFor(5, TimeUnit.SECONDS)) child.destroyForcibly().waitFor()
            }

            val started = CompletableDeferred<Unit>()
            val job = launch {
                claims.claim<Unit>(key) {
                    started.complete(Unit)
                    awaitCancellation()
                }
            }
            try {
                withTimeout(5_000) { started.await() }
                assertNull(FileStoryReplyClaims { root.toFile() }.claim<Boolean>(key) { fail("duplicate") })
            } finally {
                job.cancelAndJoin()
            }
            assertEquals(true, claims.claim(key) { true })
            assertEquals(0L, Files.size(stripe))
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
