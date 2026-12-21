package com.dino.message.corefeature.data.socket

import java.io.File
import java.io.RandomAccessFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/** Bounded lock files contain no account, operation or content data. Process death releases ownership. */
class FileStoryReplyClaims(private val directory: () -> File) : StoryReplyClaims {
    private companion object {
        // Do not open a second descriptor for a locked inode in this JVM. Closing it
        // can release another channel's process-wide POSIX lock.
        val stripes = Array(256) { Mutex() }
    }

    override suspend fun <T> claim(key: String, action: suspend () -> T): T? = withContext(Dispatchers.IO) {
        val stripe = key.hashCode() and (stripes.size - 1)
        val local = stripes[stripe]
        if (!local.tryLock()) return@withContext null
        try {
            val root = directory()
            check(root.isDirectory || root.mkdirs() || root.isDirectory)
            RandomAccessFile(File(root, "stripe-$stripe"), "rw").use { file ->
                val claim = file.channel.tryLock() ?: return@withContext null
                try {
                    ensureActive()
                    action()
                } finally {
                    claim.release()
                }
            }
        } finally {
            local.unlock()
        }
    }
}
