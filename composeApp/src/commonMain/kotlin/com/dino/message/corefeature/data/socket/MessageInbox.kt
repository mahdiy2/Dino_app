package com.dino.message.corefeature.data.socket

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*

data class EncryptedArrival(val id: String, val conversation: String, val ciphertext: String)
data class InboxPage(
    val previous: String?,
    val cursor: String,
    val arrivals: List<EncryptedArrival>,
    val removed: List<String>,
    val alreadyDelivered: List<String>,
    val incomingUnread: List<String> = emptyList(),
    val alreadyRead: List<String> = emptyList(),
    val acceptedStories: List<Pair<Long, String>> = emptyList(),
)

data class ReceiptBatch(val read: Boolean, val ids: List<String>)

interface InboxProjection {
    fun unprojected(account: String, conversation: String, afterId: String = ""): kotlinx.coroutines.flow.Flow<List<EncryptedArrival>>
    suspend fun projected(account: String, row: EncryptedArrival, current: () -> Boolean = { true })
}

interface MessageInboxStore {
    suspend fun resetCursor(account: String, previous: String): Boolean
    suspend fun cursor(account: String): String?
    suspend fun commitPage(account: String, page: InboxPage): Boolean
    suspend fun stage(account: String, arrivals: List<EncryptedArrival>)
    suspend fun receipt(account: String, conversation: String, ids: List<String>, read: Boolean): List<String>
    suspend fun viewed(account: String, ids: List<String>)
    fun hasPendingReceipts(account: String): kotlinx.coroutines.flow.Flow<Boolean> = kotlinx.coroutines.flow.emptyFlow()
    suspend fun pending(account: String): ReceiptBatch?
    suspend fun confirm(account: String, batch: ReceiptBatch)
}

/** Account-scoped encrypted inbox. A pending receipt is part of the stored row. */
class MessageInbox(
    private val store: MessageInboxStore,
    scope: CoroutineScope,
    private val emit: suspend (String, String, JsonObject) -> Boolean,
) {
    private class Connection(val account: String, val sync: Boolean) {
        val busy = MutableStateFlow(false)
        val awaitingReceipt = MutableStateFlow<ReceiptBatch?>(null)
        var retryFloorMs = 500L // Only touched by the cursor loop.
    }
    private val connection = MutableStateFlow<Connection?>(null)
    fun disconnected() { connection.value = null }
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val syncWake = Channel<Unit>(Channel.CONFLATED)
    private val syncing get() = connection.value?.takeIf { it.sync }?.account
    private val active get() = connection.value?.account

    init {
        // Another Room instance or a retiring login may commit after the drain went idle.
        scope.launch {
            connection.collectLatest { current ->
                if (current == null) return@collectLatest
                store.hasPendingReceipts(current.account).retryWhen { failure, _ ->
                    if (failure !is Exception || failure is CancellationException) return@retryWhen false
                    delay(1_000)
                    true
                }.collect { pending ->
                    if (pending && connection.value === current) wake.trySend(Unit)
                }
            }
        }
        scope.launch {
            for (signal in syncWake) {
                val current = connection.value?.takeIf { it.sync } ?: continue
                val account = current.account
                try {
                    if (current.busy.compareAndSet(true, false)) {
                        val floor = current.retryFloorMs
                        current.retryFloorMs = minOf(8_000L, floor * 2)
                        withTimeoutOrNull(kotlin.random.Random.nextLong(floor, floor * 2)) {
                            connection.first { it !== current }
                        }
                        if (connection.value !== current) continue
                    } else {
                        current.retryFloorMs = 500L
                    }
                    val cursor = store.cursor(account)
                    // A reconnect can change capabilities even for the same owner.
                    if (connection.value !== current) continue
                    val request = buildJsonObject { cursor?.let { put("cursor", it) } }
                    if (!emit(account, "sync_v2", request)) {
                        withTimeoutOrNull(5_000) { syncWake.receive() }
                        syncWake.trySend(Unit)
                        continue
                    }
                    // A lost response must not strand the cursor. Poll quietly to recover gaps.
                    withTimeoutOrNull(60_000) { syncWake.receive() }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    delay(5_000)
                }
                syncWake.trySend(Unit)
            }
        }
        scope.launch {
            for (signal in wake) {
                delay(75)
                val current = connection.value ?: continue
                val account = current.account
                try {
                    val batch = store.pending(account) ?: continue
                    if (connection.value !== current) continue
                    val cursorClient = current.sync
                    val payload = buildJsonObject {
                        if (cursorClient) put("sync_v2", true)
                        put("read", batch.read)
                        put("message_ids", JsonArray(batch.ids.map(::JsonPrimitive)))
                    }
                    // A fresh arrival or cursor page is not a confirmation. Replaying
                    // the head on every wake amplifies traffic while the server is busy.
                    current.awaitingReceipt.value = batch
                    try {
                        val sent = emit(account, "receipts_v2", payload)
                        withTimeoutOrNull(if (sent) 7_000L else 5_000L) {
                            connection.combine(current.awaitingReceipt) { live, pending ->
                                live !== current || pending == null
                            }.first { it }
                        }
                    } finally {
                        current.awaitingReceipt.value = null
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    delay(1_000)
                }
                wake.trySend(Unit)
            }
        }
    }

    /** Return only IDs that require the legacy path, or null when the whole batch is durable. */
    suspend fun legacyRemainder(account: String, event: String, data: JsonObject): JsonObject? {
        if (event !in receiptEvents || active != account) return data
        val conversation = if ("group" in event) {
            "group:" + (data.text("group_id") ?: return data)
        } else "private:" + (data.text("chat_id") ?: return data)
        val ids = data.ids().distinct()
        val stored = store.receipt(account, conversation, ids, event.startsWith("mark_read")).toSet()
        if (stored.isNotEmpty()) wake.trySend(Unit)
        val missing = ids.filterNot(stored::contains)
        return if (missing.isEmpty()) null else JsonObject(data + ("message_ids" to JsonArray(missing.map(::JsonPrimitive))))
    }

    suspend fun receive(account: String, event: String, data: JsonObject) {
        if (account.isBlank()) return
        val username = com.dino.message.corefeature.domain.session.wireUsername(account)
        when (event) {
            "sync_error_v2" -> {
                val current = connection.value ?: return
                if (data.text("username") != username || !current.sync || current.account != account) return
                if (data.text("code") == "busy") {
                    if (current.busy.compareAndSet(false, true)) syncWake.trySend(Unit)
                    return
                }
                if (data.text("code") != "invalid_cursor") return
                val previous = data.stringValue("previous") ?: return
                if (store.resetCursor(account, previous)) syncWake.trySend(Unit)
            }
            "changes_v2" -> {
                if (data.text("username") != username || syncing != account) return
                val next = data.stringValue("cursor") ?: return
                val changes = data["changes"] as? JsonArray ?: return
                val previous = when (data["previous"]) {
                    null, JsonNull -> null
                    else -> data.stringValue("previous") ?: return
                }
                if ("has_more" in data && (data["has_more"] as? JsonPrimitive)
                        ?.takeUnless { it.isString }?.booleanOrNull == null) return
                if ("version" in data && data["version"] != JsonPrimitive(2)) return
                if (changes.size > 100 || (data.text("has_more") == "true" &&
                        (changes.isEmpty() || next == previous))) return
                val seen = mutableSetOf<String>()
                val arrivals = mutableListOf<EncryptedArrival>()
                val deleted = mutableListOf<String>()
                val delivered = mutableListOf<String>()
                val unread = mutableListOf<String>()
                val read = mutableListOf<String>()
                val acceptedStories = mutableListOf<Pair<Long, String>>()
                for (value in changes) {
                    val row = value as? JsonObject ?: return
                    if (listOf("deleted", "key_unavailable", "delivered", "read").any { field ->
                            field in row && (row[field] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull == null
                        }) return
                    val mid = row.stringValue("message_id") ?: return
                    if (mid.length > 64 || !seen.add(mid)) return
                    if (row.text("deleted") == "true" && row.text("key_unavailable") == "true") return
                    if (row.text("deleted") == "true") {
                        deleted += mid
                        continue
                    }
                    // Expiring public content stays in the existing TTL-managed history.
                    if (row.text("key_unavailable") == "true") continue
                    if (row.text("encryption_mode") == "none" &&
                        (row.text("group_id")?.toIntOrNull() ?: 0) > 0) continue
                    // Only an explicit server placeholder promises a new change on key repair.
                    if (row.stringValue("encrypted_key") == null) return
                    if (row.stringValue("message") == null && row["attachment"] !is JsonObject) return
                    val from = row.stringValue("from") ?: return
                    if ("group_id" in row && row.text("group_id") == null) return
                    val destination = row.text("group_id")?.let {
                        val gid = it.toIntOrNull()?.takeIf { id -> id > 0 } ?: return
                        "group:$gid"
                    } ?: run {
                        val to = row.stringValue("to") ?: return
                        if (username != to && username != from) return
                        "private:" + if (from == username) to else from
                    }
                    if (from == username || row.text("delivered") == "true") delivered += mid
                    if (from != username) {
                        if (row.text("read") == "true") read += mid
                        else if (row.text("read") == "false") unread += mid
                    } else if (destination.startsWith("private:") && row.text("encrypted_key") == "story_reply") {
                        val attachment = row["attachment"] as? JsonObject
                        val story = attachment?.text("story_id")?.toLongOrNull()
                        val client = row.stringValue("client_message_id")
                        if (story != null && attachment.text("type") == "story_reply" &&
                            client != null && client.startsWith("story-reply:$story:v2-")) {
                            acceptedStories += story to client.removePrefix("story-reply:$story:")
                        }
                    }
                    arrivals += EncryptedArrival(mid, destination, row.toString())
                }
                val page = InboxPage(previous, next, arrivals, deleted, delivered, unread, read, acceptedStories)
                if (store.commitPage(account, page) && data.text("has_more") == "true") syncWake.trySend(Unit)
            }
            "connected" -> {
                connection.value = if (data.text("username") == username && data.text("messaging_version") == "2")
                    Connection(account, data.text("sync_v2") == "true") else null
                if (syncing != null) syncWake.trySend(Unit)
            }
            "receipts_confirmed_v2" -> {
                if (active != account || data.text("username") != username) return
                val read = (data["read"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull ?: return
                val raw = data["message_ids"] as? JsonArray ?: return
                if (raw.size !in 1..100) return
                val ids = raw.map {
                    (it as? JsonPrimitive)?.takeIf { id -> id.isString }?.content
                        ?.takeIf { id -> id.isNotBlank() && id.length <= 64 } ?: return
                }
                if (ids.distinct().size != ids.size) return
                val current = connection.value?.takeIf { it.account == account } ?: return
                val confirmed = ReceiptBatch(read, ids)
                store.confirm(account, confirmed)
                current.awaitingReceipt.compareAndSet(confirmed, null)
            }
            else -> {
                val group = event == "new_group_message" || event == "pending_group_messages"
                val messages = if (event.startsWith("pending_")) data["messages"] as? JsonArray ?: return
                    else JsonArray(listOf(data))
                val arrivals = messages.mapNotNull { element ->
                    val row = element as? JsonObject ?: return@mapNotNull null
                    val id = row.stringValue("message_id")?.takeIf { it.length <= 64 } ?: return@mapNotNull null
                    val from = row.stringValue("from") ?: return@mapNotNull null
                    if (from == username || row.stringValue("encrypted_key") == null ||
                        row.text("encryption_mode") == "none") return@mapNotNull null
                    if (row.stringValue("message") == null && row["attachment"] !is JsonObject) return@mapNotNull null
                    val destination = if (group) {
                        val gid = row.text("group_id")?.toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
                        if (data.text("group_id")?.toIntOrNull()?.let { it != gid } == true) return@mapNotNull null
                        "group:$gid"
                    } else {
                        if ("to" in row && row.stringValue("to") != username) return@mapNotNull null
                        "private:$from"
                    }
                    EncryptedArrival(id, destination, row.toString())
                }
                if (arrivals.isEmpty()) return
                store.stage(account, arrivals)
            }
        }
        wake.trySend(Unit)
    }

    private fun JsonObject.stringValue(name: String) =
        (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }

    private fun JsonObject.text(name: String) =
        (get(name) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.ids() = (get("message_ids") as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()

    companion object {
        val receiptEvents = setOf("ack_messages", "ack_group_messages", "mark_read_messages", "mark_read_group_messages")
        val events = setOf("connected", "sync_error_v2", "changes_v2", "receipts_confirmed_v2", "new_message", "new_group_message",
            "pending_messages", "pending_group_messages")
    }
}

/** Only mark a row projected after its idempotent chat write. A racing edit stays pending. */
internal suspend fun InboxProjection.projectInbox(
    account: String,
    conversation: String,
    currentAccount: () -> String?,
    reload: () -> Unit,
    apply: suspend (EncryptedArrival, Json) -> Boolean,
) {
    val json = Json { ignoreUnknownKeys = true }
    unprojected(account, conversation).collect { firstPage ->
        // Keyset paging leaves missing-key and malformed rows pending without
        // letting them hide later arrivals. Restart from the head on invalidation.
        var page = firstPage
        while (page.isNotEmpty()) {
            var changed = false
            for (row in page) {
                if (currentAccount() != account) return@collect
                try {
                    if (!apply(row, json)) continue
                    if (currentAccount() != account) return@collect
                    projected(account, row) { currentAccount() == account }
                    changed = true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Storage or key recovery can replay the original encrypted row.
                }
            }
            if (currentAccount() != account) return@collect
            if (changed) reload()
            if (page.size < 50) break
            page = unprojected(account, conversation, page.last().id).first()
        }
    }
}
