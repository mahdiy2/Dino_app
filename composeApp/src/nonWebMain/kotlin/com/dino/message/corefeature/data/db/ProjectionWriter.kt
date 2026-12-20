package com.dino.message.corefeature.data.db

import androidx.room.Transaction
import kotlinx.coroutines.CancellationException

// Checking inside the writer transaction orders stale saves and completion
// markers against logout cleanup, even when waiting for a busy database.
interface ProjectionWriter {
    @Transaction
    suspend fun writeProjection(current: () -> Boolean, write: suspend () -> Unit) {
        if (!current()) throw CancellationException("Retired conversation session")
        write()
        if (!current()) throw CancellationException("Retired conversation session")
    }
}
