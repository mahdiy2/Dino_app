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
    private suspend fun checkedIdentity(): AccountPublicKey {
        val login = api.keyLogin()
        return api.currentKey().also { check(login === api.keyLogin()) }
    }

    suspend fun open(passphrase: String): AccountKeyRecord? = open(passphrase, checkedIdentity())

    suspend fun open(passphrase: String, identity: AccountPublicKey): AccountKeyRecord? {
        var unlockFailure: IllegalStateException? = null
        val login = api.keyLogin()
        val owner = api.keyOwner(identity.username)
        // Old slots may only be copied after proving possession of the current
        // server key. Never reuse an unverified legacy rotation for a new reset.
        val slots = listOf(rotationSlot(owner), owner, registrationSlot(identity.username),
            rotationSlot(identity.username), identity.username).distinct()
        for (slot in slots) {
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
                check(login === api.keyLogin() && owner == api.keyOwner(identity.username))
                if (slot == rotationSlot(owner) || slot == registrationSlot(identity.username)) {
                    promote(owner, passphrase, slot, verified, login)
                } else if (slot != owner || verified.publicKey != saved.publicKey) {
                    vault.write(owner, passphrase, verified)
                }
                check(login === api.keyLogin())
                return verified.copy(pendingRegistrationId = null, registrationNonce = null)
            }
        }
        check(login === api.keyLogin() && owner == api.keyOwner(identity.username))
        unlockFailure?.let { throw it }
        return null
    }

    suspend fun importBackup(passphrase: String, privateKey: String): AccountKeyRecord {
        val login = api.keyLogin()
        val identity = checkedIdentity()
        val owner = api.keyOwner(identity.username)
        if (!matches(identity.publicKey, privateKey)) throw AccountKeyBackupMismatchException()
        val record = AccountKeyRecord(privateKey, checkNotNull(identity.publicKey))
        check(login === api.keyLogin() && owner == api.keyOwner(identity.username))
        vault.write(owner, passphrase, record)
        check(login === api.keyLogin())
        return record
    }

    suspend fun prepareReset(passphrase: String): AccountKeyRecord {
        val login = api.keyLogin()
        val slot = rotationSlot(api.keyOwner(checkedIdentity().username))
        val saved = vault.read(slot, passphrase)
        val record = saved ?: generate()
        check(login === api.keyLogin())
        if (saved == null) vault.write(slot, passphrase, record)
        check(login === api.keyLogin())
        return record
    }

    suspend fun replaceKey(passphrase: String, password: String): AccountKeyRecord {
        val login = api.keyLogin()
        val identity = checkedIdentity()
        val owner = api.keyOwner(identity.username)
        val slot = rotationSlot(owner)
        val staged = checkNotNull(vault.read(slot, passphrase))
        if (!matches(identity.publicKey, staged.privateKey)) {
            check(login === api.keyLogin())
            api.rotate(password, staged.publicKey)
            check(matches(api.currentKey().publicKey, staged.privateKey)) { "The account key has not changed yet." }
        }
        check(login === api.keyLogin() && owner == api.keyOwner(identity.username))
        return promote(owner, passphrase, slot, staged, login)
    }

    suspend fun identity(): AccountPublicKey = checkedIdentity().let {
        it.copy(publicKey = it.publicKey?.takeIf(String::isNotBlank))
    }

    suspend fun previousDraftKey(owner: String, publicKey: String): String? {
        if (needsPassphrase || !owner.startsWith("acct:")) return null
        val login = api.keyLogin()
        val username = com.dino.message.corefeature.domain.session.wireUsername(owner)
        if (api.keyOwner(username) != owner) return null
        val record = vault.read(draftKeySlot(owner, publicKey), "") ?: return null
        return record.privateKey.takeIf {
            login === api.keyLogin() && api.keyOwner(username) == owner && record.publicKey == publicKey
        }
    }

    suspend fun localKey(username: String): AccountKeyRecord? {
        val login = api.keyLogin()
        val owner = api.keyOwner(username)
        return vault.read(owner, "").also {
            check(login === api.keyLogin() && owner == api.keyOwner(username))
        }
    }

    suspend fun usePhone(expected: AccountPublicKey, password: String): AccountKeyRecord {
        val login = api.keyLogin()
        val current = identity()
        check(current.username == expected.username)
        open("", current)?.let { return it }
        if (current.publicKey != expected.publicKey) throw ActiveMessagingKeyChanged()
        val slot = rotationSlot(api.keyOwner(current.username))
        val saved = vault.read(slot, "")
        val staged = (saved ?: generate()).copy(replacedOnPhone = true)
        check(login === api.keyLogin())
        if (staged != saved) vault.write(slot, "", staged)
        check(login === api.keyLogin())
        api.replace(expected.publicKey, password, staged.publicKey)
        val committed = api.currentKey()
        check(login === api.keyLogin() && committed.username == current.username)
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
        val login = api.keyLogin()
        val slot = registrationSlot(username)
        val record = checkNotNull(vault.read(slot, ""))
        check(login === api.keyLogin())
        val identity = checkedIdentity()
        check(identity.username == username && matches(identity.publicKey, record.privateKey)) {
            "The account key does not match the staged registration."
        }
        return promote(api.keyOwner(username), "", slot, record, login).also {
            clearRegistrationCheckpoint(username)
            check(login === api.keyLogin())
        }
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
        account: String, passphrase: String, slot: String, record: AccountKeyRecord, login: Any,
    ): AccountKeyRecord = record.copy(pendingRegistrationId = null, registrationNonce = null).also {
        check(login === api.keyLogin())
        vault.write(account, passphrase, it)
        check(login === api.keyLogin())
        vault.remove(slot)
        check(login === api.keyLogin())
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
