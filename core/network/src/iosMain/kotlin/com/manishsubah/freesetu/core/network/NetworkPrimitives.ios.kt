@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.manishsubah.freesetu.core.network

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readValue
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CC_SHA256_CTX
import platform.CoreCrypto.CC_SHA256_Final
import platform.CoreCrypto.CC_SHA256_Init
import platform.CoreCrypto.CC_SHA256_Update
import platform.Foundation.NSRecursiveLock
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.darwin.dispatch_time
import platform.posix.timingsafe_bcmp

internal actual class NetworkLock {
    private val lock = NSRecursiveLock()
    actual fun <T> withLock(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }
}

internal actual fun runBriefly(timeoutMillis: Long, block: () -> Unit) {
    val done = dispatch_semaphore_create(0)
    dispatch_async(dispatch_get_global_queue(0, 0u)) {
        try {
            block()
        } finally {
            dispatch_semaphore_signal(done)
        }
    }
    dispatch_semaphore_wait(done, dispatch_time(DISPATCH_TIME_NOW, timeoutMillis * 1_000_000))
}

internal actual fun secureRandomBytes(size: Int): ByteArray = ByteArray(size).also { bytes ->
    if (size > 0) bytes.usePinned {
        check(SecRandomCopyBytes(null, size.toULong(), it.addressOf(0)) == errSecSuccess)
    }
}

internal actual fun secureEquals(left: ByteArray, right: ByteArray): Boolean {
    if (left.size != right.size) return false
    if (left.isEmpty()) return true
    return left.usePinned { first ->
        right.usePinned { second ->
            timingsafe_bcmp(first.addressOf(0), second.addressOf(0), left.size.toULong()) == 0
        }
    }
}

internal actual class Sha256 {
    private var state = memScoped {
        val context = alloc<CC_SHA256_CTX>()
        check(CC_SHA256_Init(context.ptr) == 1)
        context.readValue()
    }

    actual fun update(bytes: ByteArray, length: Int) {
        require(length in 0..bytes.size)
        if (length == 0) return
        state = memScoped {
            val context = state.getPointer(this)
            bytes.usePinned { check(CC_SHA256_Update(context, it.addressOf(0), length.toUInt()) == 1) }
            context.pointed.readValue()
        }
    }

    actual fun finish(): ByteArray = memScoped {
        val context = state.getPointer(this)
        ByteArray(32).also { digest ->
            digest.usePinned { check(CC_SHA256_Final(it.addressOf(0).reinterpret(), context) == 1) }
        }
    }
}
