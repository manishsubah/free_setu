package com.manishsubah.freesetu.core.protocol

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/** Returns the header and [value] as JSON. */
internal fun <T> encodeFrame(type: FrameType, serializer: KSerializer<T>, value: T): ByteArray {
    val payload = Json.encodeToString(serializer, value).encodeToByteArray()
    return FrameHeader.create(type, payload.size).toBytes() + payload
}

/** Throws a [ProtocolException] when [payload] is not correct, and never another exception. */
internal fun <T, M> decodePayload(
    header: FrameHeader,
    serializer: KSerializer<T>,
    payload: ByteArray,
    toMessage: (T) -> M,
): M {
    if (payload.size != header.length) throw ProtocolException("The message is not complete")
    return try {
        toMessage(Json.decodeFromString(serializer, payload.decodeToString(throwOnInvalidSequence = true)))
    } catch (_: IllegalArgumentException) {
        // Broken JSON, or a message that refused its own values. The cause is left out, because it quotes the data.
        throw ProtocolException("The message is not valid")
    } catch (_: CharacterCodingException) {
        throw ProtocolException("The message is not valid text")
    }
}
