package com.dino.message.corefeature.data.spref

import com.dino.message.corefeature.data.util.Constants
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SPrefManagerTest {
    @Test
    fun stablePartitionSurvivesRefreshKeyRotationAndRestartButNotNameReuse() {
        val store = RecordingSecureKeyValueStore()
        val session = SPrefManager(store)
        fun token(id: String, sub: String = "alice", type: String = "access"): String {
            val claims = """{"sub":"$sub","type":"$type","messaging_account":"$id"}"""
            return "header." + kotlin.io.encoding.Base64.UrlSafe.encode(claims.encodeToByteArray()) + ".signature"
        }
        session.setUsername("alice")
        val id = "a".repeat(64)
        session.setToken(token(id))
        session.setUserLogIn(true)
        val login = session.loginIdentity()
        val partition = "acct:$id:alice"
        assertEquals(partition, session.messagingAccount())
        session.setToken(token(id) + "2")
        session.saveKeyPair("rotated", "rotated")
        assertTrue(login === session.loginIdentity())
        assertEquals(partition, SPrefManager(store).messagingAccount())
        assertFalse(session.acceptRefreshedToken(token("b".repeat(64))))
        assertFalse(session.acceptRefreshedToken("opaque"))
        assertFalse(session.acceptRefreshedToken(token(id, type = "refresh")))
        assertTrue(session.acceptRefreshedToken(token(id) + "3"))
        assertEquals(partition, session.messagingAccount())
        session.setToken(token("b".repeat(64)))
        assertFalse(login === session.loginIdentity())
        assertFalse(partition == session.messagingAccount())
        for (invalid in listOf(token(""), token(id, "eve"), token(id, type = "refresh"), "a.b.c")) {
            session.setToken(invalid)
            assertNull(session.messagingAccount())
        }
        session.clearAuthSession()
        assertNull(session.messagingAccount())
    }

    @Test
    fun upgradeRequiresMatchingRefreshProofAndSurvivesRestart() {
        fun jwt(claims: String) = "header." + kotlin.io.encoding.Base64.UrlSafe.encode(claims.encodeToByteArray()) + ".signature"
        val id = "a".repeat(64)
        val account = "acct:$id:alice"
        for (proof in listOf("different", "original")) {
            val store = RecordingSecureKeyValueStore()
            val session = SPrefManager(store).apply {
                setUsername("alice")
                setToken(jwt("""{"sub":"alice","type":"access"}"""))
                setRefreshToken(jwt("""{"sub":"alice","type":"refresh","jti":"original"}"""))
                setUserLogIn(true)
            }
            val previous = checkNotNull(session.messagingAccount())
            val issued = jwt("""{"sub":"alice","type":"access","messaging_account":"$id","messaging_upgrade_from":"$proof"}""")
            assertEquals(proof == "original", session.verifiedReplacement(issued))
            assertTrue(session.acceptRefreshedToken(issued))
            val reopened = SPrefManager(store)
            assertEquals(previous.takeIf { proof == "original" }, reopened.upgradedLogins(account).singleOrNull())
            reopened.clearAuthSession()
            assertNull(reopened.upgradedLogins(account).singleOrNull())
        }
    }

    @Test
    fun verifiedPredecessorsIncludeOriginalSingleLinkAndSurviveAnotherLogin() {
        val store = RecordingSecureKeyValueStore()
        val account = "acct:${"a".repeat(64)}:alice"
        store.putString("upgrade:$account", "login:first:alice")
        store.rememberUpgrade(account, "login:second:alice")
        store.rememberUpgrade(account, "login:third:alice")
        store.rememberUpgrade(account, "login:second:alice")
        assertEquals(setOf("login:first:alice", "login:second:alice", "login:third:alice"), store.verifiedLogins(account))
        assertTrue(store.verifiedLogins("acct:${"b".repeat(64)}:alice").isEmpty())
    }

    @Test
    fun legacyLoginResumesOnlyWithinSavedSession() {
        val store = RecordingSecureKeyValueStore()
        fun login() = SPrefManager(store).apply {
            setUsername("alice")
            setToken("opaque")
            setUserLogIn(true)
        }
        val session = login()
        val first = checkNotNull(session.messagingAccount())
        assertTrue(first.startsWith("login:"))
        assertEquals(first, SPrefManager(store).messagingAccount())
        session.clearAuthSession()
        assertFalse(first == login().messagingAccount())
    }

    @Test
    fun preservesExistingKeysDefaultsAndPendingRegistrationFlow() {
        val store = RecordingSecureKeyValueStore()
        val manager = SPrefManager(store)

        assertEquals("", manager.getToken())
        assertEquals("", manager.getRefreshToken())
        assertFalse(manager.getUserLogIn())
        assertEquals(0L, manager.getPendingRegistrationExpiresAt())
        assertFalse(manager.hasPendingRegistration())

        manager.setToken("access")
        manager.setRefreshToken("refresh")
        manager.setUsername("alice")
        manager.setUserLogIn(true)
        manager.savePendingPrivateKey("private")
        manager.savePendingPublicKey("public")
        manager.savePendingRegistrationId("registration")
        manager.savePendingRegistrationUsername("pending-alice")
        manager.savePendingRegistrationNonce("nonce")
        manager.savePendingRegistrationExpiresAt(123L)
        manager.saveDeviceSyncUserId("sync-user")
        manager.saveDeviceSyncDeviceId("sync-device")
        manager.markThreadRefreshAfterPost()

        assertEquals("access", store.values[Constants.TOKEN_KEY])
        assertEquals("refresh", store.values[Constants.REFRESH_TOKEN_KEY])
        assertEquals("alice", store.values["USER_NAME"])
        assertEquals(true, store.values["USER_LOG_IN"])
        assertEquals("private", store.values["PENDING_PRIVATE_KEY"])
        assertEquals("public", store.values["PENDING_PUBLIC_KEY"])
        assertEquals("registration", store.values["PENDING_REGISTRATION_ID"])
        assertEquals("pending-alice", store.values["PENDING_REGISTRATION_USERNAME"])
        assertEquals("nonce", store.values["PENDING_REGISTRATION_NONCE"])
        assertEquals(123L, store.values["PENDING_REGISTRATION_EXPIRES_AT"])
        assertEquals("sync-user", store.values["device_sync_user_id"])
        assertEquals("sync-device", store.values["device_sync_device_id"])
        assertEquals(true, store.values["THREAD_REFRESH_AFTER_POST"])
        assertTrue(manager.hasPendingRegistration())
        assertTrue(manager.consumeThreadRefreshAfterPost())
        assertFalse(manager.consumeThreadRefreshAfterPost())

        manager.finalizePendingRegistration()
        assertEquals("private", manager.getPrivateKey())
        assertEquals("public", manager.getPublicKey())
        assertNull(manager.getPendingPrivateKey())
        assertNull(manager.getPendingPublicKey())
        assertNull(manager.getPendingRegistrationId())
        assertNull(manager.getPendingRegistrationUsername())
        assertNull(manager.getPendingRegistrationNonce())
        assertEquals(0L, manager.getPendingRegistrationExpiresAt())
    }

    @Test
    fun logoutPreservesLongTermKeysAndClearsSessionAndDeviceState() {
        val store = RecordingSecureKeyValueStore()
        val manager = SPrefManager(store)
        manager.savePrivateKey("private")
        manager.savePublicKey("public")
        manager.setToken("access")
        manager.setRefreshToken("refresh")
        manager.setUsername("alice")
        manager.setUserLogIn(true)
        manager.saveDeviceSyncUserId("user")
        manager.saveDeviceSyncDeviceId("device")

        manager.clearAuthSession()

        assertEquals("private", manager.getPrivateKey())
        assertEquals("public", manager.getPublicKey())
        assertEquals("", manager.getToken())
        assertEquals("", manager.getRefreshToken())
        assertNull(manager.getUsername())
        assertNull(manager.getDeviceSyncUserId())
        assertNull(manager.getDeviceSyncDeviceId())
        assertFalse(manager.getUserLogIn())
    }

    @Test
    fun clearAllRemovesLongTermAndSessionValues() {
        val store = RecordingSecureKeyValueStore()
        val manager = SPrefManager(store)
        manager.savePrivateKey("private")
        manager.savePublicKey("public")
        manager.setToken("access")
        manager.setRefreshToken("refresh")
        manager.setUserLogIn(true)

        manager.clearAll()

        assertTrue(store.values.isEmpty())
        assertNull(manager.getPrivateKey())
        assertNull(manager.getPublicKey())
        assertEquals("", manager.getToken())
        assertEquals("", manager.getRefreshToken())
        assertFalse(manager.getUserLogIn())
    }

    private class RecordingSecureKeyValueStore : SecureKeyValueStore {
        val values = mutableMapOf<String, Any>()
        override fun putString(key: String, value: String) { values[key] = value }
        override fun getString(key: String, defaultValue: String?): String? = values[key] as? String ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) { values[key] = value }
        override fun getBoolean(key: String, defaultValue: Boolean): Boolean = values[key] as? Boolean ?: defaultValue
        override fun putLong(key: String, value: Long) { values[key] = value }
        override fun getLong(key: String, defaultValue: Long): Long = values[key] as? Long ?: defaultValue
        override fun remove(key: String): SecureKeyValueStore = apply { values.remove(key) }
        override fun clear() { values.clear() }
        override fun apply() = Unit
    }
}
