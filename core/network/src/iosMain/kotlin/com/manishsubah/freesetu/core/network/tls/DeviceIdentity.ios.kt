@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.network.secureRandomBytes
import com.manishsubah.freesetu.core.network.sha256
import com.manishsubah.freesetu.core.network.toHex
import kotlinx.cinterop.*
import platform.CoreFoundation.*
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.timeZoneForSecondsFromGMT
import platform.Security.*

private const val KEY_TAG = "com.manishsubah.freesetu.tls.p256"
private const val DAY_SECONDS = 86_400.0

actual class DeviceIdentity internal constructor(
    internal val identity: sec_identity_t,
    actual val fingerprint: KeyFingerprint,
)

/** Security owns the P-256 private key. Only the public key and a signed certificate leave the Keychain. */
fun iosKeychainIdentity(): DeviceIdentity = withCfData(KEY_TAG.encodeToByteArray()) { tag ->
    val privateKey = loadKey(tag) ?: createKey(tag)
    try {
        val publicKey = checkNotNull(SecKeyCopyPublicKey(privateKey))
        val spki = try {
            checkNotNull(subjectPublicKeyInfo(publicKey))
        } finally {
            CFRelease(publicKey)
        }
        val certificate = withCfData(certificateDer(privateKey, spki)) {
            checkNotNull(SecCertificateCreateWithData(null, it))
        }
        try {
            val identity = checkNotNull(SecIdentityCreate(null, certificate, privateKey))
            try {
                DeviceIdentity(checkNotNull(sec_identity_create(identity)), KeyFingerprint(sha256(spki).toHex()))
            } finally {
                CFRelease(identity)
            }
        } finally {
            CFRelease(certificate)
        }
    } finally {
        CFRelease(privateKey)
    }
}

private fun loadKey(tag: CFDataRef): SecKeyRef? = withDictionary(
    kSecClass to kSecClassKey,
    kSecAttrApplicationTag to tag,
    kSecAttrKeyClass to kSecAttrKeyClassPrivate,
    kSecAttrKeyType to kSecAttrKeyTypeECSECPrimeRandom,
    kSecReturnRef to kCFBooleanTrue,
) { query ->
    memScoped {
        val result = alloc<CFTypeRefVar>()
        val status = SecItemCopyMatching(query, result.ptr)
        when (status) {
            errSecSuccess -> checkNotNull(result.value).reinterpret()
            errSecItemNotFound -> null
            else -> error("The device key is unavailable")
        }
    }
}

private fun createKey(tag: CFDataRef): SecKeyRef = memScoped {
    val bits = alloc<IntVar>().apply { value = 256 }
    val size = checkNotNull(CFNumberCreate(null, kCFNumberIntType, bits.ptr))
    try {
        withDictionary(
            kSecAttrIsPermanent to kCFBooleanTrue,
            kSecAttrApplicationTag to tag,
            kSecAttrAccessible to kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ) { attributes ->
            withDictionary(
                kSecAttrKeyType to kSecAttrKeyTypeECSECPrimeRandom,
                kSecAttrKeySizeInBits to size,
                kSecPrivateKeyAttrs to attributes,
            ) { parameters ->
                SecKeyCreateRandomKey(parameters, null) ?: checkNotNull(loadKey(tag))
            }
        }
    } finally {
        CFRelease(size)
    }
}

/** Same X.509 SubjectPublicKeyInfo encoding as the Android and desktop P-256 identities. */
private fun subjectPublicKeyInfo(key: SecKeyRef): ByteArray? {
    val attributes = SecKeyCopyAttributes(key) ?: return null
    val isEc = try {
        val type = CFDictionaryGetValue(attributes, kSecAttrKeyType)
        type != null && CFStringCompare(type.reinterpret(), kSecAttrKeyTypeECSECPrimeRandom, 0u) == 0L
    } finally {
        CFRelease(attributes)
    }
    if (!isEc) return null
    val external = SecKeyCopyExternalRepresentation(key, null) ?: return null
    val point = try {
        external.bytes()
    } finally {
        CFRelease(external)
    }
    if (point.size != 65 || point[0] != 4.toByte()) return null
    val p256Algorithm = "301306072a8648ce3d020106082a8648ce3d030107".hexToByteArray()
    return sequence(p256Algorithm, der(0x03, byteArrayOf(0) + point))
}

internal fun peerFingerprint(certificate: SecCertificateRef): KeyFingerprint? {
    val key = SecCertificateCopyKey(certificate) ?: return null
    return try {
        subjectPublicKeyInfo(key)?.let { KeyFingerprint(sha256(it).toHex()) }
    } finally {
        CFRelease(key)
    }
}

/** Encode the fixed X.509 fields. Security performs the signature with the Keychain key. */
private fun certificateDer(privateKey: SecKeyRef, spki: ByteArray): ByteArray {
    val signatureAlgorithm = "300a06082a8648ce3d040302".hexToByteArray()
    val commonName = sequence(der(0x31, sequence("0603550403".hexToByteArray(), der(0x0c, "Free Setu".encodeToByteArray()))))
    val serial = secureRandomBytes(16).also { it[0] = ((it[0].toInt() and 0x3f) or 0x40).toByte() }
    val validity = sequence(certificateTime(-DAY_SECONDS), certificateTime(DAY_SECONDS * 365 * 30))
    val body = sequence(
        der(0xa0, der(0x02, byteArrayOf(2))),
        der(0x02, serial),
        signatureAlgorithm,
        commonName,
        validity,
        commonName,
        spki,
    )
    val signature = withCfData(body) { data ->
        val signed = checkNotNull(SecKeyCreateSignature(privateKey, kSecKeyAlgorithmECDSASignatureMessageX962SHA256, data, null))
        try {
            signed.bytes()
        } finally {
            CFRelease(signed)
        }
    }
    return sequence(body, signatureAlgorithm, der(0x03, byteArrayOf(0) + signature))
}

private fun certificateTime(offset: Double): ByteArray {
    val formatter = NSDateFormatter().apply {
        locale = NSLocale(localeIdentifier = "en_US_POSIX")
        timeZone = NSTimeZone.timeZoneForSecondsFromGMT(0)
        dateFormat = "yyyyMMddHHmmss'Z'"
    }
    val time = formatter.stringFromDate(NSDate.dateWithTimeIntervalSinceNow(offset))
    return if (time.take(4).toInt() < 2050) der(0x17, time.drop(2).encodeToByteArray())
    else der(0x18, time.encodeToByteArray())
}

private fun sequence(vararg parts: ByteArray) = der(0x30, parts.fold(byteArrayOf(), ByteArray::plus))

private fun der(tag: Int, bytes: ByteArray): ByteArray {
    val length = when {
        bytes.size < 128 -> byteArrayOf(bytes.size.toByte())
        bytes.size < 256 -> byteArrayOf(0x81.toByte(), bytes.size.toByte())
        else -> byteArrayOf(0x82.toByte(), (bytes.size shr 8).toByte(), bytes.size.toByte())
    }
    return byteArrayOf(tag.toByte()) + length + bytes
}

private fun <T> withCfData(bytes: ByteArray, use: (CFDataRef) -> T): T = bytes.usePinned {
    val data = checkNotNull(CFDataCreate(null, it.addressOf(0).reinterpret(), bytes.size.toLong()))
    try {
        use(data)
    } finally {
        CFRelease(data)
    }
}

private fun CFDataRef.bytes() = checkNotNull(CFDataGetBytePtr(this)).readBytes(CFDataGetLength(this).toInt())

private fun <T> withDictionary(
    vararg pairs: Pair<COpaquePointer?, COpaquePointer?>,
    use: (CFDictionaryRef) -> T,
): T {
    val dictionary = checkNotNull(CFDictionaryCreateMutable(null, pairs.size.toLong(), null, null))
    try {
        pairs.forEach { (key, value) -> CFDictionarySetValue(dictionary, key, value) }
        return use(dictionary)
    } finally {
        CFRelease(dictionary)
    }
}
