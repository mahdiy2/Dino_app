package com.dino.message.preview

import com.dino.message.corefeature.data.remote.createAppHttpClient
import com.dino.message.corefeature.data.crypto.createPlatformMessageCrypto
import com.dino.message.corefeature.presentation.navigation.AccountKeyWorkflow
import com.dino.message.corefeature.presentation.navigation.AccountKeyApi
import com.dino.message.corefeature.presentation.navigation.ShellRegistrationApi
import com.dino.message.corefeature.data.spref.DesktopEncryptedSecureKeyValueStore
import io.ktor.client.engine.cio.CIO
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first

class DesktopShellSessionTest {
    @Test
    fun keyOperationsRejectSameOwnerReloginDuringSuspension() = runTest {
        val directory = Files.createTempDirectory("login-fence").toFile()
        try {
            val store = DesktopEncryptedSecureKeyValueStore(directory.toPath())
            val base = SecureStoreAccountKeyVault(store)
            val owner = "acct:${"a".repeat(64)}:alice"
            val record = com.dino.message.authfeature.domain.model.AccountKeyRecord("fixture", "fixture")
            base.write(owner, "", record)
            base.write("rotation:$owner", "", record)
            var login = Any()
            var changeDuringStatus = false
            val api = object : AccountKeyApi {
                override fun keyLogin() = login
                override fun keyOwner(username: String) = owner
                override suspend fun currentKey(): com.dino.message.corefeature.presentation.navigation.AccountPublicKey {
                    if (changeDuringStatus) login = Any()
                    return com.dino.message.corefeature.presentation.navigation.AccountPublicKey("alice")
                }
                override suspend fun rotate(password: String, publicKey: String) = error("unexpected rotation")
            }
            val vault = object : com.dino.message.authfeature.domain.model.AccountKeyVault by base {
                override suspend fun read(account: String, passphrase: String) =
                    base.read(account, passphrase).also { login = Any() }
            }
            val workflow = AccountKeyWorkflow(vault, api, null, createPlatformMessageCrypto(), false)
            assertFailsWith<IllegalStateException> { workflow.localKey("alice") }
            assertFailsWith<IllegalStateException> { workflow.prepareReset("") }
            changeDuringStatus = true
            assertFailsWith<IllegalStateException> { workflow.identity() }
            assertTrue(base.read("rotation:$owner", "") == record)
        } finally {
            directory.deleteRecursively()
        }
        Unit
    }

    @Test
    fun signsInRestoresFromDiskAndClearsOnLogout() = runTest {
        val backend = System.getenv("DINO_SESSION_TEST_URL") ?: return@runTest
        val username = checkNotNull(System.getenv("DINO_SESSION_TEST_USERNAME"))
        val password = checkNotNull(System.getenv("DINO_SESSION_TEST_PASSWORD"))
        val directory = Files.createTempDirectory("desktop-shell-session").toFile()
        val http = createAppHttpClient(CIO, backend.trimEnd('/') + "/")
        try {
            val session = NativeShellSession(http, DesktopEncryptedSecureKeyValueStore(directory.toPath()))
            assertNull(session.restore())
            assertFailsWith<IllegalStateException> { session.signIn(username, "incorrect fixture password") }
            assertEquals(username, session.signIn(username, password))

            val reopened = NativeShellSession(http, DesktopEncryptedSecureKeyValueStore(directory.toPath()))
            assertEquals(username, reopened.restore())
            reopened.signOut()
            assertNull(session.restore())
        } finally {
            http.close()
            directory.deleteRecursively()
        }
    }

    @Test
    fun registersImportsAndReplacesKeysAgainstBackend() = runTest {
        val backend = System.getenv("DINO_SESSION_TEST_URL") ?: return@runTest
        val username = "task2-${java.util.UUID.randomUUID().toString().take(12)}"
        val password = "Disposable123!"
        val directory = Files.createTempDirectory("desktop-key-workflow").toFile()
        val http = createAppHttpClient(CIO, backend.trimEnd('/') + "/")
        try {
            val store = DesktopEncryptedSecureKeyValueStore(directory.toPath())
            val session = NativeShellSession(http, store)
            val crypto = createPlatformMessageCrypto()
            val vault = SecureStoreAccountKeyVault(store)
            val registration = ShellRegistrationApi(http)
            val workflow = AccountKeyWorkflow(vault, session, registration, crypto, needsPassphrase = false)
            val staged = workflow.beginRegistration(username, password, "", null)
            val reopened = AccountKeyWorkflow(vault, session, registration, crypto, needsPassphrase = false)
            assertEquals(staged, reopened.beginRegistration(username, password, "", null))
            assertTrue(reopened.confirmRegistration(username, "") in 200..299)
            assertEquals(username, session.signIn(username, password))
            assertEquals(staged.privateKey, reopened.open("")?.privateKey)

            assertFailsWith<IllegalStateException> { reopened.importBackup("", "invalid backup") }
            val replacement = reopened.prepareReset("")
            assertNotEquals(staged.privateKey, replacement.privateKey)
            assertFailsWith<IllegalStateException> { reopened.replaceKey("", "incorrect password") }
            assertEquals(staged.privateKey, reopened.open("")?.privateKey)
            assertEquals(replacement.privateKey, reopened.replaceKey("", password).privateKey)
            assertEquals(replacement.privateKey, reopened.importBackup("", replacement.privateKey).privateKey)

            val lostResponse = object : AccountKeyApi by session {
                override suspend fun rotate(password: String, publicKey: String) {
                    session.rotate(password, publicKey)
                    error("Simulated lost rotation response")
                }
            }
            val interrupted = AccountKeyWorkflow(vault, lostResponse, registration, crypto, needsPassphrase = false)
            val pending = interrupted.prepareReset("")
            assertFailsWith<IllegalStateException> { interrupted.replaceKey("", password) }
            assertEquals(pending.privateKey, reopened.open("")?.privateKey)
            session.signOut()
            assertNull(session.restore())

            val other = checkNotNull(System.getenv("DINO_SESSION_TEST_USERNAME"))
            assertEquals(other, session.signIn(other, checkNotNull(System.getenv("DINO_SESSION_TEST_PASSWORD"))))
            assertNull(reopened.open(""))
        } finally {
            http.close()
            directory.deleteRecursively()
        }
    }


    @Test
    fun restoredClaimCannotBeReplacedOrDowngradedAcrossRestart() = runTest {
        val directory = Files.createTempDirectory("partition-test").toFile()
        fun token(id: Char): String {
            val claims = """{"sub":"alice","messaging_account":"${id.toString().repeat(64)}"}"""
            return "h." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(claims.encodeToByteArray()) + ".s"
        }
        val access = java.util.concurrent.atomic.AtomicReference("legacy")
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/auth") { exchange ->
            val payload = """{"access_token":"${access.get()}","refresh_token":"saved"}""".encodeToByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        server.start()
        val http = createAppHttpClient(CIO, "http://127.0.0.1:${server.address.port}/")
        try {
            fun reopen() = NativeShellSession(http, DesktopEncryptedSecureKeyValueStore(directory.toPath()))
            val original = reopen()
            original.signIn("alice", "fixture")
            val previous = original.messagingAccount("alice")
            val vault = SecureStoreAccountKeyVault(DesktopEncryptedSecureKeyValueStore(directory.toPath()))
            val crypto = createPlatformMessageCrypto()
            val pair = crypto.generateRsaKeyPair()
            val record = com.dino.message.authfeature.domain.model.AccountKeyRecord(pair.privateKeyBase64, pair.publicKeyBase64)
            vault.write("alice", "", record)
            val restored = reopen()
            restored.restore()
            assertEquals(previous, restored.messagingAccount("alice"))
            val oldLogin = restored.featureLogin()
            val changed = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                restored.featureLogins.first { it !== oldLogin }
            }
            access.set(token('a'))
            restored.restore()
            assertTrue(oldLogin !== restored.featureLogin())
            assertTrue(changed.await() === restored.featureLogin())
            val upgraded = restored.featureLogin()
            restored.restore()
            assertTrue(upgraded === restored.featureLogin())
            val keys = AccountKeyWorkflow(vault, restored, null, crypto, false)
            assertNull(keys.localKey("alice"))
            val identity = com.dino.message.corefeature.presentation.navigation.AccountPublicKey("alice", record.publicKey)
            assertTrue(keys.open("", identity) == record)
            assertTrue(keys.localKey("alice") == record)
            assertTrue(vault.read("alice", "") == record)
            val other = reopen()
            access.set(token('b'))
            other.signIn("alice", "fixture")
            assertNull(AccountKeyWorkflow(vault, other, null, crypto, false).localKey("alice"))
            access.set(token('a'))
            original.signIn("alice", "fixture")
            assertNotEquals(previous, restored.messagingAccount("alice"))
            for (wrong in listOf(token('b'), "legacy")) {
                access.set(wrong)
                val stale = reopen()
                assertFailsWith<com.dino.message.corefeature.presentation.navigation.ShellSessionExpiredException> {
                    stale.restore()
                }
                assertNull(stale.currentAccount)
            }
            access.set(token('a'))
            assertEquals("alice", reopen().restore())
        } finally {
            http.close()
            server.stop(0)
            directory.deleteRecursively()
        }
    }

    @Test
    fun concurrentExpiredRequestsShareOneRefresh() = runTest {
        val directory = Files.createTempDirectory("desktop-session-refresh").toFile()
        val refreshes = java.util.concurrent.atomic.AtomicInteger()
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/auth") { exchange ->
            val (status, body) = when (exchange.requestURI.path) {
                "/api/auth/login" -> 200 to """{"access_token":"expired","refresh_token":"saved"}"""
                "/api/auth/refresh" -> {
                    refreshes.incrementAndGet()
                    200 to """{"access_token":"fresh"}"""
                }
                else -> if (exchange.requestHeaders.getFirst("Authorization") == "Bearer fresh") {
                    200 to """{"username":"alice","public_key":null}"""
                } else {
                    401 to "{}"
                }
            }
            val payload = body.encodeToByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        server.start()
        val http = createAppHttpClient(CIO, "http://127.0.0.1:${server.address.port}/")
        try {
            val session = NativeShellSession(http, DesktopEncryptedSecureKeyValueStore(directory.toPath()))
            session.signIn("alice", "fixture")
            kotlinx.coroutines.coroutineScope {
                List(8) { async { session.currentKey().username } }.forEach {
                    assertEquals("alice", it.await())
                }
            }
            assertEquals(1, refreshes.get())
            session.signIn("bob", "fixture")
            assertEquals("", session.featureAccessToken("alice"))
            assertFailsWith<com.dino.message.corefeature.presentation.navigation.ShellSessionExpiredException> {
                session.renewFeatureAccessToken("fresh", "alice")
            }
            assertEquals("expired", session.featureAccessToken("bob"))
            assertEquals(1, refreshes.get())
        } finally {
            http.close()
            server.stop(0)
            directory.deleteRecursively()
        }
    }

}
