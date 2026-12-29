package com.manishsubah.freesetu.core.network.pairing

import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.network.tls.closingOnFailure
import com.manishsubah.freesetu.core.protocol.FrameHeader
import com.manishsubah.freesetu.core.protocol.PairingCodec
import com.manishsubah.freesetu.core.protocol.PairingMessage
import com.manishsubah.freesetu.core.protocol.ProtocolException
import com.manishsubah.freesetu.core.network.tls.readFully
import com.manishsubah.freesetu.core.domain.FileIOException as IOException
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withTimeoutOrNull

internal fun SecureConnection.send(message: PairingMessage) = output.write(PairingCodec.encode(message))

/** For the last message. The decision is made, and a device that has left does not change it. */
internal fun SecureConnection.sendIfConnected(message: PairingMessage) {
    try {
        send(message)
    } catch (_: IOException) {
        // Nobody is there to read it.
    }
}

/** Runs blocking [block], and drops the connection when it takes longer than [limit]. */
internal suspend fun <T : Any> SecureConnection.within(
    limit: Duration,
    ioDispatcher: CoroutineDispatcher,
    block: () -> T,
): T? = withTimeoutOrNull(limit) { closingOnFailure(AutoCloseable(::abort), ioDispatcher) { block() } }

/** Like [receivePairingMessage], but can be cancelled. That also drops the connection. */
internal suspend fun SecureConnection.awaitPairingMessage(ioDispatcher: CoroutineDispatcher): PairingMessage =
    closingOnFailure(AutoCloseable(::abort), ioDispatcher) { receivePairingMessage() }

/** Throws an IOException when the connection is lost, and also when the other device sends anything else. */
internal fun SecureConnection.receivePairingMessage(): PairingMessage {
    val input = input
    return try {
        val header = FrameHeader.read(ByteArray(FrameHeader.SIZE).also { input.readFully(it) })
        if (header.isFileData) throw ProtocolException("This connection can only pair")
        PairingCodec.decode(header, ByteArray(header.length).also { input.readFully(it) })
    } catch (e: ProtocolException) {
        throw IOException(e)
    }
}
