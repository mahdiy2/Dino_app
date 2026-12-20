package com.dino.message.corefeature.presentation.navigation

import com.dino.message.authfeature.domain.model.AccountKeyRecord
import com.dino.message.corefeature.data.spref.SecureKeyValueStore
import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.SHA256
import kotlinx.serialization.json.Json

// Historical pairs are for opening local sealed submissions only. They are never
// candidates for activation, publication, registration or account linking.
internal suspend fun draftKeySlot(owner: String, publicKey: String): String {
    require(owner.startsWith("acct:") && publicKey.isNotBlank())
    val digest = CryptographyProvider.Default.get(SHA256).hasher().hash(publicKey.encodeToByteArray())
    return "draft:$owner:${kotlin.io.encoding.Base64.UrlSafe.encode(digest)}"
}

internal suspend fun SecureKeyValueStore.preserveDraftKey(owner: String, replacement: AccountKeyRecord) {
    if (!owner.startsWith("acct:")) return
    val existing = getString("account_key:$owner") ?: return
    val previous = Json.decodeFromString<AccountKeyRecord>(existing)
    if (previous.publicKey == replacement.publicKey || previous.publicKey.isBlank() || previous.privateKey.isBlank()) return
    val slot = "account_key:${draftKeySlot(owner, previous.publicKey)}"
    // A failed archive must leave the previous active vault record in place.
    val archived = getString(slot)
    if (archived == null) putStringsDurably(mapOf(slot to existing))
    else check(Json.decodeFromString<AccountKeyRecord>(archived).let {
        it.publicKey == previous.publicKey && it.privateKey == previous.privateKey
    })
}
