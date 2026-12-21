package com.dino.message.corefeature.data.socket

import com.dino.message.chatfeature.data.remote.ChatApiService
import com.dino.message.corefeature.domain.crypto.MessageCrypto
import com.dino.message.corefeature.domain.crypto.RsaPublicKey
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.groupfeature.domain.repository.GroupDirectory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*

/** Only this account's private key can reopen an unfinished draft. Local fields never go on the wire. */
object TextSubmission {
    private val bindingPattern = Regex("[0-9a-f]{64}")
    fun validBinding(value: String?) = value?.takeIf(bindingPattern::matches)

    const val DRAFT = "_local_ciphertext"

    /** Re-seal the caption before an uploaded attachment enters the outgoing queue.
     * Failure leaves the original protected file and upload receipt with its owner. */
    suspend fun renewAttachment(
        draft: JsonObject, session: AuthSessionStore, crypto: MessageCrypto,
        previousDraftKey: (suspend (String, String) -> String?)?,
    ): JsonObject? {
        val login = session.loginIdentity()
        val owner = session.messagingAccount() ?: return null
        val old = SocketRetryPolicy.senderMessagingKey(draft) ?: return draft
        val active = session.getPublicKey()?.takeIf { it.isNotBlank() } ?: return null
        if (old == active) return draft
        if (!owner.startsWith("acct:") || !SocketRetryPolicy.matchesOwner(draft, owner) ||
            DRAFT !in draft || "_local_key" !in draft || previousDraftKey == null) return null
        val privateKey = session.getPrivateKey() ?: return null
        fun current() = login === session.loginIdentity() && owner == session.messagingAccount() &&
            active == session.getPublicKey() && privateKey == session.getPrivateKey() && session.canSendEncryptedMessages()
        if (!current()) return null
        val archived = previousDraftKey(owner, old) ?: return null
        if (!current()) return null
        val plain = crypto.decryptMessage(draft.getValue(DRAFT).jsonPrimitive.content,
            draft.getValue("_local_key").jsonPrimitive.content, crypto.decodePrivateKey(archived))
        if (!current()) return null
        val sealed = crypto.encryptMessage(plain, crypto.decodePublicKey(active))
        if (crypto.decryptMessage(sealed.encryptedMessage, sealed.encryptedKey,
                crypto.decodePrivateKey(privateKey)) != plain || !current()) return null
        return JsonObject((draft - "_local_wire") + mapOf(
            DRAFT to JsonPrimitive(sealed.encryptedMessage), "_local_key" to JsonPrimitive(sealed.encryptedKey),
            "sender_public_key" to JsonPrimitive(active),
        ))
    }

    suspend fun stage(
        crypto: MessageCrypto, session: AuthSessionStore, account: String, id: String,
        recipient: String?, groupId: Int?, body: String, replyId: String?, replySender: String?, preview: String?,
        attachment: Boolean = false, publicRoom: Boolean = false, messageType: String = "text",
        recipientBinding: String? = null,
    ): JsonObject {
        require((recipient == null) != (groupId == null))
        require(!publicRoom || groupId != null)
        require(account.isNotBlank() && id.isNotBlank() && (attachment || body.isNotBlank()))
        val login = session.loginIdentity()
        val partition = checkNotNull(session.messagingAccount())
        check(session.getUsername() == account && session.canSendEncryptedMessages())
        val privateKey = checkNotNull(session.getPrivateKey()?.takeIf { it.isNotBlank() })
        val key = checkNotNull(session.getPublicKey())
        val plain = buildJsonObject {
            put("body", body)
            if (recipient != null) {
                put("to", recipient)
                put("client_message_id", id)
                validBinding(recipientBinding)?.let { put("recipient_binding", it) }
            }
            if (publicRoom) put("public_room", true)
            if (!preview.isNullOrBlank()) put("preview", preview.take(100))
        }
        val sealed = crypto.encryptMessage(plain.toString(), crypto.decodePublicKey(key))
        // Confirm this device can actually recover the draft before acknowledging local storage.
        check(crypto.decryptMessage(sealed.encryptedMessage, sealed.encryptedKey,
            crypto.decodePrivateKey(privateKey)) == plain.toString())
        check(login === session.loginIdentity() && partition == session.messagingAccount() &&
            session.getUsername() == account && session.getPublicKey() == key &&
            session.getPrivateKey() == privateKey && session.canSendEncryptedMessages())
        return buildJsonObject {
            recipient?.let {
                put("to", it)
                validBinding(recipientBinding)?.let { binding -> put("_local_recipient", binding) }
            }
            groupId?.let { put("group_id", it) }
            put("client_message_id", id)
            if (!attachment) put("type", messageType)
            else if (body.isNotBlank()) put("type", "mixed")
            put("sender_public_key", key)
            put("_local_owner", partition)
            put(DRAFT, sealed.encryptedMessage)
            put("_local_key", sealed.encryptedKey)
            replyId?.let { put("reply_to_message_id", it) }
            replySender?.let { put("reply_to_sender", it) }
        }
    }
}

class TextPreparer(
    private val session: AuthSessionStore,
    private val crypto: MessageCrypto,
    private val chats: ChatApiService,
    private val groups: GroupDirectory,
    private val previousDraftKey: (suspend (String, String) -> String?)? = null,
) {
    suspend fun renewAttachment(draft: JsonObject) =
        TextSubmission.renewAttachment(draft, session, crypto, previousDraftKey)

    fun supportsRotation(draft: JsonObject): Boolean = previousDraftKey != null &&
        TextSubmission.DRAFT in draft && "_local_key" in draft &&
        (draft["_local_owner"] as? JsonPrimitive)?.content?.startsWith("acct:") == true


    /** Owner-only, read-only recovery. No recipient lookup, queue mutation or network send. */
    suspend fun reviewHeld(
        store: SocketOutboundQueueStore, account: String, peer: String, item: PendingSubmission,
    ): String? {
        val cache = store as? PreparedTextStore ?: return null
        if (item.failure !in setOf("recipient_changed", "recipient_unverified")) return null
        val login = session.loginIdentity()
        val key = session.getPublicKey() ?: return null
        val privateKey = session.getPrivateKey() ?: return null
        fun current() = login === session.loginIdentity() && account == session.messagingAccount() &&
            key == session.getPublicKey() && privateKey == session.getPrivateKey() && session.canSendEncryptedMessages()
        if (!current()) return null
        return try {
            val snapshot = cache.loadHeld(account, item.queueId) ?: return null
            val draft = Json.parseToJsonElement(snapshot).jsonObject
            if (draft["to"] != JsonPrimitive(peer) || draft["client_message_id"] != JsonPrimitive(item.clientId) ||
                draft["_local_owner"] != JsonPrimitive(account) || !current()) return null
            val original = SocketRetryPolicy.senderMessagingKey(draft) ?: return null
            val opening = if (original == key) privateKey else {
                if (!supportsRotation(draft)) return null
                previousDraftKey?.invoke(account, original) ?: return null
            }
            if (!current()) return null
            val plain = Json.parseToJsonElement(crypto.decryptMessage(
                draft.getValue(TextSubmission.DRAFT).jsonPrimitive.content,
                draft.getValue("_local_key").jsonPrimitive.content, crypto.decodePrivateKey(opening),
            )).jsonObject
            // Pre-binding sealed drafts contained only body and optional preview.
            if (listOf("to", "client_message_id").any { it in plain && plain[it] != draft[it] } ||
                plain["recipient_binding"] != draft["_local_recipient"]) return null
            if (!current() || cache.loadHeld(account, item.queueId) != snapshot || !current()) return null
            plain["body"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    suspend fun prepare(
        draft: JsonObject, store: SocketOutboundQueueStore, id: String,
        onTemporaryProbe: () -> Unit = {},
    ): JsonObject? = try {
        withTimeoutOrNull(12_000) {
            val owner = draft.getValue("_local_owner").jsonPrimitive.content
            val login = session.loginIdentity()
            val original = draft.getValue("sender_public_key").jsonPrimitive.content
            val key = session.getPublicKey()?.takeIf { it.isNotBlank() } ?: return@withTimeoutOrNull null
            val rotated = original != key
            if (rotated && !supportsRotation(draft)) return@withTimeoutOrNull null
            fun owned() = login === session.loginIdentity() && session.messagingAccount() == owner && session.getPublicKey() == key &&
                session.canSendEncryptedMessages()
            if (!owned()) return@withTimeoutOrNull null
            val cache = store as? PreparedTextStore
            val snapshot = cache?.loadDraft(owner, id)
            val stored = snapshot?.let { Json.parseToJsonElement(it).jsonObject }
            if ((rotated || "to" in draft) && stored == null) return@withTimeoutOrNull null
            if (cache != null && (stored == null || stored - "_local_wire" != draft - "_local_wire"))
                return@withTimeoutOrNull null
            // Group membership can change on each attempt. Refresh the audience before encryption.
            val cached = if ("to" in draft) stored?.get("_local_wire") as? JsonObject else null
            val binding = TextSubmission.validBinding((draft["_local_recipient"] as? JsonPrimitive)?.contentOrNull)
            if (cached != null && binding != null && cached["recipient_binding"] == JsonPrimitive(binding) &&
                "wire_id" in cached && "recipient_public_key" in cached && owned() && cached.keys.none { it.startsWith("_local_") } &&
                cached["sender_public_key"] == JsonPrimitive(key) &&
                listOf("to", "client_message_id").all { cached[it] == draft[it] })
                return@withTimeoutOrNull cached
            val openingKey = (if (rotated) previousDraftKey?.invoke(owner, original) else session.getPrivateKey())
                ?: return@withTimeoutOrNull null
            if (!owned()) return@withTimeoutOrNull null
            val wire = open(draft, key, openingKey, ::owned, onTemporaryProbe) ?: return@withTimeoutOrNull null
            if (!owned()) return@withTimeoutOrNull null
            if (cache != null && "to" in draft && "reconcile_only" !in wire && !cache.saveDraft(owner, id, checkNotNull(snapshot),
                    JsonObject(draft + ("_local_wire" to wire)).toString())) return@withTimeoutOrNull null
            wire.takeIf { owned() }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private suspend fun open(
        draft: JsonObject, publicKey: String, privateKey: String, owned: () -> Boolean,
        onTemporaryProbe: () -> Unit,
    ): JsonObject? {
        val account = session.getUsername() ?: return null
        if (!owned()) return null
        val plain = Json.parseToJsonElement(crypto.decryptMessage(
            draft.getValue(TextSubmission.DRAFT).jsonPrimitive.content,
            draft.getValue("_local_key").jsonPrimitive.content, crypto.decodePrivateKey(privateKey),
        )).jsonObject
        if (!owned()) return null
        val body = plain.getValue("body").jsonPrimitive.content
        val preview = plain["preview"]?.jsonPrimitive?.content
        val wire = draft.filterKeys { !it.startsWith("_local_") }.toMutableMap()
        wire["sender_public_key"] = JsonPrimitive(publicKey)
        // Older sealed media jobs defaulted to the upload type even with a caption.
        if (wire["attachment"] is JsonObject && body.isNotBlank()) wire["type"] = JsonPrimitive("mixed")
        val to = draft["to"]?.jsonPrimitive?.content
        if (to != null) {
            // Older sealed operations cannot prove who owned the username. A probe
            // can reconcile an earlier commit but contains no body or attachment.
            fun probe() = buildJsonObject {
                put("to", to)
                put("client_message_id", draft.getValue("client_message_id"))
                put("sender_public_key", publicKey)
                put("reconcile_only", true)
            }
            val binding = TextSubmission.validBinding((draft["_local_recipient"] as? JsonPrimitive)?.contentOrNull)
                ?: return probe()
            if (plain["to"] != draft["to"] || plain["client_message_id"] != draft["client_message_id"] ||
                plain["recipient_binding"] != JsonPrimitive(binding)) return null
            val result = chats.getReceiverPublicKey(to)
            if (result !is Resource.Success) {
                // Even a retired peer may have a committed message with a lost ACK.
                if (result is Resource.Error && result.httpStatus in setOf(403, 404)) return probe()
                return null
            }
            val currentBinding = TextSubmission.validBinding(result.data.recipient_binding)
            if (currentBinding == null) {
                // A legacy key endpoint cannot adjudicate a previously sealed
                // identity. Reconcile any commit but keep retrying on a negative ACK.
                onTemporaryProbe()
                return probe()
            }
            if (currentBinding != binding) return probe()
            wire["recipient_binding"] = JsonPrimitive(binding)
            wire["wire_id"] = JsonPrimitive(com.dino.message.corefeature.data.remote.util.CommonUuid.randomUuidString())
            if (!owned()) return null
            val key = crypto.decodePublicKeyOrNull(result.data.public_key) ?: return null
            // The server compares this public value under the recipient row lock.
            // It is never stored in the canonical message or forwarded to peers.
            wire["recipient_public_key"] = JsonPrimitive(result.data.public_key)
            val encrypted = crypto.encryptMessage(body, key)
            val copy = crypto.encryptMessage(body, crypto.decodePublicKey(publicKey))
            wire["message"] = JsonPrimitive(encrypted.encryptedMessage)
            wire["encrypted_key"] = JsonPrimitive(encrypted.encryptedKey)
            wire["sender_encrypted_message"] = JsonPrimitive(copy.encryptedMessage)
            wire["sender_encrypted_key"] = JsonPrimitive(copy.encryptedKey)
            if (preview != null) {
                val reply = crypto.encryptMessage(preview, key)
                wire["encrypted_reply_preview"] = JsonPrimitive(reply.encryptedMessage)
                wire["encrypted_reply_key"] = JsonPrimitive(reply.encryptedKey)
            }
        } else {
            val gid = draft.getValue("group_id").jsonPrimitive.int
            val result = groups.getGroupDetail(gid) as? Resource.Success ?: return null
            if (!owned() || result.data.id != gid) return null
            // Public intent is inside the sealed draft. A metadata change must never
            // turn an encrypted group submission into a plaintext publication.
            val publicRoom = plain["public_room"]?.jsonPrimitive?.booleanOrNull == true
            if (result.data.isPublicRoom != publicRoom) return null
            if (publicRoom) {
                wire["message"] = JsonPrimitive(body)
                if (preview != null) wire["encrypted_reply_preview"] = JsonPrimitive(preview)
                return JsonObject(wire).takeIf { owned() }
            }
            val keys = mutableMapOf<String, RsaPublicKey>()
            val comparison = mutableMapOf<String, JsonElement>()
            for (member in result.data.members.orEmpty()) {
                if (member.username.isBlank() || member.username in keys) return null
                if (member.username == account && member.publicKey != publicKey) return null
                val encoded = member.publicKey ?: return null
                keys[member.username] = crypto.decodePublicKeyOrNull(encoded) ?: return null
                comparison[member.username] = JsonPrimitive(encoded)
            }
            if (!owned() || account !in keys || result.data.memberCount > keys.size) return null
            val encrypted = crypto.encryptGroupMessage(body, keys)
            try {
                wire["message"] = JsonPrimitive(encrypted.encryptedMessage)
                // Compared against the locked audience only. Never copied to a recipient.
                wire["member_public_keys"] = JsonObject(comparison)
                wire["encrypted_keys"] = JsonObject(encrypted.encryptedKeys.mapValues { JsonPrimitive(it.value) })
                if (preview != null) wire["encrypted_reply_preview"] =
                    JsonPrimitive(crypto.encryptWithAesKey(preview, encrypted.rawAesKey))
            } finally {
                encrypted.rawAesKey.fill(0)
            }
        }
        return JsonObject(wire).takeIf { owned() }
    }
}

interface PreparedTextStore {
    suspend fun loadHeld(owner: String, id: String): String? = null

    suspend fun invalidateWire(owner: String, id: String, wireId: String): Boolean {
        val expected = loadDraft(owner, id) ?: return false
        val saved = Json.parseToJsonElement(expected).jsonObject
        val wire = saved["_local_wire"] as? JsonObject ?: return false
        if (wireId.isBlank() || wire["wire_id"] != JsonPrimitive(wireId)) return false
        if (saved["_local_owner"]?.jsonPrimitive?.content != owner || TextSubmission.DRAFT !in saved) return false
        return saveDraft(owner, id, expected, JsonObject(saved - "_local_wire").toString())
    }

    suspend fun loadDraft(owner: String, id: String): String?
    suspend fun saveDraft(owner: String, id: String, expected: String, payload: String): Boolean
}
