package com.manishsubah.freesetu.core.network.pairing

import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.protocol.FrameHeader
import com.manishsubah.freesetu.core.protocol.PairingCodec
import com.manishsubah.freesetu.core.protocol.PairingMessage
import com.manishsubah.freesetu.core.protocol.ProtocolException
import java.io.DataInputStream
import java.io.IOException

internal fun SecureConnection.send(message: PairingMessage) = output.write(PairingCodec.encode(message))

/** Throws an IOException when the connection is lost, and also when the other device sends anything else. */
internal fun SecureConnection.receivePairingMessage(): PairingMessage {
    val input = DataInputStream(input)
    return try {
        val header = FrameHeader.read(ByteArray(FrameHeader.SIZE).also(input::readFully))
        if (header.isFileData) throw ProtocolException("This connection can only pair")
        PairingCodec.decode(header, ByteArray(header.length).also(input::readFully))
    } catch (e: ProtocolException) {
        throw IOException(e)
    }
}
