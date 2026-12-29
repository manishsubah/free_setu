package com.manishsubah.freesetu.core.network

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

internal actual class NetworkLock {
    private val lock = ReentrantLock()
    actual fun <T> withLock(block: () -> T): T = lock.withLock(block)
}

internal actual fun runBriefly(timeoutMillis: Long, block: () -> Unit) {
    thread(isDaemon = true, name = "transfer-cancel", block = block).join(timeoutMillis)
}

internal actual fun secureRandomBytes(size: Int): ByteArray = ByteArray(size).also(SecureRandom()::nextBytes)

internal actual fun secureEquals(left: ByteArray, right: ByteArray): Boolean = MessageDigest.isEqual(left, right)

internal actual class Sha256 {
    private val digest = MessageDigest.getInstance("SHA-256")
    actual fun update(bytes: ByteArray, length: Int) = digest.update(bytes, 0, length)
    actual fun finish(): ByteArray = digest.digest()
}
