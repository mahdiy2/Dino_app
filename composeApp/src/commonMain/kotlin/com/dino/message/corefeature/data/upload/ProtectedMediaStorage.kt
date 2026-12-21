package com.dino.message.corefeature.data.upload

import kotlinx.io.files.Path

/** Provides private, account-scoped paths. Create must apply platform protection before writing bytes. */
internal interface ProtectedMediaStorage {
    suspend fun mediaPath(account: String, batch: String, index: Int, create: Boolean): Path
}
