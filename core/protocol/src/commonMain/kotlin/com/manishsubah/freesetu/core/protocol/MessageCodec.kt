package com.manishsubah.freesetu.core.protocol

import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.SafeFileName
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable

/** Turns messages into bytes and back. It does not know where the bytes come from. */
object MessageCodec {

    internal const val MAX_NAME_BYTES = 1024

    /** Returns the header and the message, ready to send. */
    fun encode(message: Message): ByteArray = when (message) {
        is Offer -> encodeFrame(FrameType.Offer, OfferJson.serializer(), message.toJson())
        is Answer -> encodeFrame(FrameType.Answer, Answer.serializer(), message)
        is FileStart -> encodeFrame(FrameType.FileStart, FileStart.serializer(), message)
        is FileEnd -> encodeFrame(FrameType.FileEnd, FileEnd.serializer(), message)
        FileUnreadable -> encodeFrame(FrameType.FileUnreadable, FileUnreadable.serializer(), FileUnreadable)
        is FileResult -> encodeFrame(FrameType.FileResult, FileResult.serializer(), message)
        Complete -> encodeFrame(FrameType.Complete, Complete.serializer(), Complete)
        Cancel -> encodeFrame(FrameType.Cancel, Cancel.serializer(), Cancel)
    }

    /**
     * Reads the [payload] that followed [header].
     *
     * Throws a [ProtocolException] for anything that is not a correct message, and never another exception.
     */
    fun decode(header: FrameHeader, payload: ByteArray): Message {
        fun <T : Message> parse(serializer: KSerializer<T>): T = decodePayload(header, serializer, payload) { it }
        return when (header.type) {
            FrameType.Offer -> decodePayload(header, OfferJson.serializer(), payload) { it.toOffer() }
            FrameType.Answer -> parse(Answer.serializer())
            FrameType.FileStart -> parse(FileStart.serializer())
            FrameType.FileEnd -> parse(FileEnd.serializer())
            FrameType.FileUnreadable -> parse(FileUnreadable.serializer())
            FrameType.FileResult -> parse(FileResult.serializer())
            FrameType.Complete -> parse(Complete.serializer())
            FrameType.Cancel -> parse(Cancel.serializer())
            FrameType.FileData -> throw ProtocolException("File data is not a message")
            FrameType.PairRequest, FrameType.PairAccepted, FrameType.PairRefused,
            FrameType.MatchOffer, FrameType.MatchNumber, FrameType.MatchReveal, FrameType.MatchConfirmed ->
                throw ProtocolException("This connection is not for pairing")
        }
    }

    /** What an offer looks like on the network. Names in here are not safe yet, so this class stays private. */
    @Serializable
    private class OfferJson(
        val files: List<FileJson>,
        val transferId: String? = null,
        val resume: Boolean = false,
    ) {
        fun toOffer() = Offer(files.map { FileOffer(it.safeName(), it.size) }, transferId, resume)
    }

    @Serializable
    private class FileJson(val name: String, val size: Long) {
        fun safeName(): SafeFileName {
            require(name.encodeToByteArray().size <= MAX_NAME_BYTES) { "A file name is too long" }
            return SafeFileName.from(name)
        }
    }

    private fun Offer.toJson() = OfferJson(files.map { FileJson(it.name.value, it.size) }, transferId, resume)
}
