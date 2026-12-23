package com.manishsubah.freesetu.core.protocol

/** Reads one whole frame, as the network code will do it. */
internal fun decodeFrame(frame: ByteArray): Message {
    if (frame.size < FrameHeader.SIZE) throw ProtocolException("The header is not complete")
    val header = FrameHeader.read(frame.copyOf(FrameHeader.SIZE))
    return MessageCodec.decode(header, frame.copyOfRange(FrameHeader.SIZE, frame.size))
}

/** Builds a frame that our own code would never send. */
internal fun rawFrame(type: Int, payload: ByteArray, length: Int = payload.size): ByteArray =
    rawHeader(type, length) + payload

internal fun rawFrame(type: FrameType, json: String): ByteArray = rawFrame(type.code, json.encodeToByteArray())

internal fun rawHeader(type: Int, length: Int): ByteArray = byteArrayOf(
    type.toByte(),
    (length shr 24).toByte(),
    (length shr 16).toByte(),
    (length shr 8).toByte(),
    length.toByte(),
)
