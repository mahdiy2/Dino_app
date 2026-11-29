package com.dino.message.corefeature.data.spref

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFDataGetTypeID
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFGetTypeID
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.SecItemUpdate
import platform.Security.errSecDuplicateItem
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

@OptIn(ExperimentalForeignApi::class)
class IosKeychainSecureKeyValueStore(
    private val service: String = DEFAULT_SERVICE,
) : SecureKeyValueStore {
    override fun putString(key: String, value: String) = putEncoded(key, STRING_PREFIX + value)

    override fun getString(key: String, defaultValue: String?): String? =
        getEncoded(key)?.takeIf { it.startsWith(STRING_PREFIX) }?.removePrefix(STRING_PREFIX)
            ?: defaultValue

    override fun putBoolean(key: String, value: Boolean) = putEncoded(key, BOOLEAN_PREFIX + value)

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        getEncoded(key)?.takeIf { it.startsWith(BOOLEAN_PREFIX) }
            ?.removePrefix(BOOLEAN_PREFIX)
            ?.toBooleanStrictOrNull()
            ?: defaultValue

    override fun putLong(key: String, value: Long) = putEncoded(key, LONG_PREFIX + value)

    override fun getLong(key: String, defaultValue: Long): Long =
        getEncoded(key)?.takeIf { it.startsWith(LONG_PREFIX) }
            ?.removePrefix(LONG_PREFIX)
            ?.toLongOrNull()
            ?: defaultValue

    override fun remove(key: String): SecureKeyValueStore {
        withQuery(key) { requireStatus(SecItemDelete(it), allowNotFound = true) }
        return this
    }

    override fun clear() {
        withQuery(key = null) { requireStatus(SecItemDelete(it), allowNotFound = true) }
    }

    override fun apply() = Unit

    private fun putEncoded(key: String, value: String) {
        val bytes = value.encodeToByteArray()
        val data = bytes.usePinned { pinned ->
            checkNotNull(CFDataCreate(null, pinned.addressOf(0).reinterpret(), bytes.size.toLong()))
        }
        try {
            withQuery(key) { query ->
                CFDictionarySetValue(query, kSecValueData, data)
                CFDictionarySetValue(query, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
                val status = SecItemAdd(query, null)
                if (status != errSecDuplicateItem) {
                    requireStatus(status)
                } else {
                    withQuery(key) { match ->
                        withDictionary { update ->
                            CFDictionarySetValue(update, kSecValueData, data)
                            requireStatus(SecItemUpdate(match, update))
                        }
                    }
                }
            }
        } finally {
            CFRelease(data)
        }
    }

    private fun getEncoded(key: String): String? = withQuery(key) { query ->
        CFDictionarySetValue(query, kSecReturnData, kCFBooleanTrue)
        CFDictionarySetValue(query, kSecMatchLimit, kSecMatchLimitOne)
        memScoped {
            val result = alloc<CFTypeRefVar>()
            val status = SecItemCopyMatching(query, result.ptr)
            if (status == errSecItemNotFound) return@memScoped null
            requireStatus(status)
            val value = checkNotNull(result.value)
            try {
                check(CFGetTypeID(value) == CFDataGetTypeID()) { "Keychain returned an invalid value" }
                val data: CFDataRef = value.reinterpret()
                ByteArray(CFDataGetLength(data).toInt()).also { bytes ->
                    if (bytes.isNotEmpty()) bytes.usePinned { pinned ->
                        platform.posix.memcpy(pinned.addressOf(0), CFDataGetBytePtr(data), bytes.size.toULong())
                    }
                }.decodeToString()
            } finally {
                CFRelease(value)
            }
        }
    }

    private inline fun <T> withQuery(key: String?, run: (CFMutableDictionaryRef) -> T): T =
        withDictionary { query ->
            CFDictionarySetValue(query, kSecClass, kSecClassGenericPassword)
            putQueryString(query, kSecAttrService, service)
            if (key != null) putQueryString(query, kSecAttrAccount, key)
            run(query)
        }

    private fun putQueryString(query: CFMutableDictionaryRef, key: CFStringRef?, value: String) {
        val string = checkNotNull(CFStringCreateWithCString(null, value, kCFStringEncodingUTF8))
        try {
            CFDictionarySetValue(query, key, string)
        } finally {
            CFRelease(string)
        }
    }

    private inline fun <T> withDictionary(run: (CFMutableDictionaryRef) -> T): T {
        val dictionary = checkNotNull(
            CFDictionaryCreateMutable(null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr),
        )
        try {
            return run(dictionary)
        } finally {
            CFRelease(dictionary)
        }
    }

    private fun requireStatus(status: Int, allowNotFound: Boolean = false) {
        if (status == errSecSuccess || (allowNotFound && status == errSecItemNotFound)) return
        error("Keychain operation failed with status $status")
    }

    private companion object {
        const val DEFAULT_SERVICE = "com.sec.message.secure"
        const val STRING_PREFIX = "s:"
        const val BOOLEAN_PREFIX = "b:"
        const val LONG_PREFIX = "l:"
    }
}
