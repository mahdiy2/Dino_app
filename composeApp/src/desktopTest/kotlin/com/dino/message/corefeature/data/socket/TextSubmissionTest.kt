package com.dino.message.corefeature.data.socket

import com.dino.message.chatfeature.data.remote.ChatApiService
import com.dino.message.chatfeature.domain.model.ReceiverPublicKey
import com.dino.message.corefeature.data.crypto.*
import com.dino.message.corefeature.data.db.buildMessageDatabase
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.session.AuthSessionStore
import com.dino.message.groupfeature.domain.model.*
import com.dino.message.groupfeature.domain.repository.GroupDirectory
import java.lang.reflect.Proxy
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import com.dino.message.corefeature.data.remote.createAppHttpClient
import com.dino.message.corefeature.data.remote.CommonNetworkExceptionClassifier
import com.dino.message.corefeature.data.remote.util.HttpAPIUtil
import com.dino.message.corefeature.domain.logging.AppLogger
import com.dino.message.corefeature.presentation.util.UiEventBus
import com.dino.message.threadfeature.data.remote.ThreadApiServiceImpl
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.post
import com.dino.message.corefeature.data.upload.MediaReplayRequest
import com.dino.message.corefeature.data.upload.MediaReplayAccountChanged
import com.dino.message.chatfeature.data.remote.dto.UploadAttachmentResponse
import com.dino.message.chatfeature.data.remote.dto.MessageAttachment
import kotlinx.serialization.json.*
import kotlin.test.*

class TextSubmissionTest {
    @Test
    fun savedReplyControlsRespectAutomaticWindowAndOperationFormat() {
        val now = 1_800_000_000_000L
        fun reply(time: Long) = SavedReply("v2-$time-12345678-1234-4123-8123-123456789abc", 9, false)
        assertEquals(ReplyStatus.SAVED, reply(now - 86_400_000).status(now))
        assertEquals(ReplyStatus.MANUAL, reply(now - 86_400_001).status(now))
        assertEquals(ReplyStatus.MANUAL, reply(now + 1).status(now))
        assertEquals(ReplyStatus.REJECTED, reply(now).copy(paused = true).status(now))
        for (id in listOf("legacy", "v2-broken", reply(now).operationId + "x")) {
            assertEquals(ReplyStatus.UNCONFIRMED, SavedReply(id, 9, false).status(now))
        }
    }

    private inline fun <reified T> stub(crossinline call: (String) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            call(method.name)
        } as T

    @Test
    fun onlyConfirmedReplayCanCheckpointAcrossLoginChange() = runBlocking {
        var login = Any()
        val session = stub<AuthSessionStore> {
            when (it) {
                "loginIdentity" -> login
                else -> error(it)
            }
        }
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/upload") { exchange ->
            val body = """{"attachment":{"type":"image","url":"https://example.test/a"}}""".encodeToByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            if (exchange.requestHeaders.getFirst("Idempotency-Key") == "confirmed")
                exchange.responseHeaders.add("X-Dino-Media-Replay", "1")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        val http = createAppHttpClient(CIO, "http://127.0.0.1:${server.address.port}/")
        try {
            val util = HttpAPIUtil(session, CommonNetworkExceptionClassifier, stub { Unit }, UiEventBus(),
                appConfig = stub { false })
            val saved = mutableListOf<String>()
            for (id in listOf("unsupported", "confirmed")) {
                val request = MediaReplayRequest(id, { "fixture" }, { true }, saveAttachment = { saved += id })
                suspend fun upload() = kotlinx.coroutines.withContext(request) {
                    util.callAPIWithErrorHandling<MessageAttachment, UploadAttachmentResponse>(
                        callAPI = {
                            http.post("upload") { request.authorize(this) }.also { login = Any() }
                        }, callRefreshTokenAPI = { error("unexpected refresh") })
                }
                if (id == "unsupported") assertFailsWith<kotlinx.coroutines.CancellationException> { upload() }
                else assertFailsWith<MediaReplayAccountChanged> { upload() }
            }
            assertEquals(listOf("confirmed"), saved)
        } finally {
            http.close()
            server.stop(0)
        }
        Unit
    }

    @Test
    fun claimedRotationRecoversOnlyDurableRepliesForOriginalAccount() = runBlocking {
        val dir = Files.createTempDirectory("archive-test")
        val store = com.dino.message.corefeature.data.spref.DesktopEncryptedSecureKeyValueStore(dir.resolve("session"))
        val vault = com.dino.message.corefeature.data.spref.DesktopEncryptedSecureKeyValueStore(dir.resolve("vault"))
        val session = com.dino.message.corefeature.data.spref.SPrefManager(store)
        val http = createAppHttpClient(CIO, "http://127.0.0.1:1/")
        val db = buildMessageDatabase(dir.resolve("messages.db").toString())
        try {
            val crypto = createPlatformMessageCrypto()
            val recovery = com.dino.message.corefeature.presentation.navigation.StoredAccountKeyRecovery(
                session, store, vault, crypto,
                com.dino.message.authfeature.domain.usecase.GetKeyStatusUseCase(stub { error(it) }), http)
            val previous = crypto.generateRsaKeyPair()
            val active = crypto.generateRsaKeyPair()
            suspend fun activate(id: Char, pair: com.dino.message.corefeature.domain.crypto.ExportedRsaKeyPair) {
                session.clearAuthSession()
                val claims = """{"sub":"alice","type":"access","messaging_account":"${id.toString().repeat(64)}"}"""
                val token = "h." + kotlin.io.encoding.Base64.UrlSafe.encode(claims.encodeToByteArray()) + ".s"
                recovery.adoptRegisteredKey("alice", com.dino.message.authfeature.domain.model.AccountKeyRecord(
                    pair.privateKeyBase64, pair.publicKeyBase64), token)
                session.setUsername("alice")
                session.setToken(token)
                session.setUserLogIn(true)
            }
            activate('a', previous)
            val account = checkNotNull(session.messagingAccount())
            val rows = RoomSocketOutboundQueueStore(db.socketOutboundQueueDao())
            val journal = StoryReplyJournal(rows, crypto, recovery::previousDraftKey)
            val now = 1_800_000_000_000L
            val id = journal.begin(session, "alice", 9, "durable fixture", now)
            val legacy = journal.begin(session, "alice", 10, "held fixture")
            val caption = TextSubmission.stage(crypto, session, "alice", "attachment", null, 7,
                "caption fixture", null, null, null, attachment = true)
            val recipient = crypto.generateRsaKeyPair()
            val draft = TextSubmission.stage(crypto, session, "alice", "retained", "bob", null,
                "rotated fixture", null, null, null)
            assertTrue(rows.insert(SocketOutboundQueueRecord("retained", "send_message", account,
                "json_object", draft.toString(), "retained", 0, 0, 1)))
            var lookups = 0
            val chats = stub<ChatApiService> {
                check(it == "getReceiverPublicKey")
                lookups++
                Resource.Success(ReceiverPublicKey(recipient.publicKeyBase64))
            }
            val preparer = TextPreparer(session, crypto, chats, stub { error(it) }, recovery::previousDraftKey)
            val first = assertNotNull(preparer.prepare(draft, rows, "retained"))
            assertTrue(first["sender_public_key"] == JsonPrimitive(previous.publicKeyBase64))
            activate('a', active)
            activate('b', active)
            assertNull(recovery.previousDraftKey(account, previous.publicKeyBase64))
            assertNull(preparer.prepare(draft, rows, "retained"))
            assertNull(preparer.renewAttachment(caption))
            journal.recover(session, now) { _, _, _ -> error("wrong owner") }
            activate('a', active)
            val renewed = assertNotNull(preparer.renewAttachment(caption))
            assertTrue(renewed["sender_public_key"] == JsonPrimitive(active.publicKeyBase64))
            assertEquals(JsonPrimitive("attachment"), renewed["client_message_id"])
            assertEquals(JsonPrimitive(7), renewed["group_id"])
            assertFalse("caption fixture" in renewed.toString())
            assertTrue("caption fixture" in crypto.decryptMessage(
                renewed.getValue(TextSubmission.DRAFT).jsonPrimitive.content,
                renewed.getValue("_local_key").jsonPrimitive.content, crypto.decodePrivateKey(active.privateKeyBase64)))
            val forged = JsonObject(draft + ("to" to JsonPrimitive("other")))
            assertNull(preparer.prepare(forged, rows, "retained"))
            val wire = assertNotNull(preparer.prepare(draft, rows, "retained"))
            assertTrue(wire["sender_public_key"] == JsonPrimitive(active.publicKeyBase64))
            assertTrue(wire.keys.none { it.startsWith("_local_") })
            assertEquals(JsonPrimitive("retained"), wire["client_message_id"])
            assertTrue(crypto.decryptMessage(wire.getValue("sender_encrypted_message").jsonPrimitive.content,
                wire.getValue("sender_encrypted_key").jsonPrimitive.content,
                crypto.decodePrivateKey(active.privateKeyBase64)) == "rotated fixture")
            assertTrue(crypto.decryptMessage(wire.getValue("message").jsonPrimitive.content,
                wire.getValue("encrypted_key").jsonPrimitive.content,
                crypto.decodePrivateKey(recipient.privateKeyBase64)) == "rotated fixture")
            assertTrue(wire == preparer.prepare(draft, rows, "retained"))
            assertEquals(2, lookups)
            val sent = mutableListOf<String>()
            journal.recover(session, now) { story, body, operation ->
                assertEquals(9L, story)
                assertTrue(body == "durable fixture")
                sent.add(operation)
                true
            }
            assertEquals(listOf(id), sent)
            assertEquals(legacy, rows.savedReplies(account).first().single().operationId)
            assertTrue(session.getPrivateKey() == active.privateKeyBase64)
        } finally {
            db.close()
            http.close()
            dir.toFile().deleteRecursively()
        }
        Unit
    }

    @Test
    fun sameNameReadOnlyLoginNeverLoadsAnotherIncarnationsKeys() = runBlocking {
        val dir = Files.createTempDirectory("partitioned-keys")
        val store = com.dino.message.corefeature.data.spref.DesktopEncryptedSecureKeyValueStore(dir.resolve("session"))
        val keys = com.dino.message.corefeature.data.spref.DesktopEncryptedSecureKeyValueStore(dir.resolve("vault"))
        val session = com.dino.message.corefeature.data.spref.SPrefManager(store)
        val http = createAppHttpClient(CIO, "http://127.0.0.1:1/")
        try {
            val recovery = com.dino.message.corefeature.presentation.navigation.StoredAccountKeyRecovery(
                session, store, keys, stub { error(it) },
                com.dino.message.authfeature.domain.usecase.GetKeyStatusUseCase(stub { error(it) }), http)
            fun token(c: Char): String {
                val claims = """{"sub":"alice","type":"access","messaging_account":"${c.toString().repeat(64)}"}"""
                return "h." + kotlin.io.encoding.Base64.UrlSafe.encode(claims.encodeToByteArray()) + ".s"
            }
            suspend fun register(c: Char) {
                recovery.adoptRegisteredKey("alice", com.dino.message.authfeature.domain.model.AccountKeyRecord(
                    "private-$c", "public-$c"), token(c))
                session.clearAuthSession()
            }
            register('a')
            recovery.openReadOnlySession("alice", token('b'))
            assertTrue(session.getPrivateKey().isNullOrEmpty())
            register('b')
            for (c in listOf('a', 'b', 'a')) {
                recovery.openReadOnlySession("alice", token(c))
                assertEquals("private-$c", session.getPrivateKey())
                assertEquals("public-$c", session.getPublicKey())
                assertFalse(session.canSendEncryptedMessages())
            }
            session.setUsername("alice")
            session.setToken(token('a'))
            session.setUserLogIn(true)
            session.setEncryptedMessagingEnabled(true)
            assertTrue(session.canSendEncryptedMessages())
            val login = session.loginIdentity()
            session.setToken(token('b'))
            assertNull(session.getPrivateKey())
            assertNull(session.getPublicKey())
            assertFalse(session.canSendEncryptedMessages())
            assertFailsWith<IllegalStateException> {
                session.saveOwnedKeyPair(login, "acct:${"b".repeat(64)}:alice", "stale", "stale")
            }
            session.clearAuthSession()
            recovery.openReadOnlySession("alice", "opaque")
            assertTrue(session.getPrivateKey().isNullOrEmpty())
        } finally {
            http.close()
            dir.toFile().deleteRecursively()
        }
        Unit
    }

    @Test
    fun interruptedLegacyRotationIsVerifiedBeforeCopyingToClaimedVault() = runBlocking {
        val dir = Files.createTempDirectory("rotation-recovery")
        val store = com.dino.message.corefeature.data.spref.DesktopEncryptedSecureKeyValueStore(dir.resolve("session"))
        val vault = com.dino.message.corefeature.data.spref.DesktopEncryptedSecureKeyValueStore(dir.resolve("keys"))
        val session = com.dino.message.corefeature.data.spref.SPrefManager(store)
        val http = createAppHttpClient(CIO, "http://127.0.0.1:1/")
        try {
            val crypto = createPlatformMessageCrypto()
            val pair = crypto.generateRsaKeyPair()
            val record = com.dino.message.authfeature.domain.model.AccountKeyRecord(pair.privateKeyBase64, pair.publicKeyBase64)
            val slot = "account_key:rotation:alice"
            store.putStringsDurably(mapOf(slot to Json.encodeToString(record)))
            var server = crypto.generateRsaKeyPair().publicKeyBase64
            val recovery = com.dino.message.corefeature.presentation.navigation.StoredAccountKeyRecovery(
                session, store, vault, crypto, com.dino.message.authfeature.domain.usecase.GetKeyStatusUseCase(stub {
                    check(it == "getKeyStatus")
                    Resource.Success(com.dino.message.authfeature.domain.model.KeyStatusUser(true, server, "alice"))
                }), http)
            val id = "a".repeat(64)
            val claims = """{"sub":"alice","type":"access","messaging_account":"$id"}"""
            val token = "h." + kotlin.io.encoding.Base64.UrlSafe.encode(claims.encodeToByteArray()) + ".s"
            assertEquals(server, recovery.checkForSignIn("alice", token))
            assertNull(vault.getString("account_key:acct:$id:alice"))
            server = pair.publicKeyBase64
            assertNull(recovery.checkForSignIn("alice", token))
            assertTrue(session.getPrivateKey() == pair.privateKeyBase64)
            assertTrue(store.getString(slot) != null)
            session.clearAuthSession()
            recovery.openReadOnlySession("alice", token)
            assertTrue(session.getPrivateKey() == pair.privateKeyBase64)
            session.setUsername("alice")
            session.setToken(token)
            session.setUserLogIn(true)
            assertFalse(session.canSendEncryptedMessages())
            recovery.verifyForRecovery()
            assertTrue(session.canSendEncryptedMessages())
        } finally {
            http.close()
            dir.toFile().deleteRecursively()
        }
        Unit
    }

    @Test
    fun connectedRecoveryWaitsForKeysAndRequiresMatchingHttpAck() = runBlocking {
        val codec = KmpBase64Codec()
        val crypto = DefaultMessageCrypto(codec, KmpRsaCrypto(codec), KmpAesGcmCrypto())
        val pair = crypto.generateRsaKeyPair()
        val account = "acct:${"a".repeat(64)}:alice"
        val now = 1_800_000_000_000L
        var ready = true
        var identity = Any()
        val session = stub<AuthSessionStore> {
            when (it) {
                "loginIdentity" -> identity
                "getUsername" -> "alice"
                "messagingAccount" -> account
                "getPublicKey" -> pair.publicKeyBase64.takeIf { ready }
                "getPrivateKey" -> pair.privateKeyBase64.takeIf { ready }
                "canSendEncryptedMessages" -> ready
                "getToken" -> "fixture"
                else -> error(it)
            }
        }
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        val requests = java.util.concurrent.CopyOnWriteArrayList<String>()
        server.createContext("/api/story/reply/v2") { exchange ->
            val request = Json.parseToJsonElement(exchange.requestBody.bufferedReader().readText()).jsonObject
            val id = request.getValue("client_message_id").jsonPrimitive.content
            requests += id
            val echo = if (requests.size == 1) "unrelated" else id
            val body = """{"story_id":9,"recipient":"bob","message":"sent","client_message_id":"$echo","message_id":"mid"}""".encodeToByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        val dir = Files.createTempDirectory("story-http")
        val db = buildMessageDatabase(dir.resolve("messages.db").toString())
        val http = createAppHttpClient(CIO, "http://127.0.0.1:${server.address.port}/")
        try {
            val store = RoomSocketOutboundQueueStore(db.socketOutboundQueueDao())
            val journal = StoryReplyJournal(store, crypto)
            val operation = journal.begin(session, "alice", 9, "test reply", now)
            val logger = stub<AppLogger> { Unit }
            val util = HttpAPIUtil(session, CommonNetworkExceptionClassifier, logger, UiEventBus(),
                appConfig = stub { false })
            val api = ThreadApiServiceImpl(http, session, util, stub { Unit }, stub { "" },
                appClock = stub { now }, appLogger = logger, base64Codec = codec, storyReplies = journal)
            ready = false
            assertFalse(api.recoverSavedReplies())
            val job = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                api.onStoryReplyCapability(account, true) { true }
            }
            try {
                assertIs<Resource.Error<*>>(api.replyToStory(9, "unavailable") { fail("Unexpected handoff") })
                assertTrue(requests.isEmpty())
                ready = true
                withTimeout(15_000) { store.savedReplies(account).first { it.isEmpty() } }
                assertEquals(listOf(operation, operation), requests.toList())
                var saved = false
                val result = api.replyToStory(9, "next reply") {
                    assertEquals(2, requests.size)
                    saved = true
                }
                assertTrue(saved)
                assertIs<Resource.Success<*>>(result)
                assertEquals(3, requests.size)
                val stale = api.replyToStory(9, "retained") { identity = Any() }
                assertIs<Resource.Error<*>>(stale)
                job.cancelAndJoin()
                assertEquals(3, requests.size)
                val retained = store.savedReplies(account).first().single()
                assertTrue(journal.isDurable(retained.operationId))
                assertTrue(journal.cancel(account, retained.operationId))
                journal.begin(session, "alice", 9, "background", now)
                journal.begin(session, "alice", 9, "legacy")
                journal.begin(session, "alice", 9, "expired", now - 86_400_001)
                assertTrue(api.recoverSavedReplies())
                assertEquals(4, requests.size)
                assertEquals(2, store.savedReplies(account).first().size)
                assertTrue(api.recoverSavedReplies())
                assertEquals(4, requests.size)
                assertEquals(2, store.savedReplies(account).first().size)
            } finally {
                job.cancelAndJoin()
            }
        } finally {
            http.close()
            db.close()
            server.stop(0)
            dir.toFile().deleteRecursively()
        }
        Unit
    }

    @Test
    fun cancelledReadReleasesClaimAndMalformedIdsStaySealed() = runBlocking {
        val dir = Files.createTempDirectory("reply-cancel")
        val db = buildMessageDatabase(dir.resolve("messages.db").toString())
        try {
            val store = RoomSocketOutboundQueueStore(db.socketOutboundQueueDao())
            val account = "acct:${"a".repeat(64)}:alice"
            val now = 1_800_000_000_000L
            val crypto = createPlatformMessageCrypto()
            val pair = crypto.generateRsaKeyPair()
            val session = stub<AuthSessionStore> {
                when (it) {
                    "loginIdentity" -> pair
                    "getUsername" -> "alice"
                    "messagingAccount" -> account
                    "getPublicKey" -> pair.publicKeyBase64
                    "getPrivateKey" -> pair.privateKeyBase64
                    "canSendEncryptedMessages" -> true
                    else -> error(it)
                }
            }
            var cancelRead = true
            val journal = StoryReplyJournal(object : StoryReplyStore by store {
                override suspend fun findReply(account: String, key: String?, id: String, manual: Boolean): PendingStoryReply? {
                    val row = store.findReply(account, key, id, manual)
                    if (cancelRead) kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]!!.cancel()
                    return row
                }
            }, crypto)
            val operation = journal.begin(session, "alice", 9, "fixture", now)
            val sealed = store.unfinished(account, 9, pair.publicKeyBase64).single()
            repeat(55) {
                val malformed = "v2-${now - 1}-00000000-0000-0000-0000-${it.toString().padStart(12, '0')}"
                store.remember(account, 10, pair.publicKeyBase64, sealed.copy(operationId = malformed))
                assertNull(journal.attempt(session, account, malformed, true) { _, _, _ -> true })
            }
            assertTrue(journal.pendingRecovery(account, now))
            var sent = false
            val attempt = launch {
                journal.attempt(session, account, operation, false) { _, _, _ -> sent = true }
            }
            attempt.join()
            assertTrue(attempt.isCancelled)
            assertFalse(sent)
            cancelRead = false
            assertEquals(operation, journal.attempt(session, account, operation, true) { _, _, id -> id })
            assertTrue(journal.cancel(account, operation))
            assertFalse(journal.pendingRecovery(account, now))
            assertEquals(55, store.unfinished(account, 10, pair.publicKeyBase64).size)
        } finally {
            db.close()
            dir.toFile().deleteRecursively()
        }
        Unit
    }

    @Test
    fun recoverEncryptedDraftAndRevalidateGroupMembership() = runBlocking {
        val codec = KmpBase64Codec()
        val crypto = DefaultMessageCrypto(codec, KmpRsaCrypto(codec), KmpAesGcmCrypto())
        val alice = crypto.generateRsaKeyPair()
        val bob = crypto.generateRsaKeyPair()
        var owner = "alice"
        var storyAccount: String? = null
        var publicKey = alice.publicKeyBase64
        var privateKey: String? = alice.privateKeyBase64
        val session = stub<AuthSessionStore> {
            when (it) {
                "loginIdentity" -> alice
                "getUsername" -> owner
                "messagingAccount" -> storyAccount ?: owner
                "getPublicKey" -> publicKey
                "getPrivateKey" -> privateKey
                "canSendEncryptedMessages" -> true
                else -> error(it)
            }
        }
        var available = false
        var recipient = bob
        var calls = 0
        val chats = stub<ChatApiService> {
            check(it == "getReceiverPublicKey")
            calls++
            if (available) Resource.Success(ReceiverPublicKey(recipient.publicKeyBase64))
            else Resource.Loading<ReceiverPublicKey>()
        }
        var isPublic = false
        val groups = stub<GroupDirectory> {
            check(it == "getGroupDetail")
            Resource.Success(Group(9, "test", GroupCreator(1, "alice", "Alice"), memberCount = 2, isPublicRoom = isPublic,
                members = listOf(GroupMember(1, "alice", "Alice", publicKey = alice.publicKeyBase64),
                    GroupMember(2, "bob", "Bob", publicKey = bob.publicKeyBase64.takeIf { available }))))
        }
        val preparer = TextPreparer(session, crypto, chats, groups)
        suspend fun stage(group: Boolean) = TextSubmission.stage(crypto, session, "alice",
            if (group) "g" else "p", if (group) null else "bob", if (group) 9 else null,
            "private draft", "parent", "bob", "reply preview")
        privateKey = null
        assertFails { stage(false) }
        privateKey = alice.privateKeyBase64
        val path = Files.createTempDirectory("draft-test").resolve("messages.db")
        suspend fun reopen(block: suspend (RoomSocketOutboundQueueStore) -> Unit) {
            val db = buildMessageDatabase(path.toString())
            try { block(RoomSocketOutboundQueueStore(db.socketOutboundQueueDao())) } finally { db.close() }
        }
        fun JsonObject.field(key: String) = getValue(key).jsonPrimitive.content
        try {
            val originalReply = "reply after interruption"
            val now = 1_800_000_000_000L
            val claimed = "acct:${"a".repeat(64)}:alice"
            val replacement = "acct:${"b".repeat(64)}:alice"
            storyAccount = claimed
            var automatic = ""
            reopen { store ->
                val journal = StoryReplyJournal(store, crypto)
                automatic = journal.begin(session, owner, 51, originalReply, now)
                journal.begin(session, owner, 52, originalReply, now - 86_400_001)
                journal.begin(session, owner, 53, originalReply)
            }
            reopen { store ->
                val journal = StoryReplyJournal(store, crypto)
                val sent = mutableListOf<String>()
                storyAccount = replacement
                journal.recover(session, now) { _, _, _ -> error("wrong owner") }
                assertFailsWith<IllegalStateException> {
                    journal.begin(session, owner, 51, originalReply, now, expectedPartition = claimed)
                }
                assertTrue(store.unfinished(replacement, 51, publicKey).isEmpty())
                storyAccount = claimed
                privateKey = null
                journal.recover(session, now) { _, _, _ -> error("no private key") }
                privateKey = alice.privateKeyBase64
                publicKey = bob.publicKeyBase64
                journal.recover(session, now) { _, _, _ -> error("rotated key") }
                publicKey = alice.publicKeyBase64
                journal.recover(session, now) { story, text, id ->
                    assertEquals(51L, story)
                    assertEquals(originalReply, text)
                    sent.add(id)
                    false
                }
                journal.recover(session, now) { _, _, id ->
                    sent.add(id)
                    true
                }
                journal.recover(session, now) { _, _, _ -> error("already accepted") }
                assertEquals(listOf(automatic, automatic), sent)
                val held = journal.begin(session, owner, 54, originalReply, now)
                journal.attempt(session, claimed, held, manual = true) { _, _, id ->
                    assertFalse(journal.cancel(claimed, id))
                    journal.recover(session, now) { _, _, _ -> error("concurrent recovery") }
                    journal.pause(claimed, id)
                }
            }
            reopen { store ->
                val journal = StoryReplyJournal(store, crypto)
                val held = store.unfinished(claimed, 54, publicKey).single().operationId
                var replayed = false
                journal.recover(session, now) { _, _, _ -> replayed = true; true }
                assertFalse(replayed)
                assertEquals(originalReply, journal.attempt(session, claimed, held, true) { _, body, _ -> body })
                assertTrue(journal.cancel(claimed, held))
                assertNull(store.findReply(claimed, publicKey, held, true))
                assertTrue(store.unfinished(claimed, 51, publicKey).isEmpty())
                assertEquals(1, store.unfinished(claimed, 52, publicKey).size)
                assertEquals(1, store.unfinished(claimed, 53, publicKey).size)
            }
            reopen { store ->
                val journal = StoryReplyJournal(store, crypto)
                val sealed = store.unfinished(claimed, 52, publicKey).single()
                val ids = (1..45).map { index ->
                    val id = "v2-$now-00000000-0000-4000-8000-${index.toString().padStart(12, '0')}"
                    store.remember(claimed, 100L + index, publicKey, sealed.copy(operationId = id))
                    id
                }
                var after = ""
                val visible = mutableListOf<String>()
                do {
                    val page = journal.saved(claimed, after).first()
                    assertTrue(page.size <= 21)
                    visible += page.take(20).map { it.operationId }
                    after = visible.last()
                } while (page.size > 20)
                assertEquals(ids, visible.filter { it in ids })
                val attempted = mutableListOf<String>()
                journal.recover(session, now) { _, _, id ->
                    attempted += id
                    if (id == ids.first()) assertTrue(journal.cancel(claimed, ids[1]))
                    id != ids.first()
                }
                assertEquals(ids - ids[1], attempted)
                assertEquals(listOf(ids.first()), journal.saved(claimed, "").first().map { it.operationId }.filter { it in ids })
            }
            storyAccount = null
            var firstId = ""
            reopen { store ->
                val journal = StoryReplyJournal(store, crypto)
                firstId = journal.begin(session, owner, 42, originalReply)
                assertFalse(originalReply in store.unfinished(owner, 42, publicKey).single().toString())
                assertTrue(store.unfinished("eve", 42, publicKey).isEmpty())
                assertTrue(store.unfinished(owner, 42, bob.publicKeyBase64).isEmpty())
            }
            reopen { store ->
                val journal = StoryReplyJournal(store, crypto)
                assertEquals(firstId, journal.begin(session, owner, 42, originalReply))
                assertNotEquals(firstId, journal.begin(session, owner, 42, "edited"))
                journal.accepted("eve", firstId)
                assertEquals(firstId, journal.begin(session, owner, 42, originalReply))
                journal.accepted(owner, firstId)
                assertNotEquals(firstId, journal.begin(session, owner, 42, originalReply))
            }
            reopen { store ->
                for (group in listOf(false, true)) {
                    val draft = stage(group)
                    val id = draft.field("client_message_id")
                    assertFalse("private draft" in draft.toString() || "reply preview" in draft.toString())
                    assertTrue(store.insert(SocketOutboundQueueRecord(id,
                        if (group) "send_group_message" else "send_message", "alice", "json_object",
                        draft.toString(), id, 0, 0, 1)))
                    assertNull(preparer.prepare(draft, store, id))
                }
            }
            available = true
            val sender = crypto.decodePrivateKey(alice.privateKeyBase64)
            val receiver = crypto.decodePrivateKey(bob.privateKeyBase64)
            var original: JsonObject? = null
            reopen { store ->
                for (row in store.getAll()) {
                    val draft = Json.parseToJsonElement(row.payloadBody!!).jsonObject
                    owner = "eve"
                    assertNull(preparer.prepare(draft, store, row.queueId))
                    owner = "alice"
                    publicKey = bob.publicKeyBase64
                    assertNull(preparer.prepare(draft, store, row.queueId))
                    publicKey = alice.publicKeyBase64
                    val wire = assertNotNull(preparer.prepare(draft, store, row.queueId))
                    assertTrue(wire.keys.none { it.startsWith("_local_") })
                    val keys = wire["encrypted_keys"] as? JsonObject
                    if (keys != null) {
                        val comparison = wire.getValue("member_public_keys").jsonObject
                        assertEquals(keys.keys, comparison.keys)
                        assertEquals(bob.publicKeyBase64, comparison.field("bob"))
                    }
                    val peerKey = keys?.field("bob") ?: wire.field("encrypted_key")
                    assertEquals("private draft", crypto.decryptMessage(wire.field("message"), peerKey, receiver))
                    assertEquals("reply preview", crypto.decryptMessage(wire.field("encrypted_reply_preview"),
                        if (keys == null) wire.field("encrypted_reply_key") else peerKey, receiver))
                    if (keys == null) {
                        original = wire
                        assertEquals("private draft", crypto.decryptMessage(wire.field("sender_encrypted_message"),
                            wire.field("sender_encrypted_key"), sender))
                    } else {
                        assertEquals("private draft", crypto.decryptMessage(wire.field("message"), keys.field("alice"), sender))
                    }
                }
            }
            available = false
            reopen { store ->
                val saved = Json.parseToJsonElement(store.loadDraft("alice", "p")!!).jsonObject
                assertEquals(assertNotNull(original), preparer.prepare(saved, store, "p"))
                assertEquals(2, calls)
                assertNull(store.loadDraft("eve", "p"))
                val post = TextSubmission.stage(crypto, session, "alice", "post", null, 9,
                    "shared post", null, null, null, publicRoom = true, messageType = "post")
                assertFalse(post.toString().contains("shared post"))
                assertTrue(store.insert(SocketOutboundQueueRecord("post", "send_group_message", "alice",
                    "json_object", post.toString(), "post", 0, 0, 2)))
                assertNull(preparer.prepare(post, store, "post"))
                isPublic = true
                val publicWire = assertNotNull(preparer.prepare(post, store, "post"))
                assertEquals("shared post", publicWire.field("message"))
                assertEquals("post", publicWire.field("type"))
                assertTrue(publicWire.keys.none { it.startsWith("_local_") })
                assertNull(preparer.prepare(Json.parseToJsonElement(store.loadDraft("alice", "g")!!).jsonObject, store, "g"))
                assertFalse(store.invalidateWire("eve", "p"))
                assertTrue(store.invalidateWire("alice", "p"))
                assertNull(preparer.prepare(saved, store, "p"))
                available = true
                recipient = crypto.generateRsaKeyPair()
                val refreshed = assertNotNull(preparer.prepare(saved, store, "p"))
                assertEquals("p", refreshed.field("client_message_id"))
                assertEquals(recipient.publicKeyBase64, refreshed.field("recipient_public_key"))
                assertEquals("private draft", crypto.decryptMessage(refreshed.field("message"),
                    refreshed.field("encrypted_key"), crypto.decodePrivateKey(recipient.privateKeyBase64)))
                store.resolve("alice", "p", true)
                assertNull(preparer.prepare(saved, store, "p"))
            }
        } finally {
            path.parent.toFile().deleteRecursively()
        }
    }
}
