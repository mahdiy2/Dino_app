package com.dino.message.corefeature.data.upload

import com.dino.message.chatfeature.domain.model.MessageAttachment
import com.dino.message.chatfeature.data.remote.dto.MessageAttachment as UploadedAttachmentDto
import com.dino.message.corefeature.data.spref.SPrefManager
import com.dino.message.corefeature.data.spref.SecureKeyValueStore
import com.dino.message.corefeature.domain.model.asStringResourceContent
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.upload.MediaFileHandle
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.domain.upload.UploadInputProvider
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import com.dino.message.threadfeature.domain.model.StoryUploadResult
import java.io.File
import java.util.Base64
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlinx.io.readString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AndroidMediaOutboxTest {
    private val wrappingKey = javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private var available = true

    @get:Rule val folder = TemporaryFolder()

    @Test
    fun confirmedUploadAfterLogoutStaysWithOriginalRowUntilReturn() = runTest {
        val db = MemoryDao()
        val session = authenticatedSession()
        fun login(id: Char) {
            session.clearAuthSession()
            session.setUsername("alice")
            val claims = """{"sub":"alice","messaging_account":"${id.toString().repeat(64)}"}"""
            session.setToken("h." + Base64.getUrlEncoder().withoutPadding().encodeToString(claims.encodeToByteArray()) + ".s")
            session.setUserLogIn(true)
        }
        login('a')
        val owner = session.messagingAccount()
        var uploads = 0
        var handoffs = 0
        val executor = MediaSubmissionExecutor { _, _ ->
            uploads++
            val request = checkNotNull(currentMediaReplayRequest())
            assertFalse(request.canCheckpoint(OPERATION))
            request.authorize(io.ktor.client.request.HttpRequestBuilder())
            assertTrue(request.canCheckpoint(OPERATION))
            assertFalse(request.canCheckpoint(SECOND_OPERATION))
            login('b')
            request.checkpoint(UploadedAttachmentDto("image", "https://example.test/first"))
            request.checkpoint(UploadedAttachmentDto("image", "https://example.test/second"))
            throw MediaReplayAccountChanged()
        }
        val transport = UploadedAttachmentTransport { _, partition, _, payload, _ ->
            assertEquals(owner, partition)
            assertTrue("example.test/first" in payload)
            handoffs++
            true
        }
        val box = outbox(db, session, TestWork(), this, executor, transport) { true }
        val observer = launch {
            box.submit(MediaSubmissionCommand.PrivateAttachment("bob", """{"to":"bob"}"""),
                listOf(source()), MessageAttachment.serializer(), operationId = OPERATION).collect {}
        }
        advanceUntilIdle()
        observer.cancelAndJoin()
        assertEquals(MediaWorkOutcome.Complete, box.process(OPERATION, 0))
        assertEquals("pending", db.get(OPERATION)?.state)
        assertNotNull(db.get(OPERATION)?.result)
        assertEquals(MediaWorkOutcome.Complete, box.process(OPERATION, 1))
        assertEquals(0, handoffs)
        login('a')
        val restarted = outbox(db, session, TestWork(), this, executor, transport) { true }
        assertEquals(MediaWorkOutcome.Complete, restarted.process(OPERATION, 2))
        assertEquals(1, handoffs)
        assertEquals(1, uploads)
        assertEquals("complete", db.get(OPERATION)?.state)
    }

    @Test
    fun offlineSubmissionSurvivesObserverAndOutboxRestartWithStableOperationId() = runTest {
        val db = MemoryDao()
        val session = authenticatedSession()
        val work = TestWork()
        val attempts = mutableListOf<String>()
        var online = false
        val story = StoryUploadResult(25, "https://example.test/story", "image")
        val submit = MediaSubmissionExecutor { command, files ->
            assertEquals(MediaSubmissionCommand.Story(listOf("bob")), command)
            assertEquals("content", files.single().file.openInput.open().use { it.readString() })
            val replay = checkNotNull(currentMediaReplayRequest())
            attempts += replay.operationId
            if (attempts.size == 1) Resource.Error("Lost response".asStringResourceContent())
            else Resource.Success(Json.encodeToString(story))
        }

        val first = outbox(db, session, work, this, submit) { if (online) true else null }
        val observer = launch {
            first.submit(
                MediaSubmissionCommand.Story(listOf("bob")), listOf(source()), StoryUploadResult.serializer(),
                operationId = OPERATION,
            ).collect {}
        }
        advanceUntilIdle()
        observer.cancelAndJoin()
        assertEquals(listOf(OPERATION), work.scheduled)
        assertEquals(MediaWorkOutcome.Retry, first.process(OPERATION, attempt = 0))
        assertTrue(attempts.isEmpty())

        online = true
        val restarted = outbox(db, session, work, this, submit) { true }
        restarted.restore()
        advanceUntilIdle()
        assertEquals(listOf(OPERATION, OPERATION), work.scheduled)
        assertEquals(MediaWorkOutcome.Retry, restarted.process(OPERATION, attempt = 1))
        assertEquals(MediaWorkOutcome.Complete, restarted.process(OPERATION, attempt = 2))
        assertEquals(listOf(OPERATION, OPERATION), attempts)
        assertEquals("complete", db.get(OPERATION)?.state)
        assertEquals(story, Json.decodeFromString<StoryUploadResult>(checkNotNull(db.get(OPERATION)?.result)))
        assertFalse(File(folder.root, OPERATION).exists())
    }

    @Test
    fun competingOutboxesCannotTransferAnOperationTogetherAndCancellationReleasesClaim() = runTest {
        val db = MemoryDao()
        val session = authenticatedSession()
        val work = TestWork()
        val started = kotlinx.coroutines.CompletableDeferred<Unit>()
        var attempts = 0
        val executor = MediaSubmissionExecutor { _, _ ->
            attempts++
            if (attempts == 1) {
                started.complete(Unit)
                kotlinx.coroutines.awaitCancellation()
            }
            Resource.Error("Offline".asStringResourceContent())
        }
        val first = outbox(db, session, work, this, executor) { true }
        val second = outbox(db, session, work, this, executor) { true }
        kotlinx.coroutines.withContext(ReturnAfterStaging) {
            first.submit(MediaSubmissionCommand.PrivateAttachment("bob", """{"to":"bob"}"""),
                listOf(source()), StoryUploadResult.serializer(), operationId = OPERATION).collect {}
        }
        val upload = launch { first.process(OPERATION, 0) }
        started.await()
        assertEquals(MediaWorkOutcome.Retry, second.process(OPERATION, 1))
        assertEquals(1, attempts)
        upload.cancelAndJoin()
        assertEquals(MediaWorkOutcome.Retry, second.process(OPERATION, 2))
        assertEquals(2, attempts)
        assertEquals("pending", db.get(OPERATION)?.state)
    }

    @Test
    fun chatAdmissionReturnsAfterCommitWithoutWaitingForNetworkOrWorker() = runTest {
        val db = MemoryDao()
        val work = TestWork()
        val box = outbox(db, authenticatedSession(), work, this,
            MediaSubmissionExecutor { _, _ -> error("Worker has not started") }) { error("No capability probe before staging") }
        var queued = false
        kotlinx.coroutines.withContext(ReturnAfterStaging) {
            box.submit(MediaSubmissionCommand.PrivateAttachment("bob", """{"to":"bob"}"""),
                listOf(source()), StoryUploadResult.serializer(), operationId = OPERATION,
                onQueued = { queued = true }).collect { assertTrue(it is Resource.Loading) }
        }
        advanceUntilIdle()
        assertTrue(queued)
        assertEquals("pending", db.get(OPERATION)?.state)
        assertEquals(listOf(OPERATION), work.scheduled)
    }

    @Test
    fun attachmentReceiptSurvivesHandoffFailureAndLogoutRetainsPendingWork() = runTest {
        val db = MemoryDao()
        val session = authenticatedSession()
        val work = TestWork()
        var uploads = 0
        val deliveries = mutableListOf<String>()
        val transport = UploadedAttachmentTransport { owner, sessionId, event, payload, key ->
            assertEquals(session.messagingAccount(), sessionId)
            assertEquals("alice", owner)
            assertEquals("send_message", event)
            assertEquals("private:bob:$OPERATION", key)
            deliveries += payload
            deliveries.size == 2
        }
        val outbox = outbox(db, session, work, this, MediaSubmissionExecutor { _, _ ->
            uploads++
            Resource.Success(Json.encodeToString(UploadedAttachmentDto(
                type = "image",
                url = "https://example.test/photo",
                mimeType = "image/jpeg",
                fileName = "photo.jpg",
                sizeBytes = 7,
                objectName = "attachments/photo.jpg",
            )))
        }, transport) { true }
        outbox.restore()
        val observer = launch {
            outbox.submit(
                MediaSubmissionCommand.PrivateAttachment("bob", """{"to":"bob","encrypted_key":"opaque"}"""),
                listOf(source()), MessageAttachment.serializer(), operationId = OPERATION,
            ).collect {}
        }
        advanceUntilIdle()
        assertEquals(MediaWorkOutcome.Retry, outbox.process(OPERATION, attempt = 100))
        assertEquals(MediaWorkOutcome.Complete, outbox.process(OPERATION, attempt = 101))
        observer.join()
        assertEquals(1, uploads)
        assertEquals(deliveries[0], deliveries[1])
        assertTrue(deliveries.first().contains(OPERATION))
        assertTrue(deliveries.first().contains(""""mime_type":"image/jpeg""""))
        assertTrue(deliveries.first().contains(""""file_name":"photo.jpg""""))

        val pending = launch {
            outbox.submit(
                MediaSubmissionCommand.Story(emptyList()), listOf(source()), StoryUploadResult.serializer(),
                operationId = SECOND_OPERATION,
            ).collect {}
        }
        advanceUntilIdle()
        session.clearAuthSession()
        advanceUntilIdle()
        pending.cancelAndJoin()
        assertFalse(work.cancelled.contains(SECOND_OPERATION))
        assertNotNull(db.get(SECOND_OPERATION))
        assertTrue(File(folder.root, SECOND_OPERATION).exists())
        assertEquals(MediaWorkOutcome.Complete, outbox.process(SECOND_OPERATION, 0))
        assertEquals(1, uploads)
    }

    @Test
    fun temporaryCredentialLossAndCancelledWorkerKeepStagedFile() = runTest {
        val db = MemoryDao()
        val session = authenticatedSession()
        val token = session.getToken()
        val work = TestWork()
        var attempts = 0
        val outbox = outbox(db, session, work, this, MediaSubmissionExecutor { _, _ ->
            when (++attempts) {
                1 -> {
                    session.setToken("")
                    checkNotNull(currentMediaReplayRequest()).requireCurrentAccount()
                    error("missing credential accepted")
                }
                2 -> kotlinx.coroutines.awaitCancellation()
                else -> Resource.Success(Json.encodeToString(StoryUploadResult(1, "https://example.test/a", "image")))
            }
        }) { true }
        val observer = launch {
            outbox.submit(MediaSubmissionCommand.Story(emptyList()), listOf(source()),
                StoryUploadResult.serializer(), operationId = OPERATION).collect {}
        }
        advanceUntilIdle()
        assertEquals(MediaWorkOutcome.Retry, outbox.process(OPERATION, 0))
        assertEquals("pending", db.get(OPERATION)?.state)
        session.setToken(token)
        val worker = launch { outbox.process(OPERATION, 1) }
        advanceUntilIdle()
        assertEquals(MediaWorkOutcome.Retry, outbox.process(OPERATION, 2))
        worker.cancelAndJoin()
        assertTrue(File(folder.root, OPERATION).exists())
        assertEquals(MediaWorkOutcome.Complete, outbox.process(OPERATION, 3))
        observer.join()
        assertEquals(3, attempts)
        assertTrue(work.cancelled.isEmpty())
    }

    @Test
    fun sameNameReplacementCannotUploadAndOriginalLoginResumesAfterRestart() = runTest {
        val db = MemoryDao()
        val work = TestWork()
        val session = authenticatedSession()
        fun login(id: Char) {
            session.clearAuthSession()
            session.setUsername("alice")
            val claims = """{"sub":"alice","messaging_account":"${id.toString().repeat(64)}"}"""
            session.setToken("h." + Base64.getUrlEncoder().withoutPadding().encodeToString(claims.encodeToByteArray()) + ".s")
            session.setUserLogIn(true)
        }
        login('a')
        var uploads = 0
        val executor = MediaSubmissionExecutor { _, _ ->
            uploads++
            Resource.Success(Json.encodeToString(StoryUploadResult(1, "https://example.test/a", "image")))
        }
        val original = outbox(db, session, work, this, executor) { true }
        val observer = launch {
            original.submit(MediaSubmissionCommand.Story(emptyList()), listOf(source()),
                StoryUploadResult.serializer(), operationId = OPERATION).collect {}
        }
        advanceUntilIdle()
        observer.cancelAndJoin()
        login('b')
        val restarted = outbox(db, session, work, this, executor) { true }
        work.scheduled.clear()
        restarted.restore()
        advanceUntilIdle()
        assertTrue(work.scheduled.isEmpty())
        restarted.remove(checkNotNull(db.get(OPERATION)), session.loginIdentity())
        assertEquals(MediaWorkOutcome.Complete, restarted.process(OPERATION, 0))
        assertEquals(0, uploads)
        assertTrue(File(folder.root, OPERATION).exists())
        login('a')
        advanceUntilIdle()
        assertEquals(listOf(OPERATION), work.scheduled)
        assertEquals(MediaWorkOutcome.Complete, restarted.process(OPERATION, 0))
        assertEquals(1, uploads)
        assertFalse(File(folder.root, OPERATION).exists())
    }

    @Test
    fun retiredMediaObserverClearsOnLogoutWithoutAnotherDatabaseWrite() = runTest {
        val db = MemoryDao()
        val session = authenticatedSession()
        val box = outbox(db, session, TestWork(), this, MediaSubmissionExecutor { _, _ -> error("No transfer") }) { true }
        val observer = launch {
            box.submit(MediaSubmissionCommand.Story(emptyList()), listOf(source()),
                StoryUploadResult.serializer(), operationId = OPERATION).collect {}
        }
        advanceUntilIdle()
        val pages = mutableListOf<List<MediaSubmissionRow>>()
        val display = launch { box.observeCurrentSubmissions().toList(pages) }
        advanceUntilIdle()
        assertEquals(OPERATION, pages.last().single().id)
        session.clearAuthSession()
        advanceUntilIdle()
        assertTrue(pages.last().isEmpty())
        assertTrue(observer.isCompleted)
        assertNotNull(db.get(OPERATION))
        observer.cancelAndJoin()
        display.cancelAndJoin()
    }

    @Test
    fun discardAndRetryCannotAffectAChangedAdmissionOrLateCheckpoint() = runTest {
        val db = MemoryDao()
        val session = authenticatedSession()
        val work = TestWork()
        val box = outbox(db, session, work, this, MediaSubmissionExecutor { _, _ -> error("No transfer") }) { true }
        val observer = launch {
            box.submit(MediaSubmissionCommand.Story(emptyList()), listOf(source()),
                StoryUploadResult.serializer(), operationId = OPERATION).collect {}
        }
        advanceUntilIdle()
        val login = session.loginIdentity()
        val initial = checkNotNull(db.get(OPERATION))
        val failed = initial.copy(state = "retryable")
        val replacement = failed.copy(createdAt = failed.createdAt + 1)
        db.insert(replacement)
        box.retry(failed, login)
        box.remove(failed, login)
        assertEquals(replacement, db.get(OPERATION))
        val uploaded = initial.copy(result = "checkpoint")
        db.insert(uploaded)
        box.remove(initial, login)
        box.remove(uploaded, Any())
        assertEquals(uploaded, db.get(OPERATION))
        assertTrue(work.cancelled.isEmpty())
        assertTrue(File(folder.root, OPERATION).exists())
        box.remove(uploaded, login)
        assertNull(db.get(OPERATION))
        assertFalse(File(folder.root, OPERATION).exists())
        observer.cancelAndJoin()
    }

    @Test
    fun concurrentRecoveryAndLostInsertResponsePreserveTheAdmittedFiles() = runTest {
        val db = MemoryDao()
        val session = authenticatedSession()
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        val uncertain = object : MediaSubmissionDao by db {
            override suspend fun insert(row: MediaSubmissionRow) {
                release.await()
                db.insert(row)
                error("Lost Room response")
            }
        }
        val executor = MediaSubmissionExecutor { _, _ -> error("No transfer") }
        val box = outbox(uncertain, session, TestWork(), this, executor) { true }
        val results = mutableListOf<Resource<StoryUploadResult>>()
        var queued = 0
        val observer = launch {
            box.submit(MediaSubmissionCommand.Story(emptyList()), listOf(source()),
                StoryUploadResult.serializer(), operationId = OPERATION, onQueued = { queued++ }).toList(results)
        }
        advanceUntilIdle()
        val file = File(folder.root, "$OPERATION/0.sealed")
        assertTrue(file.exists())
        val recovery = outbox(db, session, TestWork(), this, executor) { true }
        recovery.restore()
        advanceUntilIdle()
        assertTrue(file.exists())
        release.complete(Unit)
        advanceUntilIdle()
        assertTrue(file.exists())
        assertEquals(1, queued)
        val admitted = checkNotNull(db.get(OPERATION))
        db.insert(admitted.copy(createdAt = admitted.createdAt + 1, state = "complete", result = "invalid"))
        observer.join()
        assertTrue(results.single() is Resource.Loading)
    }

    @Test
    fun loginDuringAdmissionConflatesReplacementWithoutDroppingIt() = runTest {
        val db = MemoryDao()
        val session = authenticatedSession()
        val work = TestWork()
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        val calls = mutableListOf<Boolean>()
        work.onSchedule = { replace ->
            calls += replace
            if (!replace) release.await()
        }
        val box = outbox(db, session, work, this, MediaSubmissionExecutor { _, _ -> error("No transfer") }) { true }
        box.restore()
        advanceUntilIdle()
        val observer = launch {
            box.submit(MediaSubmissionCommand.Story(emptyList()), listOf(source()),
                StoryUploadResult.serializer(), operationId = OPERATION).collect {}
        }
        advanceUntilIdle()
        repeat(3) { session.onMessagingLogin?.invoke() }
        advanceUntilIdle()
        assertEquals(listOf(false), calls)
        release.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(false, true), calls)
        observer.cancelAndJoin()
    }

    @Test
    fun staleFailureAndRollbackCannotReplaceAReissuedSubmission() = runTest {
        val db = MemoryDao()
        val session = authenticatedSession()
        val command = MediaSubmissionCommand.Story(emptyList())
        var replay = true
        val box = outbox(db, session, TestWork(), this, MediaSubmissionExecutor { _, _ ->
            val old = checkNotNull(db.get(OPERATION))
            db.delete(OPERATION)
            db.insert(old.copy(createdAt = old.createdAt + 1))
            throw IllegalStateException("Previous worker failed")
        }) { replay }
        val observer = launch {
            box.submit(command, listOf(source()), StoryUploadResult.serializer(), operationId = OPERATION).collect {}
        }
        advanceUntilIdle()
        observer.cancelAndJoin()
        box.process(OPERATION, 8)
        assertEquals("pending", db.get(OPERATION)?.state)
        replay = false
        val result = box.submit(command, listOf(source()), StoryUploadResult.serializer(), operationId = OPERATION,
            legacy = { error("Saved work must not fall through to an unkeyed upload") }).toList().single()
        assertTrue(result is Resource.Error)
        assertEquals("pending", db.get(OPERATION)?.state)
    }

    @Test
    fun olderServerUsesForegroundSubmissionWithoutStaging() = runTest {
        val db = MemoryDao()
        val work = TestWork()
        val outbox = outbox(db, authenticatedSession(), work, this, MediaSubmissionExecutor { _, _ ->
            error("Old server must use the original path")
        }) { false }
        val story = StoryUploadResult(45, "https://example.test/story", "image")
        val result = outbox.submit(
            MediaSubmissionCommand.Story(emptyList()), listOf(source()), StoryUploadResult.serializer(),
            operationId = OPERATION,
            legacy = { flowOf(Resource.Success(story)) },
        ).toList().single()
        assertEquals(story, (result as Resource.Success).data)
        assertTrue(db.all().isEmpty())
        assertTrue(work.scheduled.isEmpty())
        assertFalse(File(folder.root, OPERATION).exists())
    }

    @Test
    fun damagedOrLockedMediaNeverReachesUploadAndCanBeRestored() = runTest {
        val db = MemoryDao()
        val work = TestWork()
        val session = authenticatedSession()
        var uploads = 0
        val outbox = outbox(db, session, work, this, MediaSubmissionExecutor { _, files ->
            uploads++
            assertEquals(7L, files.single().file.handle.sizeBytes)
            assertEquals("content", files.single().file.openInput.open().use { it.readString() })
            Resource.Success(Json.encodeToString(StoryUploadResult(1, "https://example.test/a", "image")))
        }) { true }
        val observer = launch {
            outbox.submit(MediaSubmissionCommand.Story(emptyList()), listOf(source()),
                StoryUploadResult.serializer(), operationId = OPERATION).collect {}
        }
        advanceUntilIdle()
        observer.cancelAndJoin()
        val file = File(folder.root, "$OPERATION/0.sealed")
        val original = file.readBytes()
        assertFalse(original.decodeToString().contains("content"))
        assertFalse(File(folder.root, "$OPERATION/0").exists())
        available = false
        assertEquals(MediaWorkOutcome.Retry, outbox.process(OPERATION, 0))
        available = true
        file.writeBytes(original.copyOf(original.size - 1))
        assertEquals(MediaWorkOutcome.Retry, outbox.process(OPERATION, 1))
        file.writeBytes(original.clone().also { it[10] = (it[10].toInt() xor 1).toByte() })
        assertEquals(MediaWorkOutcome.Retry, outbox.process(OPERATION, 2))
        assertEquals(0, uploads)
        assertEquals("pending", db.get(OPERATION)?.state)
        file.writeBytes(original)
        assertEquals(MediaWorkOutcome.Complete, outbox.process(OPERATION, 3))
        assertEquals(1, uploads)
        assertFalse(file.exists())
    }

    @Test
    fun streamsMultipleSegmentsAndRejectsChangedBindingOrLimit() = runTest {
        val stage = ProtectedMediaStage { wrappingKey }
        val file = folder.newFile()
        val data = ByteArray(3 * 65536 + 15) { it.toByte() }
        val (size, envelope) = stage.write(file, "owner:id:0", Buffer().apply { write(data) }, data.size.toLong())
        assertEquals(data.size.toLong(), size)
        assertArrayEquals(data, stage.open(file, "owner:id:0", size, envelope).use { it.readBytes() })
        assertTrue(runCatching { stage.open(file, "other:id:0", size, envelope).close() }.isFailure)
        assertTrue(runCatching { stage.open(file, "owner:id:1", size, envelope).close() }.isFailure)
        assertTrue(runCatching { stage.open(file, "owner:id:0", size + 1, envelope).close() }.isFailure)
        assertTrue(runCatching {
            stage.write(folder.newFile(), "other", Buffer().apply { write(data) }, size - 1)
        }.isFailure)
    }

    @Test
    fun verifiedUpgradeReopensOriginalSealedFileAfterLogout() = runTest {
        val session = authenticatedSession()
        fun jwt(claims: String) = "h." + Base64.getUrlEncoder().withoutPadding().encodeToString(claims.encodeToByteArray()) + ".s"
        session.setRefreshToken(jwt("""{"sub":"alice","type":"refresh","jti":"old"}"""))
        session.saveKeyPair("test-private", "test-public")
        val previous = session.messagingAccount()
        val id = "a".repeat(64)
        val token = jwt("""{"type":"access","sub":"alice","messaging_account":"$id","messaging_upgrade_from":"old"}""")
        val db = MemoryDao()
        val work = TestWork()
        val box = outbox(db, session, work, this, MediaSubmissionExecutor { _, files ->
            assertEquals("content", files.single().file.openInput.open().use { it.readString() })
            Resource.Success(Json.encodeToString(StoryUploadResult(1, "https://example.test/a", "image")))
        }) { true }
        val observer = launch {
            box.submit(MediaSubmissionCommand.Story(emptyList()), listOf(source()),
                StoryUploadResult.serializer(), operationId = OPERATION).collect {}
        }
        advanceUntilIdle()
        observer.cancelAndJoin()
        assertTrue(session.acceptRefreshedToken(token))
        com.dino.message.corefeature.data.session.SPrefLocalSessionStore(session).clearAll()
        assertEquals("test-private", session.getPrivateKey())
        assertNull(session.messagingAccount())
        session.setUsername("alice")
        session.setToken(token)
        session.setUserLogIn(true)
        assertEquals(previous, session.upgradedLogins(session.messagingAccount()!!).single())
        assertEquals(MediaWorkOutcome.Complete, box.process(OPERATION, 0))
        assertEquals("complete", db.get(OPERATION)?.state)
    }

    @Test
    fun verifiedLegacyMediaReceiptResumesWithoutFileOrSecondUpload() = runTest {
        val session = authenticatedSession()
        fun jwt(claims: String) = "h." + Base64.getUrlEncoder().withoutPadding().encodeToString(claims.encodeToByteArray()) + ".s"
        session.setRefreshToken(jwt("""{"sub":"alice","type":"refresh","jti":"old"}"""))
        val raw = checkNotNull(session.existingMediaSubmissionSessionId())
        val original = checkNotNull(session.messagingAccount())
        val command = MediaSubmissionCommand.PrivateAttachment("bob", """{"to":"bob","_local_owner":"$original"}""")
        val db = MemoryDao()
        val row = MediaSubmissionRow(OPERATION, "alice", raw, "Private chat",
            Json.encodeToString(StoredMediaSubmission(command, listOf(stagedMetadata(source(), 7)))), 1,
            result = """{"type":"image","url":"https://example.test/a"}""")
        db.insert(row)
        db.insert(row.copy(id = SECOND_OPERATION, sessionId = "other"))
        val claim = "a".repeat(64)
        assertTrue(session.acceptRefreshedToken(jwt("""{"type":"access","sub":"alice","messaging_account":"$claim","messaging_upgrade_from":"old"}""")))
        val account = checkNotNull(session.messagingAccount())
        var sent = 0
        val box = outbox(db, session, TestWork(), this, MediaSubmissionExecutor { _, _ -> error("already uploaded") },
            UploadedAttachmentTransport { _, owner, _, payload, _ ->
                assertEquals(account, owner)
                assertTrue(payload.contains(account))
                assertFalse(payload.contains(original))
                sent++
                true
            }) { true }
        assertEquals(MediaWorkOutcome.Complete, box.process(SECOND_OPERATION, 0))
        assertEquals(0, sent)
        assertEquals("pending", db.get(SECOND_OPERATION)?.state)
        assertEquals(MediaWorkOutcome.Complete, box.process(OPERATION, 0))
        assertEquals(1, sent)
        assertEquals("complete", db.get(OPERATION)?.state)
    }

    @Test
    fun legacyRefreshMustMatchCurrentUpgradeProofThroughoutUpload() = runTest {
        val session = authenticatedSession()
        fun jwt(claims: String) = "h." + Base64.getUrlEncoder().withoutPadding().encodeToString(claims.encodeToByteArray()) + ".s"
        fun refresh(id: String) = jwt("""{"sub":"alice","type":"refresh","jti":"$id"}""")
        fun access(id: String) = jwt("""{"sub":"alice","type":"access","messaging_account":"${"a".repeat(64)}","messaging_upgrade_from":"$id"}""")
        session.setRefreshToken(refresh("verified"))
        assertTrue(session.acceptRefreshedToken(access("verified")))
        val box = outbox(MemoryDao(), session, TestWork(), this, MediaSubmissionExecutor { _, _ ->
            val request = checkNotNull(currentMediaReplayRequest())
            request.requireRefreshToken(refresh("verified"))
            request.requireReplacementToken(access("verified"))
            assertTrue(runCatching { request.requireReplacementToken(access("other")) }.isFailure)
            session.setRefreshToken(refresh("other"))
            assertTrue(runCatching { request.requireRefreshToken(refresh("other")) }.isFailure)
            assertTrue(runCatching { request.requireReplacementToken(access("verified")) }.isFailure)
            assertFalse(session.verifiedMediaRefresh(refresh("other")))
            Resource.Success(Json.encodeToString(StoryUploadResult(1, "https://example.test/a", "image")))
        }) { true }
        val observer = launch {
            box.submit(MediaSubmissionCommand.Story(emptyList()), listOf(source()),
                StoryUploadResult.serializer(), operationId = OPERATION).collect {}
        }
        advanceUntilIdle()
        assertEquals(MediaWorkOutcome.Complete, box.process(OPERATION, 0))
        observer.join()
    }

    @Test
    fun refreshAllowsNewAccessOnlyForTheStagedAccount() = runTest {
        val session = authenticatedSession()
        fun token(type: String, id: Char): String {
            val claims = """{"type":"$type","sub":"alice","messaging_account":"${id.toString().repeat(64)}"}"""
            return "h." + Base64.getUrlEncoder().withoutPadding().encodeToString(claims.encodeToByteArray()) + ".s"
        }
        session.setToken(token("access", 'a'))
        session.setRefreshToken(token("refresh", 'a'))
        val box = outbox(MemoryDao(), session, TestWork(), this, MediaSubmissionExecutor { _, _ ->
            val request = checkNotNull(currentMediaReplayRequest())
            request.requireRefreshToken(session.getRefreshToken())
            val next = token("access", 'a') + "2"
            request.requireReplacementToken(next)
            assertTrue(runCatching { request.requireReplacementToken(token("access", 'b')) }.isFailure)
            assertTrue(runCatching { request.requireReplacementToken(session.getRefreshToken()) }.isFailure)
            assertTrue(runCatching { request.requireRefreshToken(token("refresh", 'b')) }.isFailure)
            assertTrue(session.acceptRefreshedToken(next))
            assertEquals(next, request.requireCurrentAccount())
            Resource.Success(Json.encodeToString(StoryUploadResult(1, "https://example.test/a", "image")))
        }) { true }
        val observer = launch {
            box.submit(MediaSubmissionCommand.Story(emptyList()), listOf(source()),
                StoryUploadResult.serializer(), operationId = OPERATION).collect {}
        }
        advanceUntilIdle()
        assertEquals(MediaWorkOutcome.Complete, box.process(OPERATION, 0))
        observer.join()
    }

    @Test
    fun legacyFileReopensWithoutKeyAndNewStageFailsClosed() = runTest {
        val session = authenticatedSession()
        val db = MemoryDao()
        val work = TestWork()
        val command = MediaSubmissionCommand.Story(emptyList())
        val outbox = outbox(db, session, work, this, MediaSubmissionExecutor { _, files ->
            assertEquals("content", files.single().file.openInput.open().use { it.readString() })
            Resource.Success(Json.encodeToString(StoryUploadResult(1, "https://example.test/a", "image")))
        }) { true }
        available = false
        val results = outbox.submit(command, listOf(source()), StoryUploadResult.serializer(),
            operationId = OPERATION).toList()
        assertTrue(results.last() is Resource.Error)
        assertTrue(db.all().isEmpty())
        assertTrue(work.scheduled.isEmpty())
        assertFalse(File(folder.root, OPERATION).exists())
        val legacy = File(folder.newFolder(OPERATION), "0")
        legacy.writeText("content")
        db.insert(MediaSubmissionRow(OPERATION, "alice", session.messagingAccount()!!, "Story",
            Json.encodeToString(StoredMediaSubmission(command, listOf(stagedMetadata(source(), 7)))), 1))
        assertEquals(MediaWorkOutcome.Complete, outbox.process(OPERATION, 0))
        assertFalse(legacy.exists())
    }

    @Test
    fun schedulingFailurePreservesAdmissionAndVoiceVideoMetadata() = runTest {
        val db = MemoryDao()
        val work = TestWork().apply { failures = 2 }
        val session = authenticatedSession()
        val box = outbox(db, session, work, this, MediaSubmissionExecutor { _, media ->
            assertEquals(listOf("audio/ogg", "video/mp4"), media.map { it.mimeType })
            assertEquals(listOf(7L, 7L), media.map { it.sizeBytes })
            assertEquals(1234L, media.first().file.metadata?.durationMs)
            assertEquals("track", media.first().trackTitle)
            media.forEach { assertEquals("content", it.file.openInput.open().use { input -> input.readString() }) }
            Resource.Error("network lost".asStringResourceContent())
        }) { true }
        val files = listOf("audio/ogg", "video/mp4").map { mime ->
            CreatePostMedia(source().file.copy(
                handle = MediaFileHandle("source", "clip", mime, 1),
                metadata = com.dino.message.corefeature.domain.upload.PlatformMediaMetadata(1234, "track"),
            ))
        }
        var queued = 0
        val observer = launch {
            box.submit(MediaSubmissionCommand.Post(null, "", false, null, emptyList(), true), files,
                StoryUploadResult.serializer(), operationId = OPERATION, onQueued = { queued++ }).collect {}
        }
        advanceUntilIdle()
        assertEquals(1, queued)
        assertEquals(listOf(OPERATION), work.scheduled)
        assertEquals(MediaWorkOutcome.Retry, box.process(OPERATION, 0))
        assertEquals(2, File(folder.root, OPERATION).listFiles()?.size)
        box.remove(checkNotNull(db.get(OPERATION)), session.loginIdentity())
        observer.join()
        assertFalse(File(folder.root, OPERATION).exists())
        assertNull(db.get(OPERATION))
        assertEquals(listOf(OPERATION), work.cancelled)
    }

    @Test
    fun interruptedStageLeavesNoRowAndRestartOnlyCleansRecognizedOrphans() = runTest {
        val db = MemoryDao()
        val work = TestWork()
        val box = outbox(db, authenticatedSession(), work, this, MediaSubmissionExecutor { _, _ ->
            error("unfinished stage")
        }) { true }
        val broken = source().copy(file = source().file.copy(openInput = UploadInputProvider { error("input lost") }))
        val result = box.submit(MediaSubmissionCommand.Story(emptyList()), listOf(source(), broken),
            StoryUploadResult.serializer(), operationId = OPERATION).toList()
        assertTrue(result.last() is Resource.Error)
        assertFalse(File(folder.root, OPERATION).exists())
        assertTrue(db.all().isEmpty())
        assertTrue(work.scheduled.isEmpty())
        val orphan = File(folder.newFolder(OPERATION), "0.sealed").apply { writeText("partial") }
        val legacy = File(folder.newFolder(SECOND_OPERATION), "0").apply { writeText("legacy") }
        box.restore()
        advanceUntilIdle()
        assertFalse(orphan.exists())
        assertTrue(legacy.exists())
    }

    private fun outbox(
        db: MediaSubmissionDao,
        session: SPrefManager,
        work: TestWork,
        scope: TestScope,
        executor: MediaSubmissionExecutor,
        transport: UploadedAttachmentTransport = UploadedAttachmentTransport { _, _, _, _, _ -> error("Unexpected send") },
        capability: suspend () -> Boolean?,
    ) = AndroidMediaOutbox(
        folder.root, db, session, capability, executor, transport, work,
        protection = ProtectedMediaStage { check(available); wrappingKey },
        io = StandardTestDispatcher(scope.testScheduler), scope = scope,
    )

    private fun source() = CreatePostMedia(ReadableMediaFile(
        MediaFileHandle("temporary", "photo.jpg", "image/jpeg"),
        UploadInputProvider { Buffer().apply { write("content".encodeToByteArray()) } },
    ))

    private fun authenticatedSession() = SPrefManager(MemoryStore()).apply {
        setUsername("alice")
        setToken("header.${Base64.getUrlEncoder().withoutPadding().encodeToString("""{"sub":"alice"}""".encodeToByteArray())}.signature")
        setUserLogIn(true)
    }

    private class TestWork : MediaSubmissionWorkScheduler {
        val scheduled = mutableListOf<String>()
        val cancelled = mutableListOf<String>()
        var failures = 0
        var onSchedule: suspend (Boolean) -> Unit = {}
        override suspend fun schedule(id: String, replace: Boolean) {
            onSchedule(replace)
            if (failures > 0) {
                failures--
                error("WorkManager unavailable")
            }
            scheduled += id
        }
        override fun cancel(id: String) { cancelled += id }
    }

    private class MemoryStore : SecureKeyValueStore {
        private val data = mutableMapOf<String, Any>()
        override fun putString(key: String, value: String) { data[key] = value }
        override fun getString(key: String, defaultValue: String?) = data[key] as? String ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) { data[key] = value }
        override fun getBoolean(key: String, defaultValue: Boolean) = data[key] as? Boolean ?: defaultValue
        override fun putLong(key: String, value: Long) { data[key] = value }
        override fun getLong(key: String, defaultValue: Long) = data[key] as? Long ?: defaultValue
        override fun remove(key: String) = apply { data.remove(key) }
        override fun clear() = data.clear()
        override fun apply() = Unit
    }

    private class MemoryDao : MediaSubmissionDao {
        private val rows = MutableStateFlow<Map<String, MediaSubmissionRow>>(emptyMap())
        override suspend fun insert(row: MediaSubmissionRow) { rows.value += row.id to row }
        override suspend fun get(id: String) = rows.value[id]
        override fun observe(id: String) = rows.map { it[id] }
        override fun observeOwner(owner: String) = rows.map { it.values.filter { row -> row.owner == owner } }
        override suspend fun all() = rows.value.values.toList()
        override suspend fun saveResult(id: String, session: String, created: Long, command: String, result: String): Int {
            val row = get(id) ?: return 0
            if (row.sessionId != session || row.createdAt != created || row.command != command || row.result != null) return 0
            return update(id, "pending") { it.copy(result = result) }
        }
        override suspend fun finish(id: String, owner: String, session: String, created: Long, command: String,
                                    state: String, failure: String?): Int {
            val row = get(id) ?: return 0
            if (row.owner != owner || row.sessionId != session || row.createdAt != created || row.command != command) return 0
            return update(id, "pending") { it.copy(state = state, failure = failure) }
        }
        override suspend fun reopenFailed(id: String) =
            update(id, "retryable") { it.copy(state = "pending", failure = null) }
        override suspend fun delete(id: String) { rows.value -= id }

        private fun update(id: String, state: String, transform: (MediaSubmissionRow) -> MediaSubmissionRow): Int {
            val row = rows.value[id]?.takeIf { it.state == state } ?: return 0
            rows.value += id to transform(row)
            return 1
        }
    }

    private companion object {
        const val OPERATION = "2f651d60-874b-4306-8e8a-e6f806a622d0"
        const val SECOND_OPERATION = "fbae5715-a278-4baa-8453-493a35e8b81d"
    }
}
