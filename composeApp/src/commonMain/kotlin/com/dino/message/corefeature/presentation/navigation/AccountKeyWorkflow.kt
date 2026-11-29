package com.dino.message.corefeature.presentation.navigation

import com.dino.message.authfeature.data.remote.dto.RegisterStartRequest
import com.dino.message.authfeature.domain.util.RegistrationConfirmation
import com.dino.message.authfeature.domain.model.AccountKeyRecord
import com.dino.message.authfeature.domain.model.AccountKeyVault
import com.dino.message.corefeature.data.spref.SecureKeyValueStore
import com.dino.message.corefeature.domain.crypto.MessageCrypto
import com.dino.message.corefeature.domain.crypto.RsaPrivateKey
import com.dino.message.corefeature.data.remote.util.CommonUuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class AccountKeyWorkflow(
    private val vault: AccountKeyVault,
    private val api: AccountKeyApi,
    private val registration: ShellRegistrationApi?,
    private val crypto: MessageCrypto,
    val needsPassphrase: Boolean,
    private val registrationCheckpoint: SecureKeyValueStore? = null,
) {
    suspend fun open(passphrase: String): AccountKeyRecord? = open(passphrase, api.currentKey())

    suspend fun open(passphrase: String, identity: AccountPublicKey): AccountKeyRecord? {
        var unlockFailure: IllegalStateException? = null
        for (slot in listOf(rotationSlot(identity.username), registrationSlot(identity.username), identity.username)) {
            val saved = try {
                vault.read(slot, passphrase)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: IllegalStateException) {
                unlockFailure = error
                continue
            } ?: continue
            if (matches(identity.publicKey, saved.privateKey)) {
                val verified = saved.copy(publicKey = checkNotNull(identity.publicKey))
                if (slot != identity.username) {
                    promote(identity.username, passphrase, slot, verified)
                } else if (verified.publicKey != saved.publicKey) {
                    vault.write(identity.username, passphrase, verified)
                }
                return verified.copy(pendingRegistrationId = null, registrationNonce = null)
            }
        }
        unlockFailure?.let { throw it }
        return null
    }

    suspend fun importBackup(passphrase: String, privateKey: String): AccountKeyRecord {
        val identity = api.currentKey()
        if (!matches(identity.publicKey, privateKey)) throw AccountKeyBackupMismatchException()
        val record = AccountKeyRecord(privateKey, checkNotNull(identity.publicKey))
        vault.write(identity.username, passphrase, record)
        return record
    }

    suspend fun prepareReset(passphrase: String): AccountKeyRecord {
        val slot = rotationSlot(api.currentKey().username)
        return vault.read(slot, passphrase) ?: generate().also { vault.write(slot, passphrase, it) }
    }

    suspend fun replaceKey(passphrase: String, password: String): AccountKeyRecord {
        val identity = api.currentKey()
        val slot = rotationSlot(identity.username)
        val staged = checkNotNull(vault.read(slot, passphrase))
        if (!matches(identity.publicKey, staged.privateKey)) {
            api.rotate(password, staged.publicKey)
            check(matches(api.currentKey().publicKey, staged.privateKey)) { "The account key has not changed yet." }
        }
        return promote(identity.username, passphrase, slot, staged)
    }

    suspend fun identity(): AccountPublicKey = api.currentKey().let {
        it.copy(publicKey = it.publicKey?.takeIf(String::isNotBlank))
    }

    suspend fun localKey(username: String): AccountKeyRecord? = vault.read(username, "")

    suspend fun usePhone(expected: AccountPublicKey, password: String): AccountKeyRecord {
        val current = identity()
        check(current.username == expected.username)
        open("", current)?.let { return it }
        if (current.publicKey != expected.publicKey) throw ActiveMessagingKeyChanged()
        val slot = rotationSlot(current.username)
        val saved = vault.read(slot, "")
        val staged = (saved ?: generate()).copy(replacedOnPhone = true)
        if (staged != saved) vault.write(slot, "", staged)
        api.replace(expected.publicKey, password, staged.publicKey)
        val committed = api.currentKey()
        check(committed.username == current.username)
        return open("", committed) ?: throw ActiveMessagingKeyChanged()
    }

    suspend fun pendingRegistration(): PendingRegistration? {
        val username = withContext(Dispatchers.Default) {
            registrationCheckpoint?.getString(PENDING_REGISTRATION_ACCOUNT)
        } ?: return null
        val record = vault.read(registrationSlot(username), "") ?: return null
        return PendingRegistration(username, record)
    }

    suspend fun finishRegistration(username: String): AccountKeyRecord {
        val slot = registrationSlot(username)
        val record = checkNotNull(vault.read(slot, ""))
        val identity = api.currentKey()
        check(identity.username == username && matches(identity.publicKey, record.privateKey)) {
            "The account key does not match the staged registration."
        }
        return promote(username, "", slot, record).also { clearRegistrationCheckpoint(username) }
    }

    suspend fun discardRegistration(username: String) {
        vault.remove(registrationSlot(username))
        clearRegistrationCheckpoint(username)
    }

    private suspend fun clearRegistrationCheckpoint(username: String) = withContext(Dispatchers.Default) {
        val checkpoint = registrationCheckpoint ?: return@withContext
        if (checkpoint.getString(PENDING_REGISTRATION_ACCOUNT) == username) {
            checkpoint.remove(PENDING_REGISTRATION_ACCOUNT).apply()
        }
    }

    suspend fun beginRegistration(username: String, password: String, passphrase: String, referralCode: String?): AccountKeyRecord {
        val slot = registrationSlot(username)
        val staged = vault.read(slot, passphrase) ?: generate().copy(
            registrationNonce = CommonUuid.randomUuidString(),
        ).also { vault.write(slot, passphrase, it) }
        withContext(Dispatchers.Default) {
            registrationCheckpoint?.putStringsDurably(mapOf(PENDING_REGISTRATION_ACCOUNT to username))
        }
        if (staged.pendingRegistrationId != null) return staged
        val id = checkNotNull(registration).start(RegisterStartRequest(username, password, staged.publicKey, checkNotNull(staged.registrationNonce), referral_code = referralCode))
        return staged.copy(pendingRegistrationId = id).also { vault.write(slot, passphrase, it) }
    }

    suspend fun confirmRegistration(username: String, passphrase: String): Int {
        val record = checkNotNull(vault.read(registrationSlot(username), passphrase))
        val status = checkNotNull(registration).confirm(checkNotNull(record.pendingRegistrationId))
        if (RegistrationConfirmation.fromStatus(status) == RegistrationConfirmation.Expired) {
            discardRegistration(username)
        }
        return status
    }

    private suspend fun promote(
        account: String, passphrase: String, slot: String, record: AccountKeyRecord,
    ): AccountKeyRecord = record.copy(pendingRegistrationId = null, registrationNonce = null).also {
        vault.write(account, passphrase, it)
        vault.remove(slot)
    }

    private suspend fun generate() = crypto.generateRsaKeyPair().let {
        AccountKeyRecord(it.privateKeyBase64, it.publicKeyBase64)
    }

    private suspend fun matches(publicKey: String?, privateKey: String): Boolean =
        publicKey != null && verifiedBackup(crypto, publicKey, privateKey) != null

    private fun rotationSlot(account: String) = "rotation:$account"
    private fun registrationSlot(account: String) = "registration:$account"

    private companion object {
        const val PENDING_REGISTRATION_ACCOUNT = "mobile_pending_registration_account"
    }
}

internal class AccountKeyBackupMismatchException : IllegalStateException("This backup does not match the account key.")

internal data class PendingRegistration(val username: String, val key: AccountKeyRecord)

internal suspend fun verifiedBackup(
    crypto: MessageCrypto,
    publicKey: String,
    privateKey: String,
): RsaPrivateKey? {
    return try {
        val decoded = crypto.decodePrivateKey(privateKey)
        val challenge = CommonUuid.randomUuidString()
        val encrypted = crypto.encryptMessage(challenge, crypto.decodePublicKey(publicKey))
        if (crypto.decryptMessage(encrypted.encryptedMessage, encrypted.encryptedKey, decoded) == challenge) decoded else null
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        null
    }
}
