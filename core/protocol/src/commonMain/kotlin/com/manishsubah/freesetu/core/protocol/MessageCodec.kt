package com.manishsubah.freesetu.core.protocol

import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.SafeFileName
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Turns messages into bytes and back. It does not know where the bytes come from. */
object MessageCodec {

    internal const val MAX_NAME_BYTES = 1024

    /** Returns the header and the message, ready to send. */
    fun encode(message: Message): ByteArray = when (message) {
        is Offer -> frame(FrameType.Offer, OfferJson.serializer(), message.toJson())
        is Answer -> frame(FrameType.Answer, Answer.serializer(), message)
        is FileStart -> frame(FrameType.FileStart, FileStart.serializer(), message)
        is FileEnd -> frame(FrameType.FileEnd, FileEnd.serializer(), message)
        FileUnreadable -> frame(FrameType.FileUnreadable, FileUnreadable.serializer(), FileUnreadable)
        is FileResult -> frame(FrameType.FileResult, FileResult.serializer(), message)
        Complete -> frame(FrameType.Complete, Complete.serializer(), Complete)
        Cancel -> frame(FrameType.Cancel, Cancel.serializer(), Cancel)
    }

    /**
     * Reads the [payload] that followed [header].
     *
     * Throws a [ProtocolException] for anything that is not a correct message, and never another exception.
     */
    fun decode(header: FrameHeader, payload: ByteArray): Message {
        if (payload.size != header.length) throw ProtocolException("The message is not complete")
        return when (header.type) {
            FrameType.Offer -> parse(OfferJson.serializer(), payload) { it.toOffer() }
            FrameType.Answer -> parse(Answer.serializer(), payload)
            FrameType.FileStart -> parse(FileStart.serializer(), payload)
            FrameType.FileEnd -> parse(FileEnd.serializer(), payload)
            FrameType.FileUnreadable -> parse(FileUnreadable.serializer(), payload)
            FrameType.FileResult -> parse(FileResult.serializer(), payload)
            FrameType.Complete -> parse(Complete.serializer(), payload)
            FrameType.Cancel -> parse(Cancel.serializer(), payload)
            FrameType.FileData -> throw ProtocolException("File data is not a message")
        }
    }

    private fun <T> frame(type: FrameType, serializer: KSerializer<T>, value: T): ByteArray {
        val payload = Json.encodeToString(serializer, value).encodeToByteArray()
        return FrameHeader.create(type, payload.size).toBytes() + payload
    }

    private fun <T : Message> parse(serializer: KSerializer<T>, payload: ByteArray): T = parse(serializer, payload) { it }

    private fun <T, M : Message> parse(serializer: KSerializer<T>, payload: ByteArray, toMessage: (T) -> M): M = try {
        toMessage(Json.decodeFromString(serializer, payload.decodeToString(throwOnInvalidSequence = true)))
    } catch (_: IllegalArgumentException) {
        // Broken JSON, or a message that refused its own values. The cause is left out, because it quotes the data.
        throw ProtocolException("The message is not valid")
    } catch (_: CharacterCodingException) {
        throw ProtocolException("The message is not valid text")
    }

    /** What an offer looks like on the network. Names in here are not safe yet, so this class stays private. */
    @Serializable
    private class OfferJson(val files: List<FileJson>) {
        fun toOffer() = Offer(files.map { FileOffer(it.safeName(), it.size) })
    }

    @Serializable
    private class FileJson(val name: String, val size: Long) {
        fun safeName(): SafeFileName {
            require(name.encodeToByteArray().size <= MAX_NAME_BYTES) { "A file name is too long" }
            return SafeFileName.from(name)
        }
    }

    private fun Offer.toJson() = OfferJson(files.map { FileJson(it.name.value, it.size) })
}
