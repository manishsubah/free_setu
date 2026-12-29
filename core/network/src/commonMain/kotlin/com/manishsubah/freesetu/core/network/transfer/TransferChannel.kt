package com.manishsubah.freesetu.core.network.transfer

import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.protocol.Cancel
import com.manishsubah.freesetu.core.protocol.FrameHeader
import com.manishsubah.freesetu.core.protocol.Message
import com.manishsubah.freesetu.core.protocol.MessageCodec
import com.manishsubah.freesetu.core.protocol.ProtocolException
import com.manishsubah.freesetu.core.protocol.Side
import com.manishsubah.freesetu.core.protocol.TransferState
import com.manishsubah.freesetu.core.protocol.after
import com.manishsubah.freesetu.core.protocol.afterFileData
import com.manishsubah.freesetu.core.network.tls.readFully
import com.manishsubah.freesetu.core.domain.FileIOException as IOException
import com.manishsubah.freesetu.core.network.NetworkLock
import com.manishsubah.freesetu.core.network.runBriefly

internal const val CHUNK_SIZE = FrameHeader.MAX_DATA_LENGTH
private const val CANCEL_TIMEOUT_MILLIS = 500L

internal sealed interface Incoming {
    class Control(val message: Message) : Incoming

    /** [bytes] is used again for the next data, so read it before receiving more. */
    class Data(val bytes: ByteArray, val length: Int) : Incoming
}

/**
 * Sends and receives the messages of one transfer, and checks each one against the rules.
 *
 * Every problem is an IOException, whether the connection was lost or the other device broke the rules. Both mean
 * the same: this connection is over.
 */
internal class TransferChannel(private val connection: SecureConnection, private val ownSide: Side) {

    private val otherSide = if (ownSide == Side.Sender) Side.Receiver else Side.Sender
    private val input = connection.input
    private val received by lazy { ByteArray(CHUNK_SIZE) }
    private val outgoing by lazy { ByteArray(FrameHeader.SIZE + CHUNK_SIZE) }

    /** Protects [state] and keeps frames whole, because one thread sends while another one receives or cancels. */
    private val lock = NetworkLock()
    private var state: TransferState = TransferState.BeforeOffer

    fun send(message: Message) = checked {
        val frame = MessageCodec.encode(message)
        lock.withLock {
            state = state.after(message, ownSide)
            connection.output.write(frame)
        }
    }

    fun sendData(bytes: ByteArray, length: Int) = checked {
        // Header and data in one write, so they do not travel as two TLS records.
        FrameHeader.forFileData(length).toBytes().copyInto(outgoing)
        bytes.copyInto(outgoing, destinationOffset = FrameHeader.SIZE, endIndex = length)
        lock.withLock {
            state = state.afterFileData(length)
            connection.output.write(outgoing, 0, FrameHeader.SIZE + length)
        }
    }

    fun receive(): Incoming = receive(firstByte = input.read().also { if (it < 0) throw IOException("Connection closed") })

    fun receiveMessage(): Message = when (val incoming = receive()) {
        is Incoming.Control -> incoming.message
        is Incoming.Data -> throw IOException("Expected a message")
    }

    /** Returns null when the other device closed the connection without sending anything. */
    fun receiveMessageOrNull(): Message? {
        val firstByte = connection.input.read()
        if (firstByte == -1) return null
        return (receive(firstByte) as? Incoming.Control)?.message
    }

    /**
     * Tells the other device that the user stopped on purpose.
     *
     * A device that no longer reads would block the message forever, so this gives up quickly. The connection must
     * be closed right after it, which also ends the thread.
     */
    fun cancel() = runBriefly(CANCEL_TIMEOUT_MILLIS) {
        try {
            send(Cancel)
        } catch (_: IOException) {
            // The transfer or the connection has already ended.
        }
    }

    /**
     * Throws away what still arrives, until the other device closes the connection. Closing first, with unread data,
     * would reset the connection, and then a message that we have just sent can get lost.
     */
    fun skipUntilClosed() {
        try {
            do {
                val count = connection.input.read(received)
            } while (count != -1)
        } catch (_: IOException) {
            // Closed as well, only less politely.
        }
    }

    private fun receive(firstByte: Int): Incoming = checked {
        val headerBytes = ByteArray(FrameHeader.SIZE)
        headerBytes[0] = firstByte.toByte()
        input.readFully(headerBytes, 1, FrameHeader.SIZE - 1)
        val header = FrameHeader.read(headerBytes)
        if (header.isFileData) {
            lock.withLock { state = state.afterFileData(header.length) }
            input.readFully(received, 0, header.length)
            Incoming.Data(received, header.length)
        } else {
            val message = MessageCodec.decode(header, ByteArray(header.length).also { input.readFully(it) })
            lock.withLock { state = state.after(message, otherSide) }
            Incoming.Control(message)
        }
    }

    private inline fun <T> checked(block: () -> T): T = try {
        block()
    } catch (e: ProtocolException) {
        throw IOException(e)
    }
}
