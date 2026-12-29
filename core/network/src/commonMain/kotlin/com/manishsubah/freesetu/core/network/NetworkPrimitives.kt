package com.manishsubah.freesetu.core.network

internal expect class NetworkLock() {
    fun <T> withLock(block: () -> T): T
}

internal expect fun runBriefly(timeoutMillis: Long, block: () -> Unit)

internal expect fun secureRandomBytes(size: Int): ByteArray
internal expect fun secureEquals(left: ByteArray, right: ByteArray): Boolean

internal expect class Sha256() {
    fun update(bytes: ByteArray, length: Int)
    fun finish(): ByteArray
}

internal fun sha256(bytes: ByteArray): ByteArray = Sha256().run {
    update(bytes, bytes.size)
    finish()
}

internal fun ByteArray.toHex(): String = toHexString()

internal fun randomHex(bytes: Int): String = secureRandomBytes(bytes).toHex()
