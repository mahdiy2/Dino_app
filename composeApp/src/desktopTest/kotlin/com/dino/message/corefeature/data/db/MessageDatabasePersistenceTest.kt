package com.dino.message.corefeature.data.db

import com.dino.message.corefeature.data.socket.InboxPage
import com.dino.message.corefeature.data.socket.MessageInbox
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import com.dino.message.corefeature.data.socket.EncryptedArrival
import com.dino.message.corefeature.data.socket.ReceiptBatch
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.dino.message.chatfeature.data.db.RoomConversationHistoryCache
import com.dino.message.chatfeature.data.local.MessageLocalEntity
import com.dino.message.chatfeature.data.local.toDomainEntity
import com.dino.message.chatfeature.data.local.toLocalEntity
import com.dino.message.chatfeature.presentation.viewmodel.ConversationHistoryStateHolder.Page
import com.dino.message.chatfeature.presentation.viewmodel.ConversationHistoryStateHolder.Row
import com.dino.message.corefeature.data.socket.RoomSocketOutboundQueueStore
import com.dino.message.corefeature.data.socket.SocketOutboundQueueRecord
import com.dino.message.crashfeature.data.local.CrashLogEntity
import com.dino.message.groupfeature.data.local.GroupMessageLocalEntity
import com.dino.message.groupfeature.data.local.toDomainEntity
import com.dino.message.groupfeature.data.local.toLocalEntity
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.CompletableDeferred
import com.dino.message.corefeature.data.socket.projectInbox

class MessageDatabasePersistenceTest {
    @Test
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun syncPressureRetriesTheSameCursorWithIncreasingDelay() = runTest {
        withDatabase { db ->
            val store = RoomSocketOutboundQueueStore(db.socketOutboundQueueDao())
            val probe = object : com.dino.message.corefeature.data.socket.MessageInboxStore by store {
                override suspend fun cursor(account: String) = "saved"
                override suspend fun resetCursor(account: String, previous: String): Boolean =
                    error("Busy must never invalidate the cursor")
            }
            val requests = kotlinx.coroutines.channels.Channel<Long>(kotlinx.coroutines.channels.Channel.UNLIMITED)
            val inbox = MessageInbox(probe, backgroundScope) { _, event, payload ->
                check(event == "sync_v2" && payload["cursor"] == kotlinx.serialization.json.JsonPrimitive("saved"))
                requests.send(testScheduler.currentTime)
                true
            }
            inbox.receive("alice", "connected", Json.parseToJsonElement(
                """{"username":"alice","messaging_version":2,"sync_v2":true}""").jsonObject)
            var previous = requests.receive()
            for (floor in listOf(500L, 1000L, 2000L, 4000L, 8000L, 8000L)) {
                inbox.receive("alice", "sync_error_v2", Json.parseToJsonElement(
                    """{"username":"alice","code":"busy","previous":"saved"}""").jsonObject)
                val next = requests.receive()
                assertTrue(next - previous in floor until floor * 2)
                previous = next
            }
        }
    }

    @Test
    fun reconnectDuringInboxReadsDropsOldCursorAndReceiptSnapshots() = runTest {
        withDatabase { db ->
            val store = RoomSocketOutboundQueueStore(db.socketOutboundQueueDao())
            val cursorStarted = CompletableDeferred<Unit>()
            val pendingStarted = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            val probe = object : com.dino.message.corefeature.data.socket.MessageInboxStore by store {
                override suspend fun cursor(account: String): String {
                    cursorStarted.complete(Unit)
                    resume.await()
                    return "stale"
                }

                override suspend fun pending(account: String): ReceiptBatch {
                    if (!pendingStarted.complete(Unit)) return ReceiptBatch(true, listOf("current"))
                    resume.await()
                    return ReceiptBatch(false, listOf("stale"))
                }
            }
            val emitted = CompletableDeferred<String>()
            val inbox = MessageInbox(probe, backgroundScope) { _, event, data ->
                emitted.complete("$event/" + data["message_ids"])
                true
            }
            inbox.receive("alice", "connected", Json.parseToJsonElement(
                """{"username":"alice","messaging_version":2,"sync_v2":true}""").jsonObject)
            cursorStarted.await()
            pendingStarted.await()
            inbox.disconnected()
            inbox.receive("alice", "connected", Json.parseToJsonElement(
                """{"username":"alice","messaging_version":2}""").jsonObject)
            resume.complete(Unit)
            assertEquals("""receipts_v2/["current"]""", emitted.await())
        }
    }

    @Test
    fun idleInboxDrainsExternalReceiptsOnlyForConnectedOwner() = kotlinx.coroutines.runBlocking {
        withDatabase { db ->
            val store = RoomSocketOutboundQueueStore(db.socketOutboundQueueDao())
            val idle = kotlinx.coroutines.CompletableDeferred<Unit>()
            val probe = object : com.dino.message.corefeature.data.socket.MessageInboxStore by store {
                override suspend fun pending(account: String): ReceiptBatch? =
                    store.pending(account).also { if (it == null) idle.complete(Unit) }
            }
            val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
            val sent = kotlinx.coroutines.channels.Channel<String>(kotlinx.coroutines.channels.Channel.UNLIMITED)
            try {
                val inbox = MessageInbox(probe, scope) { account, event, data ->
                    sent.send("$account/$event/" + data["message_ids"])
                    true
                }
                kotlinx.coroutines.withTimeout(10_000) {
                    inbox.receive("alice", "connected", Json.parseToJsonElement(
                        """{"username":"alice","messaging_version":2}""").jsonObject)
                    idle.await()
                    store.stage("other", listOf(EncryptedArrival("hidden", "private:bob", "payload")))
                    store.stage("alice", listOf(EncryptedArrival("late", "private:bob", "payload")))
                    assertEquals("""alice/receipts_v2/["late"]""", sent.receive())
                    inbox.disconnected()
                    assertEquals(listOf("hidden"), store.pending("other")?.ids)
                }
            } finally {
                scope.coroutineContext[kotlinx.coroutines.Job]!!.cancelAndJoin()
            }
        }
    }

    @Test
    fun activeGatewaysObserveLateVerifiedAdmissionAndExternalCompletion() = kotlinx.coroutines.runBlocking {
        withDatabase { db ->
            val owner = "acct:${"a".repeat(64)}:alice"
            val previous = "login:old-session:alice"
            val dao = db.socketOutboundQueueDao()
            val old = RoomSocketOutboundQueueStore(dao)
            val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
            val gateways = List(2) {
                val store = RoomSocketOutboundQueueStore(dao) { if (it == owner) setOf(previous) else emptySet() }
                com.dino.message.corefeature.data.socket.SharedRealtimeGateway(
                    { owner }, { "" }, store, scope, { 0L },
                ) { error("Offline restore must not create a transport") }
            }
            try {
                for (gateway in gateways) assertFalse(gateway.connect())
                for (partition in listOf("alice", "login:other:alice", previous)) {
                    assertTrue(old.insert(SocketOutboundQueueRecord(partition, "send_message", partition, "json_object",
                        """{"to":"bob","client_message_id":"late","_local_owner":"$partition"}""",
                        "${partition.length}:$partition:private:bob:late", 0, 0, 1)))
                }
                kotlinx.coroutines.withTimeout(10_000) {
                    gateways.forEach { it.queuedOutboundCount.first { count -> count == 1 } }
                    assertEquals(previous, old.restore(owner).single().queueId)
                    assertTrue(old.restore(previous).isEmpty())
                    old.accept(owner, previous, "canonical")
                    gateways.forEach { it.queuedOutboundCount.first { count -> count == 0 } }
                }
                // No further queue writes. Each separate table must wake recovery.
                old.remember(previous, 42, "key",
                    com.dino.message.corefeature.data.socket.SealedStoryReply("legacy", "sealed", "wrapped"))
                kotlinx.coroutines.withTimeout(10_000) {
                    old.savedReplies(owner, "").first { it.singleOrNull()?.operationId == "legacy" }
                    old.stage(previous, listOf(EncryptedArrival("late-mid", "private:bob", "payload")))
                    while (old.pending(owner) == null) kotlinx.coroutines.delay(20)
                    assertEquals(ReceiptBatch(false, listOf("late-mid")), old.pending(owner))
                    old.stage(previous, listOf(EncryptedArrival("late-mid", "private:bob", "payload")))
                    old.viewed(previous, listOf("late-mid"))
                    while (old.pending(owner)?.read != true) kotlinx.coroutines.delay(20)
                    old.confirm(owner, ReceiptBatch(true, listOf("late-mid")))
                    assertEquals(null, old.pending(owner))
                }
                assertEquals(setOf("alice", "login:other:alice"), old.getAll().map { it.ownerUsername }.toSet())
            } finally {
                gateways.forEach { it.disconnect() }
                scope.coroutineContext[kotlinx.coroutines.Job]!!.cancelAndJoin()
            }
        }
    }

    @Test
    fun verifiedLoginUpgradePreservesSealedWorkAndQuarantinesOtherOwners() = runTest {
        withDatabase { db ->
            val previous = "login:old-session:alice"
            val account = "acct:${"a".repeat(64)}:alice"
            val dao = db.socketOutboundQueueDao()
            val store = RoomSocketOutboundQueueStore(dao) { requested -> if (requested == account) setOf(previous) else emptySet() }
            for (owner in listOf(previous, "alice", "login:other:alice")) {
                assertTrue(store.insert(SocketOutboundQueueRecord(owner, "send_message", owner, "json_object",
                    """{"to":"bob","client_message_id":"op","_local_owner":"$owner","_local_ciphertext":"sealed"}""",
                    "${owner.length}:$owner:private:bob:op", 2, 55, 1)))
            }
            store.stage(previous, listOf(EncryptedArrival("mid", "private:bob", "ciphertext")))
            store.viewed(previous, listOf("mid"))
            store.remember(previous, 42, "key", com.dino.message.corefeature.data.socket.SealedStoryReply("legacy","sealed","key"))
            repeat(2) {
                val row = store.restore(account).single()
                assertEquals(previous, row.queueId)
                assertEquals("${account.length}:$account:private:bob:op", row.dedupeKey)
                assertEquals(2, row.attempts)
                assertTrue(row.payloadBody!!.contains(account))
                assertEquals("op", store.observe(account, "private:bob").first().single().clientId)
                assertEquals(ReceiptBatch(true, listOf("mid")), store.pending(account))
                assertEquals("legacy", store.unfinished(account, 42, "key").single().operationId)
                assertTrue(store.restore(previous).isEmpty())
                assertEquals(1, store.restore("alice").size)
                assertEquals(1, store.restore("login:other:alice").size)
            }
        }
    }

    @Test
    fun verifiedPredecessorsMergeOnlyExactReadsAndKeepConflictingSendsIsolated() = runTest {
        withDatabase { db ->
            val owner = "acct:${"a".repeat(64)}:alice"
            val first = "login:first:alice"
            val second = "login:second:alice"
            val dao = db.socketOutboundQueueDao()
            val store = RoomSocketOutboundQueueStore(dao) { if (it == owner) setOf(first, second) else emptySet() }
            val ids = listOf("match", "changed", "different", "removed", "read")
            store.stage(owner, ids.map { EncryptedArrival(it, "private:bob", "payload") })
            dao.removeInbox(owner, listOf("removed"))
            dao.confirm(owner, listOf("read"), 1, -1)
            store.stage(first, ids.map { EncryptedArrival(it,
                if (it == "different") "private:eve" else "private:bob",
                if (it == "changed") "other" else "payload") })
            store.viewed(first, ids)
            store.stage(second, listOf(EncryptedArrival("extra", "private:bob", "extra")))
            for (account in listOf(owner, second)) {
                assertTrue(store.insert(SocketOutboundQueueRecord(account, "send_message", account, "json_object",
                    """{"to":"bob","client_message_id":"op","_local_owner":"$account"}""",
                    "${account.length}:$account:private:bob:op", 0, 0, 1)))
            }
            assertEquals(owner, store.restore(owner).single().queueId)
            store.accept(owner, owner, "accepted")
            assertTrue(store.restore(owner).isEmpty())
            assertEquals(second, store.restore(second).single().queueId)
            assertEquals(ReceiptBatch(true, listOf("match")), store.pending(owner))
            store.confirm(owner, ReceiptBatch(true, listOf("match")))
            store.restore(owner)
            assertEquals(setOf("changed", "different", "extra"), store.pending(owner)!!.ids.toSet())
        }
    }

    @Test
    fun verifiedSyncImportsOnlyMatchingLegacyReadsAndConfirmsScopedStory() = runTest {
        withDatabase { db ->
            val owner = "acct:${"a".repeat(64)}:alice"
            val store = RoomSocketOutboundQueueStore(db.socketOutboundQueueDao())
            val inbox = MessageInbox(store, backgroundScope) { _, _, _ -> true }
            fun message(id: String, key: String, read: Boolean = false) =
                """{"message_id":"$id","from":"bob","to":"alice","message":"sealed","encrypted_key":"$key","read":$read}"""
            val original = listOf("match", "changed", "seen").map {
                EncryptedArrival(it, "private:bob", message(it, "original"))
            }
            store.stage("alice", original)
            store.viewed("alice", original.map { it.id })
            val saved = com.dino.message.corefeature.data.socket.SealedStoryReply("v2-operation", "sealed", "wrapped")
            store.remember(owner, 5, "pk", saved)
            inbox.receive(owner, "connected", Json.parseToJsonElement(
                """{"username":"alice","messaging_version":2,"sync_v2":true}"""
            ).jsonObject)
            suspend fun sync(previous: String, next: String, story: Long) {
                val sent = """{"message_id":"story-$story","from":"alice","to":"bob","message":"reply","encrypted_key":"story_reply","attachment":{"type":"story_reply","story_id":$story},"client_message_id":"story-reply:$story:v2-operation"}"""
                val changes = listOf(message("match","original"), message("changed","other"),
                    message("seen","original",true), sent).joinToString(",")
                inbox.receive(owner, "changes_v2", Json.parseToJsonElement(
                    """{"username":"alice","previous":$previous,"cursor":"$next","changes":[$changes]}"""
                ).jsonObject)
            }
            sync("null", "first", 6)
            assertEquals(ReceiptBatch(true, listOf("match")), store.pending(owner))
            assertEquals(1, store.unfinished(owner, 5, "pk").size)
            sync("null", "stale", 5)
            assertEquals(1, store.unfinished(owner, 5, "pk").size)
            sync("\"first\"", "second", 5)
            assertTrue(store.unfinished(owner, 5, "pk").isEmpty())
            store.confirm(owner, ReceiptBatch(true, listOf("match")))
            assertEquals(ReceiptBatch(false, listOf("changed")), store.pending(owner))
            assertEquals(3, store.pending("alice")?.ids?.size)
        }
    }

    @Test
    fun sameNameAccountsCannotShareProjectionsReceiptsOrQueueControls() = runTest {
        withDatabase { db ->
            val old = "acct:${"a".repeat(64)}:alice"
            val new = "acct:${"b".repeat(64)}:alice"
            val dao = db.socketOutboundQueueDao()
            val store = RoomSocketOutboundQueueStore(dao)
            val inbox = MessageInbox(store, backgroundScope) { _, _, _ -> true }
            inbox.receive(old, "connected", Json.parseToJsonElement(
                """{"username":"alice","messaging_version":2,"sync_v2":true}"""
            ).jsonObject)
            inbox.receive(old, "changes_v2", Json.parseToJsonElement(
                """{"username":"alice","previous":null,"cursor":"v1","changes":[{"message_id":"one","from":"bob","to":"alice","message":"cipher","encrypted_key":"wrapped"}]}"""
            ).jsonObject)
            assertEquals("v1", store.cursor(old))
            assertNull(store.cursor(new))
            assertNull(store.pending(new))
            assertEquals("one", store.unprojected(old, "private:bob").first().single().id)
            val privateDao = db.messageDao()
            val groupDao = db.groupMessageDao()
            for (owner in listOf("", old, new)) {
                privateDao.upsertMessagesByMessageId(listOf(privateMessage("same", "row-$owner", "1").copy(account = owner)))
                groupDao.upsertMessagesByMessageId(listOf(groupMessage("same", "row-$owner", "1").copy(account = owner)))
            }
            privateDao.markMessageSeenByMessageId("same", old)
            groupDao.updateReactionsByMessageId("same", "reaction", old)
            assertFalse(checkNotNull(privateDao.getMessageByMessageId("same", new)).isSeen)
            assertNull(groupDao.getMessageByMessageId("same", new)?.reactionsJson)
            assertTrue(store.insert(SocketOutboundQueueRecord("q", "send_message", old, "json_object",
                """{"to":"chat-a","client_message_id":"op","message":"sealed"}""", old, 0, 0, 1)))
            store.reject(new, "q", "blocked")
            store.accept(new, "q", "wrong")
            assertNull(store.observe(old, "private:chat-a").first().single().failure)
            assertFalse(store.resolve(new, "q", true))
            assertFalse(store.resolve(new, "q", false))
            assertTrue(store.restore(new).isEmpty())
            dao.clearConversationCache(old)
            assertEquals("q", store.restore(old).single().queueId)
            assertTrue(store.receipt(old, "private:chat-a", listOf("same"), true).isEmpty())
            for (owner in listOf("", new)) {
                assertEquals("row-$owner", privateDao.getMessageByMessageId("same", owner)?.content)
                assertEquals("row-$owner", groupDao.getMessageByMessageId("same", owner)?.content)
            }
        }
    }


    @Test
    fun peerProofSurvivesLegacyUpdatesAndRejectsConflictingReassignment() = runTest {
        withDatabase { db ->
            val owner = "acct:${"a".repeat(64)}:alice"
            val chat = com.dino.message.chatfeature.data.repository.RoomChatMessageStore(db.messageDao(), owner)
            val row = privateMessage("mid", "content", "1").toDomainEntity()
            val stamped = row.copy(peerBinding = "b".repeat(64))
            chat.upsertMessagesByMessageId(listOf(row))
            chat.upsertMessagesByMessageId(listOf(stamped))
            chat.upsertMessagesByMessageId(listOf(row))
            kotlin.test.assertFailsWith<IllegalStateException> {
                chat.upsertMessagesByMessageId(listOf(row.copy(peerBinding = "c".repeat(64))))
            }
            assertEquals(stamped.peerBinding, chat.getMessages(row.chatId, 5, 0).single().peerBinding)
        }
    }

    @Test
    fun retiredProjectionCannotCommitOrHideReplayAfterLogout() = runTest {
        withDatabase { db ->
            val owner = "acct:${"a".repeat(64)}:alice"
            val dao = db.socketOutboundQueueDao()
            val queue = RoomSocketOutboundQueueStore(dao)
            val row = EncryptedArrival("mid", "private:bob", "sealed")
            queue.stage(owner, listOf(row))
            var checks = 0
            val chat = com.dino.message.chatfeature.data.repository.RoomChatMessageStore(db.messageDao(), owner) { ++checks == 1 }
            val group = com.dino.message.groupfeature.data.repository.RoomGroupMessageStore(db.groupMessageDao(), owner) { false }
            kotlin.test.assertFailsWith<kotlinx.coroutines.CancellationException> {
                chat.saveMessage(privateMessage("mid", "private", "1").toDomainEntity())
            }
            assertNull(db.messageDao().getMessageByMessageId("mid", owner))
            dao.clearConversationCache(owner)
            kotlin.test.assertFailsWith<kotlinx.coroutines.CancellationException> {
                group.upsertGroupMessagesByMessageId(listOf(groupMessage("gid", "group", "1").toDomainEntity()))
            }
            assertNull(db.groupMessageDao().getMessageByMessageId("gid", owner))
            kotlin.test.assertFailsWith<kotlinx.coroutines.CancellationException> {
                queue.projected(owner, row) { false }
            }
            assertEquals(row, queue.unprojected(owner, row.conversation).first().single())
        }
    }

    @Test
    fun logoutClearsPlaintextWithoutDroppingDurableWork() = runTest {
        withDatabase { db ->
            val dao = db.socketOutboundQueueDao()
            val store = RoomSocketOutboundQueueStore(dao)
            db.messageDao().insertMessage(privateMessage("mid", "private", "1").copy(account = "alice"))
            db.groupMessageDao().insertMessage(groupMessage("gid", "group", "1").copy(account = "alice"))
            val arrival = EncryptedArrival("mid", "private:chat-a", "sealed")
            assertTrue(store.commitPage("alice", InboxPage(null, "cursor", listOf(arrival), emptyList(), emptyList())))
            store.projected("alice", arrival)
            store.viewed("alice", listOf("mid"))
            store.remember("alice", 7, "pk", com.dino.message.corefeature.data.socket.SealedStoryReply("r", "sealed", "wrapped"))
            for (owner in listOf("alice", "bob")) {
                assertTrue(store.insert(SocketOutboundQueueRecord(owner, "send_message", owner, "json_object",
                    """{"to":"chat-a","client_message_id":"op","message":"sealed"}""", owner, 0, 0, 1)))
            }
            store.reject("bob", "bob", "blocked")
            repeat(2) { dao.clearConversationCache("alice") }
            assertNull(db.messageDao().getMessageByMessageId("mid", "alice"))
            assertNull(db.groupMessageDao().getMessageByMessageId("gid", "alice"))
            assertEquals("cursor", store.cursor("alice"))
            assertEquals(ReceiptBatch(true, listOf("mid")), store.pending("alice"))
            assertEquals(arrival, store.unprojected("alice", "private:chat-a").first().single())
            assertEquals("r", store.unfinished("alice", 7, "pk").single().operationId)
            assertEquals("alice", store.restore("alice").single().queueId)
            assertEquals(Long.MAX_VALUE, store.restore("bob").single().nextAttemptAtMs)
            assertEquals("blocked", store.observe("bob", "private:chat-a").first().single().failure)
        }
    }

    @Test
    fun deletionBeforeSocketArrivalCannotResurrectOrAcknowledgeContent() = runTest {
        withDatabase { db ->
            val store = RoomSocketOutboundQueueStore(db.socketOutboundQueueDao())
            val item = EncryptedArrival("late", "group:9", "cipher")
            val removal = InboxPage(null, "cursor", emptyList(), listOf(item.id), emptyList())
            val group = groupMessage("late", "original", "1").copy(account = "alice")
            val direct = privateMessage("late", "original", "1").copy(account = "alice")
            db.groupMessageDao().insertMessage(group)
            db.messageDao().insertMessage(direct)
            db.messageDao().insertMessage(direct.copy(account = "bob"))
            assertEquals(true, store.commitPage("alice", removal))
            db.groupMessageDao().upsertMessagesByMessageId(listOf(group))
            db.messageDao().insertMessage(direct)
            assertNull(db.groupMessageDao().getMessageByMessageId("late", "alice"))
            assertNull(db.messageDao().getMessageByMessageId("late", "alice"))
            assertNotNull(db.messageDao().getMessageByMessageId("late", "bob"))
            store.stage("alice", listOf(item))
            store.stage("bob", listOf(item))
            assertNull(store.pending("alice"))
            assertEquals(item.copy(ciphertext = ""), store.unprojected("alice", "group:9").first().single())
            assertEquals(item, store.unprojected("bob", "group:9").first().single())
        }
    }

    @Test
    fun conflictingConversationRollsBackTheWholeSyncPage() = runTest {
        withDatabase { db ->
            val store = RoomSocketOutboundQueueStore(db.socketOutboundQueueDao())
            val original = EncryptedArrival("mid", "private:bob", "cipher")
            store.stage("alice", listOf(original))
            val wrong = original.copy(conversation = "group:9", ciphertext = "different")
            kotlin.test.assertFailsWith<IllegalStateException> {
                store.commitPage("alice", InboxPage(null, "bad", listOf(wrong), listOf("earlier"), emptyList()))
            }
            assertNull(store.cursor("alice"))
            assertEquals(original, store.unprojected("alice", "private:bob").first().single())
            store.stage("alice", listOf(original.copy(id = "earlier")))
            assertEquals(setOf("earlier", "mid"), store.pending("alice")?.ids?.toSet())
        }
    }

    @Test
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun arrivalsDuringReceiptWaitDoNotReplayTheHeadBeforeConfirmation() = runTest {
        withDatabase { db ->
            val store = RoomSocketOutboundQueueStore(db.socketOutboundQueueDao())
            var batch = ReceiptBatch(false, listOf("first"))
            val probe = object : com.dino.message.corefeature.data.socket.MessageInboxStore by store {
                override suspend fun pending(account: String) = batch
                override suspend fun confirm(account: String, batch: ReceiptBatch) = Unit
                override suspend fun stage(account: String, arrivals: List<EncryptedArrival>) = Unit
                override fun hasPendingReceipts(account: String) = kotlinx.coroutines.flow.emptyFlow<Boolean>()
            }
            val emitted = mutableListOf<String>()
            val inbox = MessageInbox(probe, backgroundScope) { _, event, payload ->
                check(event == "receipts_v2")
                emitted.add(payload["message_ids"].toString())
                true
            }
            inbox.receive("alice", "connected", Json.parseToJsonElement(
                """{"username":"alice","messaging_version":2}""").jsonObject)
            testScheduler.advanceTimeBy(100)
            repeat(10) { i ->
                inbox.receive("alice", "new_message", Json.parseToJsonElement(
                    """{"from":"bob","message_id":"next$i","message":"fixture","encrypted_key":"fixture"}""").jsonObject)
                testScheduler.advanceTimeBy(100)
            }
            assertEquals(listOf("""["first"]"""), emitted)
            batch = ReceiptBatch(true, listOf("next"))
            inbox.receive("alice", "receipts_confirmed_v2", Json.parseToJsonElement(
                """{"username":"alice","message_ids":["first"],"read":false}""").jsonObject)
            testScheduler.advanceTimeBy(100)
            assertEquals(listOf("""["first"]""", """["next"]"""), emitted)
            testScheduler.advanceTimeBy(7100)
            assertEquals(3, emitted.size)
        }
    }

    @Test
    fun failedReceiptEmitRetriesAndRequiresMatchingConfirmation() = runTest {
        withDatabase { db ->
            val store = RoomSocketOutboundQueueStore(db.socketOutboundQueueDao())
            val retry = CompletableDeferred<Unit>()
            var attempts = 0
            val inbox = MessageInbox(store, backgroundScope) { _, event, _ ->
                check(event == "receipts_v2")
                if (++attempts == 2) retry.complete(Unit)
                attempts > 1
            }
            store.stage("alice", listOf(EncryptedArrival("mid", "private:bob", "cipher")))
            inbox.receive("alice", "connected", Json.parseToJsonElement(
                """{"username":"alice","messaging_version":2}"""
            ).jsonObject)
            retry.await()
            for (ids in listOf("""["mid",null]""", """["mid",1]""", """["mid","mid"]""")) {
                inbox.receive("alice", "receipts_confirmed_v2", Json.parseToJsonElement(
                    """{"username":"alice","message_ids":$ids,"read":false}"""
                ).jsonObject)
                assertEquals(ReceiptBatch(false, listOf("mid")), store.pending("alice"))
            }
            for (owner in listOf("bob", "alice")) {
                inbox.receive("alice", "receipts_confirmed_v2", Json.parseToJsonElement(
                    """{"username":"$owner","message_ids":["mid"],"read":false}"""
                ).jsonObject)
                assertEquals(owner == "alice", store.pending("alice") == null)
            }
        }
    }

    @Test
    fun malformedSyncCannotSkipUnstoredMessagesAndExplicitKeyRepairAdvances() = runTest {
        withDatabase { db ->
            val store = RoomSocketOutboundQueueStore(db.socketOutboundQueueDao())
            val inbox = MessageInbox(store, backgroundScope) { _, _, _ -> true }
            inbox.receive("alice", "connected", Json.parseToJsonElement(
                """{"username":"alice","messaging_version":2,"sync_v2":true}"""
            ).jsonObject)
            suspend fun page(changes: String, previous: String, next: String) {
                inbox.receive("alice", "changes_v2", Json.parseToJsonElement(
                    """{"username":"alice","previous":$previous,"cursor":"$next","changes":[$changes]}"""
                ).jsonObject)
            }
            val valid = """{"message_id":"one","from":"bob","to":"alice","message":"cipher","encrypted_key":"wrapped"}"""
            for (fields in listOf(
                """"cursor":123""", """"cursor":"next","previous":false""",
                """"cursor":"next","version":1""", """"cursor":"next","has_more":"true"""",
            )) {
                inbox.receive("alice", "changes_v2", Json.parseToJsonElement(
                    """{"username":"alice",$fields,"changes":[$valid]}"""
                ).jsonObject)
                assertNull(store.cursor("alice"))
                assertNull(store.pending("alice"))
            }
            for (bad in listOf(valid, """{"message_id":"two"}""", valid.replace("alice", "eve").replace("one", "two"))) {
                page("$valid,$bad", "null", "first")
                assertNull(store.cursor("alice"))
                assertNull(store.pending("alice"))
            }
            page("""$valid,{"message_id":"two","key_unavailable":true}""", "null", "first")
            assertEquals("first", store.cursor("alice"))
            assertEquals(listOf("one"), store.pending("alice")?.ids)
            page(valid.replace("one", "two"), "\"first\"", "second")
            assertEquals("second", store.cursor("alice"))
            assertEquals(setOf("one", "two"), store.pending("alice")?.ids?.toSet())
        }
    }

    @Test
    fun blockedInboxPagesDoNotHideLaterArrivals() = runTest {
        withDatabase { db ->
            val store = RoomSocketOutboundQueueStore(db.socketOutboundQueueDao())
            val items = (100..210).map { EncryptedArrival("id$it", "group:9", "cipher") }
            store.stage("alice", items)
            val loaded = CompletableDeferred<Unit>()
            val collector = launch {
                store.projectInbox("alice", "group:9", { "alice" }, { loaded.complete(Unit) }) { row, _ ->
                    if (row.id == "id100") error("malformed")
                    row.id >= "id200"
                }
            }
            try {
                loaded.await()
                assertEquals(items.take(50), store.unprojected("alice", "group:9").first())
                assertEquals(items.slice(50..99), store.unprojected("alice", "group:9", "id149").first())
                assertEquals(0, store.unprojected("alice", "group:9", "id199").first().size)
            } finally {
                collector.cancelAndJoin()
            }
        }
    }

    @Test
    fun recoveryRepairsLegacyProjectionsAndKeepsInsertionOrderAcrossClockChanges() = runTest {
        withDatabase { db ->
            val dao = db.socketOutboundQueueDao()
            val store = RoomSocketOutboundQueueStore(dao)
            for ((i, owner) in listOf("alice", "alice", "eve").withIndex()) {
                dao.insert(com.dino.message.corefeature.data.socket.SocketOutboundQueueEntity(
                    "q$i", "send_message", owner, "json_object",
                    """{"to":"bob","client_message_id":"op$i"}""", "key$i", 0,
                    if (i == 0) Long.MAX_VALUE else 0L, 3L - i,
                ))
            }
            repeat(2) { assertEquals(listOf("q0", "q1"), store.restore("alice").map { it.queueId }) }
            assertEquals("rejected", store.observe("alice", "private:bob").first().single { it.queueId == "q0" }.failure)
            assertEquals(emptyList(), store.observe("eve", "private:bob").first())
            assertEquals(true, store.resolve("alice", "q0", true))
            assertEquals(listOf("q1"), store.restore("alice").map { it.queueId })
            assertEquals(listOf("q2"), store.restore("eve").map { it.queueId })
        }
    }

    @Test
    fun deletionFailureRemainsActionableAcrossRestore() = runTest {
        withDatabase { db ->
            val store = RoomSocketOutboundQueueStore(db.socketOutboundQueueDao())
            val item = SocketOutboundQueueRecord("del", "delete_message_for_me", "alice", "json_object",
                """{"chat_id":"bob","message_id":"mid"}""", "del-key", 0, 0, 1)
            assertTrue(store.insert(item))
            val state = store.observe("alice", "private:bob")
            store.reject("alice", "del", "delete_not_found")
            assertEquals(Long.MAX_VALUE, store.restore("alice").single().nextAttemptAtMs)
            assertEquals("delete_not_found", state.first().single().failure)
            assertFalse(store.resolve("eve", "del", true))
            assertTrue(store.resolve("alice", "del", false))
            assertNull(state.first().single().failure)
            assertTrue(store.resolve("alice", "del", true))
            assertTrue(state.first().isEmpty())
            assertTrue(store.getAll().isEmpty())
        }
    }

    @Test
    fun submissionAndIntentCommitAndReconcileTogether() = runTest {
        withDatabase { db ->
            val store = RoomSocketOutboundQueueStore(db.socketOutboundQueueDao())
            val item = SocketOutboundQueueRecord(
                "q", "send_message", "alice", "json_object",
                """{"to":"bob","client_message_id":"op","message":"cipher"}""",
                "alice:bob:op", 0, 0, 1,
            )
            assertEquals(true, store.insert(item))
            assertEquals(false, store.insert(item.copy(queueId = "q2")))
            val state = store.observe("alice", "private:bob")
            assertEquals("op", state.first().single().clientId)
            store.reject("alice", "q", "blocked")
            assertEquals("blocked", state.first().single().failure)
            assertFalse(store.resolve("eve", "q", true))
            assertEquals(true, store.resolve("alice", "q", false))
            assertNull(state.first().single().failure)
            store.accept("alice", "q", "mid")
            assertEquals(0, store.getAll().size)
            assertEquals(0, state.first().size)
        }
    }

    @Test
    fun visibleHistoryBeforeSocketArrivalQueuesOnlyStoredIdsAndDoesNotRegressRead() = runTest {
        withDatabase { db ->
            val store = RoomSocketOutboundQueueStore(db.socketOutboundQueueDao())
            db.messageDao().insertMessage(privateMessage("mid", "hello", "1").copy(account = "bob"))
            val conversation = "private:chat-a"
            val ids = listOf("mid", "missing")
            assertEquals(emptyList(), store.receipt("bob", "private:wrong", ids, true))
            assertEquals(listOf("mid"), store.receipt("bob", conversation, ids, true))
            val read = ReceiptBatch(true, listOf("mid"))
            assertEquals(read, store.pending("bob"))
            store.confirm("bob", read)
            val item = EncryptedArrival("mid", conversation, "cipher")
            store.stage("bob", listOf(item))
            assertEquals(listOf(item), store.unprojected("bob", conversation).first())
            assertNull(store.pending("bob"))
        }
    }

    @Test
    fun projectionIsBoundedAndFencesConcurrentChangesAndLateEvents() = runTest {
        withDatabase { db ->
            val store = RoomSocketOutboundQueueStore(db.socketOutboundQueueDao())
            val items = (1..120).map { EncryptedArrival("id$it", "group:9", "original") }
            store.stage("alice", items)
            assertEquals(0, store.unprojected("bob", "group:9").first().size)
            val flow = store.unprojected("alice", "group:9")
            val first = flow.first()
            assertEquals(50, first.size)
            val edited = first.first().copy(ciphertext = "edited")
            val removed = first.last()
            assertEquals(true, store.commitPage("alice", InboxPage(null, "new", listOf(edited),
                listOf(removed.id), emptyList())))
            first.forEach { store.projected("alice", it) }
            store.stage("alice", first)
            assertEquals(false, store.resetCursor("alice", "old"))
            assertEquals(true, store.resetCursor("alice", "new"))
            assertNull(store.cursor("alice"))
            val remaining = flow.first()
            assertEquals(edited, remaining.single { it.id == edited.id })
            assertEquals("", remaining.single { it.id == removed.id }.ciphertext)
            remaining.forEach { store.projected("alice", it) }
            assertEquals(22, flow.first().size)
        }
    }

    @Test
    fun receiptRecoveryIsIdempotentAndScopedAcrossRestart() = runTest {
        val path = Files.createTempFile("inbox-", ".db")
        val item = EncryptedArrival("mid", "private:bob", "cipher")
        try {
            val original = buildMessageDatabase(path.toString())
            try {
                val store = RoomSocketOutboundQueueStore(original.socketOutboundQueueDao())
                store.stage("alice", listOf(item, item))
            } finally {
                original.close()
            }
            val db = buildMessageDatabase(path.toString())
            try {
                val store = RoomSocketOutboundQueueStore(db.socketOutboundQueueDao())
                assertNull(store.pending("eve"))
                val page = InboxPage(null, "opaque", listOf(item), emptyList(), emptyList())
                assertEquals(true, store.commitPage("alice", page))
                assertEquals(false, store.commitPage("alice", page.copy(cursor = "stale")))
                assertEquals("opaque", store.cursor("alice"))
                assertNull(store.cursor("eve"))
                val delivered = ReceiptBatch(false, listOf("mid"))
                assertEquals(delivered, store.pending("alice"))
                store.viewed("alice", delivered.ids)
                store.confirm("alice", delivered)
                assertEquals(delivered.copy(read = true), store.pending("alice"))
                store.confirm("alice", delivered.copy(read = true))
                store.stage("alice", listOf(item))
                assertNull(store.pending("alice"))
                assertEquals("cipher", db.socketOutboundQueueDao().arrivals("alice", "private:bob", "").single().ciphertext)
            } finally {
                db.close()
            }
        } finally {
            deleteDatabaseFiles(path)
        }
    }

    @Test
    fun migrationFromVersion12_preservesRowsAndAddsReactionColumns() = runTest {
        val path = Files.createTempFile("message-database-v12-", ".db")
        createVersion12Database(path.toString())

        val database = buildMessageDatabase(path.toString())
        try {
            val privateMessage = database.messageDao().getMessageByMessageId("private-v12")
            val groupMessage = database.groupMessageDao().getMessageByMessageId("group-v12")
            assertNotNull(privateMessage)
            assertNull(database.messageDao().getMessageByMessageId("private-v12", "acct:new:alice"))
            assertNull(database.groupMessageDao().getMessageByMessageId("group-v12", "acct:new:alice"))
            assertTrue(database.socketOutboundQueueDao().forOwner("acct:new:alice").isEmpty())
            assertNotNull(groupMessage)
            assertEquals("private content", privateMessage.content)
            assertEquals("group content", groupMessage.content)
            assertNull(privateMessage.reactionsJson)
            assertNull(privateMessage.peerBinding)
            assertNull(groupMessage.reactionsJson)
            assertEquals("queue-v12", database.socketOutboundQueueDao().getAll().single().queueId)
            assertEquals("crash-v12", database.crashLogDao().getOldestPending(1).single().eventId)
            assertNull(database.conversationHistoryDao().read("alice", "private:bob"))
        } finally {
            database.close()
            deleteDatabaseFiles(path)
        }
    }

    @Test
    fun offlineHistoryReopensWithOnlyCiphertextForTheSameAccountAndConversation() = runTest {
        val path = Files.createTempFile("conversation-history-", ".db")
        val encrypted = Row("1", "alice", "1", "ciphertext", "wrapped", false, null)
        val publicRoom = encrypted.copy(id = "2", body = "public message", plaintext = true)
        try {
            val original = buildMessageDatabase(path.toString())
            try {
                RoomConversationHistoryCache(original.conversationHistoryDao())
                    .write("alice", "group:1", Page(listOf(encrypted, publicRoom), "cursor"))
            } finally {
                original.close()
            }
            val reopened = buildMessageDatabase(path.toString())
            try {
                val cache = RoomConversationHistoryCache(reopened.conversationHistoryDao())
                assertEquals(Page(listOf(encrypted), "cursor"), cache.read("alice", "group:1"))
                assertNull(cache.read("bob", "group:1"))
                assertNull(cache.read("alice", "group:2"))
            } finally {
                reopened.close()
            }
        } finally {
            deleteDatabaseFiles(path)
        }
    }

    @Test
    fun privateMessages_preservePagingUpsertAndDomainMapping() = runTest {
        withDatabase { database ->
            val dao = database.messageDao()
            dao.insertMessage(privateMessage(messageId = "private-1", content = "original", timestamp = "1"))
            dao.insertMessage(privateMessage(messageId = "private-2", content = "newest", timestamp = "2"))

            dao.upsertMessagesByMessageId(
                listOf(
                    privateMessage(
                        messageId = "private-1",
                        content = "updated",
                        timestamp = "3",
                        isSeen = true,
                        reactionsJson = "{\"👍\":[\"alice\"]}",
                    )
                )
            )

            assertEquals(2, dao.getMessageCountByChatId("chat-a"))
            val firstPage = dao.getMessagesByChatId("chat-a", limit = 1, offset = 0)
            val secondPage = dao.getMessagesByChatId("chat-a", limit = 1, offset = 1)
            assertEquals("private-1", firstPage.single().messageId)
            assertEquals("private-2", secondPage.single().messageId)

            val mapped = firstPage.single().toDomainEntity().toLocalEntity()
            assertEquals(firstPage.single(), mapped)
            assertEquals("updated", mapped.content)
            assertEquals(true, mapped.isSeen)
        }
    }

    @Test
    fun groupMessages_preservePagingUpsertAndDomainMapping() = runTest {
        withDatabase { database ->
            val dao = database.groupMessageDao()
            dao.insertMessage(groupMessage(messageId = "group-1", content = "original", timestamp = "1"))
            dao.insertMessage(groupMessage(messageId = "group-2", content = "newest", timestamp = "2"))

            dao.upsertMessagesByMessageId(
                listOf(groupMessage(messageId = "group-1", content = "updated", timestamp = "3", isSeen = true))
            )

            assertEquals(2, dao.getMessageCountByGroupId(7))
            val firstPage = dao.getMessagesByGroupId(7, limit = 1, offset = 0)
            val secondPage = dao.getMessagesByGroupId(7, limit = 1, offset = 1)
            assertEquals("group-1", firstPage.single().messageId)
            assertEquals("group-2", secondPage.single().messageId)
            assertEquals(firstPage.single(), firstPage.single().toDomainEntity().toLocalEntity())
        }
    }

    @Test
    fun socketOutboundQueue_preservesOrderingDedupeRetryAndClear() = runTest {
        withDatabase { database ->
            val store = RoomSocketOutboundQueueStore(database.socketOutboundQueueDao())
            assertEquals(true, store.insert(queueRecord("queue-2", "dedupe-2", nextAttemptAtMs = 20, createdAtMs = 1)))
            assertEquals(true, store.insert(queueRecord("queue-1", "dedupe-1", nextAttemptAtMs = 10, createdAtMs = 2)))
            assertFalse(store.insert(queueRecord("queue-3", "dedupe-1", nextAttemptAtMs = 5, createdAtMs = 3)))
            assertEquals(listOf("queue-1", "queue-2"), store.getAll().map { it.queueId })

            store.updateRetryState("queue-1", attempts = 3, nextAttemptAtMs = 30)
            assertEquals(3, store.getAll().first { it.queueId == "queue-1" }.attempts)
            store.deleteByQueueId("queue-2")
            assertEquals(listOf("queue-1"), store.getAll().map { it.queueId })
            store.clearAll()
            assertEquals(emptyList(), store.getAll())
        }
    }

    @Test
    fun crashLogQueue_preservesUniquenessOrderingFailureAndDeletion() = runTest {
        withDatabase { database ->
            val dao = database.crashLogDao()
            assertEquals(1L, dao.insert(crashLog(eventId = "event-2", createdAt = 20)))
            assertEquals(2L, dao.insert(crashLog(eventId = "event-1", createdAt = 10)))
            assertEquals(-1L, dao.insert(crashLog(eventId = "event-1", createdAt = 30)))

            val pending = dao.getOldestPending(limit = 2)
            assertEquals(listOf("event-1", "event-2"), pending.map { it.eventId })
            dao.markFailed(listOf(pending.first().id), "offline")
            val failed = dao.getOldestPending(limit = 1).single()
            assertEquals(1, failed.sendAttempts)
            assertEquals("offline", failed.lastError)
            dao.deleteByIds(listOf(failed.id))
            assertEquals("event-2", dao.getOldestPending(limit = 1).single().eventId)
        }
    }

    @Test
    fun privateMessageNullableIds_keepLegacyInsertBehavior() = runTest {
        withDatabase { database ->
            val dao = database.messageDao()
            dao.insertMessage(privateMessage(messageId = null, content = "first", timestamp = "1"))
            dao.insertMessage(privateMessage(messageId = null, content = "second", timestamp = "2"))
            assertEquals(2, dao.getMessageCountByChatId("chat-a"))
            assertNotNull(dao.getMessagesByChatId("chat-a", 1, 0).single())
            assertNull(dao.getMessageByMessageId("missing"))
        }
    }

    private suspend fun withDatabase(block: suspend (MessageDatabase) -> Unit) {
        val path = Files.createTempFile("message-database-", ".db")
        val database = buildMessageDatabase(path.toString())
        try {
            block(database)
        } finally {
            database.close()
            deleteDatabaseFiles(path)
        }
    }

    private fun createVersion12Database(databasePath: String) {
        BundledSQLiteDriver().open(databasePath).use { connection ->
            VERSION_12_SCHEMA.forEach(connection::execSQL)
            connection.execSQL(
                """
                INSERT INTO messages (
                    messageId, chatId, senderOrReceiver, content, timestamp, messageType, isSeen
                ) VALUES ('private-v12', 'chat-v12', 'alice', 'private content', '1', 'text', 0)
                """.trimIndent()
            )
            connection.execSQL(
                """
                INSERT INTO group_messages (
                    messageId, groupId, sender, content, timestamp, messageType, isSeen
                ) VALUES ('group-v12', 7, 'alice', 'group content', '1', 'text', 0)
                """.trimIndent()
            )
            connection.execSQL(
                """
                INSERT INTO socket_outbound_queue (
                    queueId, event, ownerUsername, payloadType, attempts, nextAttemptAtMs, createdAtMs
                ) VALUES ('queue-v12', 'send_message', 'alice', 'private', 0, 10, 1)
                """.trimIndent()
            )
            connection.execSQL(
                """
                INSERT INTO crash_logs_queue (
                    eventId, appVersion, appVersionCode, threadName, exceptionType, stackTrace,
                    occurredAtEpochMillis, createdAtEpochMillis, deviceModel, deviceManufacturer,
                    osVersion, sdkInt, buildType, sendAttempts
                ) VALUES (
                    'crash-v12', '1', 1, 'main', 'TestException', 'stack',
                    1, 1, 'desktop', 'test', 'test', 0, 'test', 0
                )
                """.trimIndent()
            )
            connection.execSQL("PRAGMA user_version = 12")
        }
    }

    private fun deleteDatabaseFiles(path: java.nio.file.Path) {
        Files.deleteIfExists(path)
        Files.deleteIfExists(path.resolveSibling("${path.fileName}-shm"))
        Files.deleteIfExists(path.resolveSibling("${path.fileName}-wal"))
    }

    private fun privateMessage(
        messageId: String?,
        content: String,
        timestamp: String,
        isSeen: Boolean = false,
        reactionsJson: String? = null,
    ) = MessageLocalEntity(
        messageId = messageId,
        chatId = "chat-a",
        senderOrReceiver = "alice",
        content = content,
        timestamp = timestamp,
        isSeen = isSeen,
        reactionsJson = reactionsJson,
    )

    private fun groupMessage(
        messageId: String,
        content: String,
        timestamp: String,
        isSeen: Boolean = false,
    ) = GroupMessageLocalEntity(
        messageId = messageId,
        groupId = 7,
        sender = "alice",
        content = content,
        timestamp = timestamp,
        isSeen = isSeen,
    )

    private fun queueRecord(
        queueId: String,
        dedupeKey: String,
        nextAttemptAtMs: Long,
        createdAtMs: Long,
    ) = SocketOutboundQueueRecord(
        queueId = queueId,
        event = "send_message",
        ownerUsername = "alice",
        payloadType = "private",
        payloadBody = "{}",
        dedupeKey = dedupeKey,
        attempts = 0,
        nextAttemptAtMs = nextAttemptAtMs,
        createdAtMs = createdAtMs,
    )

    private fun crashLog(eventId: String, createdAt: Long) = CrashLogEntity(
        eventId = eventId,
        appVersion = "1",
        appVersionCode = 1,
        threadName = "main",
        exceptionType = "TestException",
        exceptionMessage = null,
        stackTrace = "stack",
        occurredAtEpochMillis = createdAt,
        createdAtEpochMillis = createdAt,
        deviceModel = "desktop",
        deviceManufacturer = "test",
        osVersion = "test",
        sdkInt = 0,
        buildType = "test",
        username = null,
    )

    private companion object {
        val VERSION_12_SCHEMA = listOf(
            """
            CREATE TABLE messages (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                messageId TEXT,
                chatId TEXT NOT NULL,
                senderOrReceiver TEXT NOT NULL,
                content TEXT NOT NULL,
                timestamp TEXT NOT NULL,
                messageType TEXT NOT NULL,
                attachmentType TEXT,
                attachmentUrl TEXT,
                attachmentMimeType TEXT,
                attachmentFileName TEXT,
                attachmentSizeBytes INTEGER,
                isSeen INTEGER NOT NULL,
                replyToMessageId TEXT,
                replyToSender TEXT,
                replyPreview TEXT
            )
            """.trimIndent(),
            "CREATE UNIQUE INDEX index_messages_messageId ON messages (messageId)",
            "CREATE INDEX index_messages_chatId ON messages (chatId)",
            "CREATE INDEX index_messages_chatId_timestamp_id ON messages (chatId, timestamp, id)",
            """
            CREATE TABLE group_messages (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                messageId TEXT NOT NULL,
                groupId INTEGER NOT NULL,
                sender TEXT NOT NULL,
                content TEXT NOT NULL,
                timestamp TEXT NOT NULL,
                messageType TEXT NOT NULL,
                attachmentType TEXT,
                attachmentUrl TEXT,
                attachmentMimeType TEXT,
                attachmentFileName TEXT,
                attachmentSizeBytes INTEGER,
                isSeen INTEGER NOT NULL,
                replyToMessageId TEXT,
                replyToSender TEXT,
                replyPreview TEXT
            )
            """.trimIndent(),
            "CREATE UNIQUE INDEX index_group_messages_messageId ON group_messages (messageId)",
            "CREATE INDEX index_group_messages_groupId ON group_messages (groupId)",
            "CREATE INDEX index_group_messages_groupId_timestamp_id ON group_messages (groupId, timestamp, id)",
            """
            CREATE TABLE crash_logs_queue (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                eventId TEXT NOT NULL,
                appVersion TEXT NOT NULL,
                appVersionCode INTEGER NOT NULL,
                threadName TEXT NOT NULL,
                exceptionType TEXT NOT NULL,
                exceptionMessage TEXT,
                stackTrace TEXT NOT NULL,
                occurredAtEpochMillis INTEGER NOT NULL,
                createdAtEpochMillis INTEGER NOT NULL,
                deviceModel TEXT NOT NULL,
                deviceManufacturer TEXT NOT NULL,
                osVersion TEXT NOT NULL,
                sdkInt INTEGER NOT NULL,
                buildType TEXT NOT NULL,
                username TEXT,
                sendAttempts INTEGER NOT NULL,
                lastError TEXT
            )
            """.trimIndent(),
            "CREATE UNIQUE INDEX index_crash_logs_queue_eventId ON crash_logs_queue (eventId)",
            "CREATE INDEX index_crash_logs_queue_createdAtEpochMillis ON crash_logs_queue (createdAtEpochMillis)",
            """
            CREATE TABLE socket_outbound_queue (
                queueId TEXT NOT NULL,
                event TEXT NOT NULL,
                ownerUsername TEXT NOT NULL,
                payloadType TEXT NOT NULL,
                payloadBody TEXT,
                dedupeKey TEXT,
                attempts INTEGER NOT NULL,
                nextAttemptAtMs INTEGER NOT NULL,
                createdAtMs INTEGER NOT NULL,
                PRIMARY KEY(queueId)
            )
            """.trimIndent(),
            "CREATE INDEX index_socket_outbound_queue_nextAttemptAtMs ON socket_outbound_queue (nextAttemptAtMs)",
            "CREATE UNIQUE INDEX index_socket_outbound_queue_dedupeKey ON socket_outbound_queue (dedupeKey)",
        )
    }
}
