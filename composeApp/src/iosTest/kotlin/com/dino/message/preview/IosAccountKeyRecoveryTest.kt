package com.dino.message.preview

import com.dino.message.authfeature.domain.model.AccountKeyRecord
import com.dino.message.authfeature.domain.model.AccountKeyVault
import com.dino.message.corefeature.data.crypto.createPlatformMessageCrypto
import com.dino.message.corefeature.data.remote.createAppHttpClient
import com.dino.message.corefeature.presentation.navigation.AccountKeyApi
import com.dino.message.corefeature.presentation.navigation.AccountKeyBackupMismatchException
import com.dino.message.corefeature.presentation.navigation.AccountKeyWorkflow
import com.dino.message.corefeature.presentation.navigation.AccountPublicKey
import com.dino.message.corefeature.presentation.navigation.ShellRegistrationApi
import io.ktor.client.engine.darwin.Darwin
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IosAccountKeyRecoveryTest {
    @Test
    fun rejectedBackupAndResetPreserveKeyAndInterruptedRotationRecovers() = runTest {
        val http = createAppHttpClient(Darwin, "http://127.0.0.1/")
        val crypto = createPlatformMessageCrypto()
        val registration = ShellRegistrationApi(http)
        val username = "fixture-account"
        val original = crypto.generateRsaKeyPair()
        var serverKey = original.publicKeyBase64
        val api = object : AccountKeyApi {
            override suspend fun currentKey() = AccountPublicKey(username, serverKey)
            override suspend fun rotate(password: String, publicKey: String) {
                check(password == "test-password")
                serverKey = publicKey
                error("Simulated connection loss after server rotation")
            }

            override suspend fun replace(expected: String?, password: String, publicKey: String) {
                check(expected == serverKey)
                rotate(password, publicKey)
            }
        }
        val records = mutableMapOf<String, AccountKeyRecord>()
        val vault = object : AccountKeyVault {
            override suspend fun exists(account: String) = account in records
            override suspend fun read(account: String, passphrase: String) = records[account]
            override suspend fun remove(account: String) {
                records.remove(account)
            }
            override suspend fun write(account: String, passphrase: String, record: AccountKeyRecord) {
                records[account] = record
            }
        }
        try {
            val workflow = AccountKeyWorkflow(vault, api, registration, crypto, needsPassphrase = false)
            val originalRecord = AccountKeyRecord(original.privateKeyBase64, original.publicKeyBase64)
            val wrongBackup = crypto.generateRsaKeyPair().privateKeyBase64
            vault.write(username, "", originalRecord)
            assertFailsWith<AccountKeyBackupMismatchException> { workflow.importBackup("", "invalid") }
            assertFailsWith<AccountKeyBackupMismatchException> { workflow.importBackup("", wrongBackup) }
            assertEquals(originalRecord, vault.read(username, ""))
            assertEquals(originalRecord, workflow.importBackup("", original.privateKeyBase64))

            val replacement = workflow.prepareReset("")
            assertNotEquals(originalRecord, replacement)
            assertFailsWith<IllegalStateException> { workflow.replaceKey("", "wrong") }
            assertEquals(originalRecord, workflow.open(""))

            assertFailsWith<IllegalStateException> { workflow.replaceKey("", "test-password") }
            val recovered = AccountKeyWorkflow(vault, api, registration, crypto, needsPassphrase = false)
            assertEquals(replacement, recovered.open(""))
            assertEquals(replacement, vault.read(username, ""))
            assertNull(vault.read("rotation:$username", ""))

            vault.remove(username)
            val expected = AccountPublicKey(username, serverKey)
            assertFailsWith<IllegalStateException> { recovered.usePhone(expected, "wrong") }
            assertEquals(expected.publicKey, serverKey)
            val staged = checkNotNull(vault.read("rotation:$username", ""))
            assertFailsWith<IllegalStateException> { recovered.usePhone(expected, "test-password") }
            assertEquals(staged.publicKey, serverKey)
            val resumed = recovered.usePhone(expected, "test-password")
            assertEquals(staged, resumed)
            assertTrue(resumed.replacedOnPhone)
            assertNull(vault.read("rotation:$username", ""))
        } finally {
            http.close()
        }
    }
}
