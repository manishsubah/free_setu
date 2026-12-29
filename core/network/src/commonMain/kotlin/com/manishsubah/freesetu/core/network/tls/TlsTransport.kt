package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.FileIOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher

internal val IDLE_TIMEOUT = 30.seconds

expect class DeviceIdentity {
    val fingerprint: KeyFingerprint
}

expect abstract class WireInput {
    abstract fun read(): Int
    open fun read(buffer: ByteArray): Int
    open fun read(buffer: ByteArray, offset: Int, length: Int): Int
}

expect abstract class WireOutput {
    abstract fun write(value: Int)
    open fun write(buffer: ByteArray)
    open fun write(buffer: ByteArray, offset: Int, length: Int)
}

expect class SecureConnection : AutoCloseable {
    val peer: KeyFingerprint
    val input: WireInput
    val output: WireOutput
    internal val peerHost: String?
    internal var beforeAbort: () -> Unit
    internal fun setIdleTimeout(timeout: Duration)
    internal fun abort()
    override fun close()
}

internal fun WireInput.readFully(buffer: ByteArray, offset: Int = 0, length: Int = buffer.size) {
    var received = 0
    while (received < length) {
        val count = read(buffer, offset + received, length - received)
        if (count <= 0) throw FileIOException("Connection closed")
        received += count
    }
}

internal interface ListeningServer : AutoCloseable {
    val port: Int
    suspend fun serve(onConnection: suspend (SecureConnection) -> Unit)
}

internal expect fun listenTls(
    port: Int,
    identity: DeviceIdentity,
    isTrusted: (KeyFingerprint) -> Boolean,
    dispatcher: CoroutineDispatcher,
): ListeningServer

internal expect suspend fun connectTls(
    address: PeerAddress,
    identity: DeviceIdentity,
    trustedPeer: KeyFingerprint?,
    dispatcher: CoroutineDispatcher,
    timeout: Duration,
): ConnectionResult

internal expect fun localAddresses(): List<String>
