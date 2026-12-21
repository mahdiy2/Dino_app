package com.dino.message.corefeature.data.upload

import com.dino.message.chatfeature.domain.model.MessageAttachment
import com.dino.message.corefeature.data.spref.SPrefManager
import com.dino.message.corefeature.domain.model.StringResourceContent
import com.dino.message.corefeature.domain.model.asStringResourceContent
import com.dino.message.corefeature.domain.result.Resource
import com.dino.message.corefeature.domain.upload.MediaFileHandle
import com.dino.message.corefeature.domain.upload.PlatformMediaMetadata
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.domain.upload.UploadInputProvider
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import io.ktor.utils.io.streams.asInput
import java.io.File
import java.util.UUID
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.emitAll
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

enum class MediaWorkOutcome { Complete, Retry }

class AndroidMediaOutbox(
    private val files: File,
    private val dao: MediaSubmissionDao,
    private val session: SPrefManager,
    private val replayCapability: suspend () -> Boolean?,
    private val executor: MediaSubmissionExecutor,
    private val socket: UploadedAttachmentTransport,
    private val work: MediaSubmissionWorkScheduler,
    private val protection: ProtectedMediaStage = ProtectedMediaStage(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : MediaSubmissionOutbox {
    private val staging = Mutex()
    private val transfers = kotlinx.coroutines.sync.Semaphore(2)
    private val running = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val activeProgress = MutableStateFlow<Map<String, Float?>>(emptyMap())
    val progress = activeProgress.asStateFlow()

    fun restore() {
        session.onMessagingLogin = { recoverOwned(replace = true) }
        recoverOwned(replace = false)
    }

    private class Admission(var replaceAgain: Boolean = false)
    private val scheduling = mutableMapOf<String, Admission>()

    private fun schedule(id: String, replace: Boolean) {
        val admission = synchronized(scheduling) {
            scheduling[id]?.let {
                if (replace) it.replaceAgain = true
                return
            }
            Admission().also { scheduling[id] = it }
        }
        scope.launch {
            try {
                var replacing = replace
                while (true) {
                    retryScheduling {
                        val row = dao.get(id) ?: return@retryScheduling
                        if (row.state == "pending" && owns(row)) work.schedule(id, replacing)
                    }
                    // A login during KEEP can race a retiring worker's success.
                    // Conflate login signals but never lose the last REPLACE.
                    synchronized(scheduling) {
                        if (!admission.replaceAgain) {
                            scheduling.remove(id)
                            return@launch
                        }
                        admission.replaceAgain = false
                        replacing = true
                    }
                }
            } finally {
                synchronized(scheduling) {
                    if (scheduling[id] === admission) scheduling.remove(id)
                }
            }
        }
    }

    private suspend fun retryScheduling(action: suspend () -> Unit) {
        var backoff = 2_000L
        while (true) {
            try {
                action()
                return
            } catch (cancelled: CancellationException) {
                currentCoroutineContext().ensureActive()
            } catch (_: Exception) {
                // Room is authoritative even if WorkManager fails after its enqueue call.
            }
            kotlinx.coroutines.delay(kotlin.random.Random.nextLong(backoff / 2, backoff + 1))
            backoff = (backoff * 2).coerceAtMost(300_000L)
        }
    }

    // An orphan scan must not run between another process's mkdir and Room
    // commit. A process death releases the OS lock without removing any row.
    private suspend inline fun <T> withStageFiles(action: suspend () -> T): T = staging.withLock {
        fileAccess.withLock {
            check(files.isDirectory || files.mkdirs() || files.isDirectory)
            java.io.RandomAccessFile(File(files, ".staging.lock"), "rw").use { file ->
                var lock = file.channel.tryLock()
                while (lock == null) {
                    kotlinx.coroutines.delay(100)
                    lock = file.channel.tryLock()
                }
                try {
                    action()
                } finally {
                    lock.release()
                }
            }
        }
    }

    private companion object {
        val fileAccess = Mutex()
        // A second descriptor for the same inode can release a process's POSIX
        // lock on close. Serialize each stripe before opening its descriptor.
        val transferClaims = Array(256) { Mutex() }
    }

    private fun recoverOwned(replace: Boolean) {
        scope.launch {
            retryScheduling {
                withStageFiles {
                    val rows = dao.all()
                    rows.forEach {
                        when {
                            !owns(it) -> Unit
                            it.state == "pending" -> schedule(it.id, replace)
                            it.state == "complete" -> deleteFiles(it.id)
                        }
                    }
                    val known = rows.mapTo(mutableSetOf()) { it.id }
                    // Only remove incomplete staging directories of our own format.
                    files.listFiles()?.filter { dir ->
                        dir.isDirectory && dir.name !in known &&
                            runCatching { UUID.fromString(dir.name).toString() == dir.name }.getOrDefault(false) &&
                            dir.listFiles()?.all { it.isFile && it.name.matches(Regex("[0-9]+[.]sealed")) } == true
                    }?.forEach { it.deleteRecursively() }
                }
            }
        }
    }

    override fun <T> submit(
        command: MediaSubmissionCommand,
        media: List<CreatePostMedia>,
        serializer: KSerializer<T>,
        operationId: String,
        onQueued: (String) -> Unit,
        legacy: (() -> Flow<Resource<T>>)?,
    ): Flow<Resource<T>> = flow {
        val login = session.loginIdentity()
        val account = session.messagingAccount()
        val useLegacy = legacy != null && withTimeoutOrNull(1_500) { replayCapability() } == false
        if (login !== session.loginIdentity() || account == null || account != session.messagingAccount()) {
            emit(Resource.Error("Sign in to the original account to submit.".asStringResourceContent()))
            return@flow
        }
        if (legacy != null && useLegacy) {
            val saved = try {
                dao.get(operationId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emit(Resource.Error("Could not check the saved upload. Please retry.".asStringResourceContent()))
                return@flow
            }
            if (saved != null || login !== session.loginIdentity() || account != session.messagingAccount()) {
                emit(Resource.Error("Check the original account’s saved uploads before retrying.".asStringResourceContent()))
                return@flow
            }
            emitAll(legacy())
            return@flow
        }
        emit(Resource.Loading())
        val admitted = try {
            withContext(io) {
                stage(operationId, command, media, account, login)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emit(Resource.Error("Could not save this submission for upload".asStringResourceContent()))
            return@flow
        }
        if (login !== session.loginIdentity() || account != session.messagingAccount()) return@flow
        onQueued(operationId)
        if (kotlin.coroutines.coroutineContext[ReturnAfterStaging.Key] != null &&
            (command is MediaSubmissionCommand.PrivateAttachment || command is MediaSubmissionCommand.GroupAttachment)
        ) return@flow
        val result = kotlinx.coroutines.flow.combine(session.loginChanges, dao.observe(operationId)) { active, row ->
            row.takeIf { active === login && login === session.loginIdentity() }
        }.first {
            it == null || !it.sameAdmission(admitted) || it.state != "pending"
        }
        if (login !== session.loginIdentity() || account != session.messagingAccount() ||
            (result != null && !result.sameAdmission(admitted))) return@flow
        emit(when {
            result?.state == "complete" && result.result != null ->
                Resource.Success(Json.decodeFromString(serializer, result.result))
            result?.failure != null ->
                Resource.Error(Json.decodeFromString<StringResourceContent>(result.failure))
            else -> Resource.Error("This submission is no longer available".asStringResourceContent())
        })
    }

    fun observeCurrentSubmissions(): Flow<List<MediaSubmissionRow>> {
        val login = session.loginIdentity()
        val owner = session.getUsername().orEmpty().trim()
        return kotlinx.coroutines.flow.combine(session.loginChanges, dao.observeOwner(owner)) { active, rows ->
            if (active !== login || session.loginIdentity() !== login) emptyList() else rows.filter(::owns)
        }
    }

    internal fun controlLogin() = session.loginIdentity()

    suspend fun retry(row: MediaSubmissionRow, login: Any) = staging.withLock {
        if (login === session.loginIdentity() && owns(row) && dao.resolve(row, discard = false)) {
            schedule(row.id, replace = true)
        }
    }

    suspend fun remove(row: MediaSubmissionRow, login: Any) = withContext(io) {
        withStageFiles {
            if (login !== session.loginIdentity() || !owns(row)) return@withStageFiles
            if (dao.resolve(row, discard = true)) {
                work.cancel(row.id)
                deleteFiles(row.id)
            }
        }
    }

    private suspend fun stage(id: String, command: MediaSubmissionCommand, media: List<CreatePostMedia>, sessionId: String, login: Any) =
        withStageFiles {
            val owner = session.getUsername()?.trim()?.takeIf { it.isNotBlank() } ?: error("Missing account")
            check(login === session.loginIdentity() && sessionId == session.messagingAccount())
            check(dao.get(id) == null)
            val directory = directory(id)
            check(directory.mkdirs())
            var inserted = false
            try {
                val staged = media.mapIndexed { index, item ->
                    val file = File(directory, "$index.sealed")
                    val limit = when (command) {
                        is MediaSubmissionCommand.PrivateAttachment, is MediaSubmissionCommand.GroupAttachment ->
                            com.dino.message.corefeature.domain.upload.AttachmentUploadPolicy.maxSizeForMimeType(item.mimeType)
                        else -> null
                    }
                    val (bytes, envelope) = item.file.openInput.open().use { input ->
                        protection.write(file, "$sessionId:$id:$index", input, limit ?: Long.MAX_VALUE)
                    }
                    stagedMetadata(item, bytes).copy(wrappedMediaKeyV1 = envelope)
                }
                val row = MediaSubmissionRow(
                    id = id,
                    owner = owner,
                    sessionId = sessionId,
                    destination = destination(command),
                    command = Json.encodeToString(StoredMediaSubmission(command, staged)),
                    createdAt = System.currentTimeMillis(),
                )
                check(login === session.loginIdentity() && owns(row))
                currentCoroutineContext().ensureActive()
                withContext(NonCancellable) {
                    // A driver failure can surface after the transaction committed.
                    // Preserve the files until a successful lookup proves absence.
                    inserted = true
                    try {
                        dao.insert(row)
                    } catch (failure: Exception) {
                        val saved = dao.get(id)
                        if (saved == null) inserted = false
                        if (saved == null || !saved.sameAdmission(row)) throw failure
                    }
                    schedule(id, replace = false)
                    row
                }
            } finally {
                if (!inserted) directory.deleteRecursively()
            }
        }

    suspend fun process(id: String, attempt: Int): MediaWorkOutcome {
        if (!running.add(id)) return MediaWorkOutcome.Retry
        return try {
            transfers.withPermit {
                withContext(io) {
                    val stripe = id.hashCode() and 255
                    val local = transferClaims[stripe]
                    if (!local.tryLock()) return@withContext MediaWorkOutcome.Retry
                    try {
                        check(files.isDirectory || files.mkdirs() || files.isDirectory)
                        java.io.RandomAccessFile(File(files, ".transfer-$stripe.lock"), "rw").use { file ->
                            val claim = file.channel.tryLock() ?: return@withContext MediaWorkOutcome.Retry
                            try {
                                processOwned(id, attempt)
                            } finally {
                                claim.release()
                            }
                        }
                    } finally {
                        local.unlock()
                    }
                }
            }
        } catch (_: java.io.IOException) {
            MediaWorkOutcome.Retry
        } finally {
            running.remove(id)
        }
    }

    private suspend fun processOwned(id: String, attempt: Int): MediaWorkOutcome {
        val row = dao.get(id) ?: return MediaWorkOutcome.Complete
        if (!owns(row)) return MediaWorkOutcome.Complete
        if (row.state != "pending") return MediaWorkOutcome.Complete
        return try {
            processPending(row, attempt)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: MediaReplayAccountChanged) {
            // Refresh can temporarily leave a valid session without a usable token.
            if (owns(row)) return MediaWorkOutcome.Retry
            MediaWorkOutcome.Complete
        } catch (_: Exception) {
            retryOrFail(row, attempt, "Could not complete the pending submission".asStringResourceContent())
        }
    }

    private suspend fun processPending(row: MediaSubmissionRow, attempt: Int): MediaWorkOutcome {
        val login = session.loginIdentity()
        fun current() = login === session.loginIdentity() && owns(row)
        val stored = Json.decodeFromString<StoredMediaSubmission>(row.command)
        val refresh = session.getRefreshToken().trim().removePrefix("Bearer ").removePrefix("bearer ").trim()
        fun sameRefresh() = refresh == session.getRefreshToken().trim().removePrefix("Bearer ").removePrefix("bearer ").trim()
        suspend fun checkpoint(result: String) = withContext(NonCancellable) {
            dao.saveResult(row.id, row.sessionId, row.createdAt, row.command, result)
        }
        val request = MediaReplayRequest(
            row.id,
            saveAttachment = if (row.isMessage()) { result -> checkpoint(result); Unit } else null,
            authorization = { tokenFor(row)?.takeIf { current() } },
            tokenBelongsToAccount = { token -> current() && token == tokenFor(row) },
            validateRefresh = { token ->
                current() && token == refresh && sameRefresh() && session.verifiedMediaRefresh(token) && current()
            },
            validateReplacement = { token ->
                current() && sameRefresh() && session.verifiedReplacement(token) &&
                    session.verifiedMediaRefresh(refresh, token) && current()
            },
        )
        val result = row.result ?: run {
            if (tokenFor(row) == null) return MediaWorkOutcome.Retry
            when (replayCapability()) {
                null -> return retryOrFail(row, attempt, "Upload service is temporarily unavailable".asStringResourceContent())
                false -> return if (stored.command is MediaSubmissionCommand.PrivateAttachment ||
                    stored.command is MediaSubmissionCommand.GroupAttachment) MediaWorkOutcome.Retry
                    else fail(row, "This server does not support resumable media submissions".asStringResourceContent())
                true -> Unit
            }

            activeProgress.update { it + (row.id to null) }
            val upload = try {
                val progress = MediaUploadProgress { fraction ->
                    activeProgress.update { it + (row.id to fraction) }
                }
                val media = withContext(io) { reopen(row, stored.files) }
                if (!current()) throw MediaReplayAccountChanged()
                withContext(request + progress) { executor.submit(stored.command, media) }
            } finally {
                activeProgress.update { it - row.id }
            }
            if (!current()) throw MediaReplayAccountChanged()
            when (upload) {
                is Resource.Error -> {
                    val code = request.lastStatus
                    return if (code == null || code == 401 || code == 408 || code == 429 || code >= 500) {
                        retryOrFail(row, attempt, upload.message)
                    } else {
                        fail(row, upload.message)
                    }
                }
                is Resource.Loading -> return MediaWorkOutcome.Retry
                is Resource.Success -> {
                    if (!current()) throw MediaReplayAccountChanged()
                    if (checkpoint(upload.data) == 1) upload.data else {
                        val saved = dao.get(row.id) ?: return MediaWorkOutcome.Complete
                        if (saved.state != "pending" || !saved.sameAdmission(row))
                            return MediaWorkOutcome.Complete
                        saved.result ?: return MediaWorkOutcome.Retry
                    }
                }
            }
        }

        currentCoroutineContext().ensureActive()
        if (!current()) throw MediaReplayAccountChanged()
        if (!stillPending(row)) return MediaWorkOutcome.Complete
        val delivery = when (val command = stored.command) {
            is MediaSubmissionCommand.PrivateAttachment ->
                Triple("send_message", "private:${command.recipient}:${row.id}", command.preparedMessage)
            is MediaSubmissionCommand.GroupAttachment ->
                Triple("send_group_message", "group:${command.groupId}:${row.id}", command.preparedMessage)
            else -> null
        }
        if (delivery != null) {
            val attachment = Json.decodeFromString<MessageAttachment>(result)
            val original = Json.parseToJsonElement(delivery.third).jsonObject
            val currentAccount = checkNotNull(session.messagingAccount())
            val predecessor = verifiedPredecessor(row, currentAccount)
            val prepared = if (predecessor != null &&
                original["_local_owner"] in setOf(JsonPrimitive(row.sessionId), JsonPrimitive(predecessor))) {
                JsonObject(original + ("_local_owner" to JsonPrimitive(currentAccount)))
            } else original
            val attachmentFields = buildJsonObject {
                put("type", attachment.type)
                attachment.url?.let { put("url", it) }
                attachment.mimeType?.let { put("mime_type", it) }
                attachment.fileName?.let { put("file_name", it) }
                attachment.sizeBytes?.let { put("size_bytes", it) }
            }
            val payload = JsonObject(prepared + mapOf(
                "type" to (prepared["type"] ?: JsonPrimitive(attachment.type)),
                "client_message_id" to JsonPrimitive(row.id),
                "attachment" to attachmentFields,
            )).toString()
            val handedOff = withStageFiles {
                currentCoroutineContext().ensureActive()
                if (!current()) throw MediaReplayAccountChanged()
                if (!stillPending(row)) return MediaWorkOutcome.Complete
                if (!current() || session.messagingAccount() != currentAccount) throw MediaReplayAccountChanged()
                socket.enqueue(row.owner, currentAccount, delivery.first, payload, delivery.second)
            }
            if (!handedOff) {
                return retryOrFail(row, attempt, "Could not queue the uploaded message".asStringResourceContent())
            }
        }
        withStageFiles {
            if (finish(row, "complete") == 1) {
                if (stored.command is MediaSubmissionCommand.Post && owns(row)) session.markThreadRefreshAfterPost()
                deleteFiles(row.id)
            }
        }
        return MediaWorkOutcome.Complete
    }

    private suspend fun reopen(row: MediaSubmissionRow, entries: List<StagedMedia>): List<CreatePostMedia> =
        entries.mapIndexed { index, entry ->
            val envelope = entry.wrappedMediaKeyV1
            val path = File(directory(row.id), if (envelope == null) "$index" else "$index.sealed")
            fun open() = if (envelope == null) {
                check(path.length() == entry.sizeBytes)
                path.inputStream()
            } else protection.open(path, "${row.sessionId}:${row.id}:$index", entry.sizeBytes, envelope)
            // Authenticate through EOF before multipart transmission. Upload providers may
            // stop after Content-Length and never request an extra read for the final tag.
            if (envelope != null) open().use { input ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                }
                check(total == entry.sizeBytes)
            }
            CreatePostMedia(
                file = ReadableMediaFile(
                    MediaFileHandle(path.toURI().toString(), entry.displayName, entry.mimeType, entry.sizeBytes),
                    UploadInputProvider { open().asInput() },
                    PlatformMediaMetadata(durationMs = entry.durationMs),
                ),
                trackTitle = entry.trackTitle,
                trackArtist = entry.trackArtist,
            )
        }

    private fun destination(command: MediaSubmissionCommand): String = when (command) {
        is MediaSubmissionCommand.PrivateAttachment -> "Private chat"
        is MediaSubmissionCommand.GroupAttachment -> "Group chat"
        is MediaSubmissionCommand.Profile -> "Profile"
        is MediaSubmissionCommand.Post -> if (command.music) "Music post" else "Post"
        is MediaSubmissionCommand.Story -> "Story"
    }

    // Before partitioning, media stored the random login UUID alone. Match only
    // the exact ID covered by the server-verified upgrade for this wire owner.
    private fun verifiedPredecessor(row: MediaSubmissionRow, account: String): String? =
        session.upgradedLogins(account).firstOrNull {
            it == row.sessionId || (row.sessionId.isNotBlank() && ':' !in row.sessionId &&
                it == "login:${row.sessionId}:${row.owner}")
        }

    private fun owns(row: MediaSubmissionRow): Boolean = session.getUserLogIn() &&
        session.getUsername()?.trim() == row.owner &&
        session.messagingAccount()?.let { account ->
            account == row.sessionId || verifiedPredecessor(row, account) != null ||
                (account.startsWith("login:") && session.existingMediaSubmissionSessionId() == row.sessionId)
        } == true

    private fun tokenFor(row: MediaSubmissionRow): String? =
        if (owns(row)) session.getToken().takeIf { tokenOwner(it) == row.owner && owns(row) } else null

    private fun tokenOwner(token: String): String? = runCatching {
        val payload = token.trim().split('.')[1]
        val json = Base64.getUrlDecoder().decode(payload).decodeToString()
        Json.parseToJsonElement(json).jsonObject["sub"]?.jsonPrimitive?.content
    }.getOrNull()

    private suspend fun finish(row: MediaSubmissionRow, state: String, failure: String? = null) =
        dao.finish(row.id, row.owner, row.sessionId, row.createdAt, row.command, state, failure)

    private fun MediaSubmissionRow.sameAdmission(row: MediaSubmissionRow) =
        id == row.id && owner == row.owner && sessionId == row.sessionId &&
            createdAt == row.createdAt && command == row.command

    private suspend fun stillPending(row: MediaSubmissionRow): Boolean {
        val saved = dao.get(row.id) ?: return false
        return saved.state == "pending" && saved.sameAdmission(row)
    }

    private suspend fun retryOrFail(row: MediaSubmissionRow, attempt: Int, reason: StringResourceContent) =
        if (attempt < 7 || row.isMessage()) MediaWorkOutcome.Retry else {
            finish(row, "retryable", Json.encodeToString(reason))
            MediaWorkOutcome.Complete
        }

    private fun MediaSubmissionRow.isMessage(): Boolean {
        val command = Json.decodeFromString<StoredMediaSubmission>(command).command
        return command is MediaSubmissionCommand.PrivateAttachment || command is MediaSubmissionCommand.GroupAttachment
    }

    private suspend fun fail(row: MediaSubmissionRow, reason: StringResourceContent): MediaWorkOutcome {
        finish(row, "retryable", Json.encodeToString(reason))
        return MediaWorkOutcome.Complete
    }

    private fun directory(id: String): File = File(files, UUID.fromString(id).toString())

    private fun deleteFiles(id: String) { directory(id).deleteRecursively() }
}
