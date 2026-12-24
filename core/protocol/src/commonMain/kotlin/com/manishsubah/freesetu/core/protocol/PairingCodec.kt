package com.manishsubah.freesetu.core.protocol

import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.PairingToken
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Turns pairing messages into bytes and back. It refuses every message that belongs to a file transfer. */
object PairingCodec {

    /** Returns the header and the message, ready to send. */
    fun encode(message: PairingMessage): ByteArray = when (message) {
        is PairRequest -> encodeFrame(
            FrameType.PairRequest,
            RequestJson.serializer(),
            RequestJson(message.token.hex, message.name.value, message.kind.toJson(), message.port),
        )
        is PairAccepted -> encodeFrame(
            FrameType.PairAccepted,
            AcceptedJson.serializer(),
            AcceptedJson(message.name.value, message.kind.toJson(), message.port),
        )
        is PairRefused -> encodeFrame(FrameType.PairRefused, PairRefused.serializer(), message)
        is MatchOffer -> encodeFrame(
            FrameType.MatchOffer,
            MatchOfferJson.serializer(),
            MatchOfferJson(message.commitment.hex, message.name.value, message.kind.toJson(), message.port),
        )
        is MatchNumber -> encodeFrame(
            FrameType.MatchNumber,
            MatchNumberJson.serializer(),
            MatchNumberJson(message.number.hex, message.name.value, message.kind.toJson()),
        )
        is MatchReveal -> encodeFrame(
            FrameType.MatchReveal,
            MatchRevealJson.serializer(),
            MatchRevealJson(message.number.hex),
        )
        MatchConfirmed -> encodeFrame(FrameType.MatchConfirmed, MatchConfirmed.serializer(), MatchConfirmed)
    }

    /**
     * Reads the [payload] that followed [header].
     *
     * Throws a [ProtocolException] for anything that is not a correct pairing message, and never another exception.
     */
    fun decode(header: FrameHeader, payload: ByteArray): PairingMessage = when (header.type) {
        FrameType.PairRequest -> decodePayload(header, RequestJson.serializer(), payload) { it.toMessage() }
        FrameType.PairAccepted -> decodePayload(header, AcceptedJson.serializer(), payload) { it.toMessage() }
        FrameType.PairRefused -> decodePayload(header, PairRefused.serializer(), payload) { it }
        FrameType.MatchOffer -> decodePayload(header, MatchOfferJson.serializer(), payload) { it.toMessage() }
        FrameType.MatchNumber -> decodePayload(header, MatchNumberJson.serializer(), payload) { it.toMessage() }
        FrameType.MatchReveal -> decodePayload(header, MatchRevealJson.serializer(), payload) { it.toMessage() }
        FrameType.MatchConfirmed -> decodePayload(header, MatchConfirmed.serializer(), payload) { it }
        else -> throw ProtocolException("This connection can only pair")
    }

    /** What the messages look like on the network. Names in here are not safe yet, so these classes stay private. */
    @Serializable
    private class RequestJson(val token: String, val name: String, val kind: KindJson, val port: Int? = null) {
        fun toMessage() = PairRequest(PairingToken(token), name.toDeviceName(), kind.toDomain(), port)
    }

    @Serializable
    private class AcceptedJson(val name: String, val kind: KindJson, val port: Int) {
        fun toMessage() = PairAccepted(name.toDeviceName(), kind.toDomain(), port)
    }

    @Serializable
    private class MatchOfferJson(
        val commitment: String,
        val name: String,
        val kind: KindJson,
        val port: Int? = null,
    ) {
        fun toMessage() = MatchOffer(Commitment(commitment), name.toDeviceName(), kind.toDomain(), port)
    }

    @Serializable
    private class MatchNumberJson(val number: String, val name: String, val kind: KindJson) {
        fun toMessage() = MatchNumber(MatchingNumber(number), name.toDeviceName(), kind.toDomain())
    }

    @Serializable
    private class MatchRevealJson(val number: String) {
        fun toMessage() = MatchReveal(MatchingNumber(number))
    }

    @Serializable
    private enum class KindJson {
        @SerialName("phone") Phone,
        @SerialName("laptop") Laptop,
    }

    private fun String.toDeviceName() = requireNotNull(DeviceName.from(this)) { "The name is empty" }

    private fun DeviceKind.toJson() = when (this) {
        DeviceKind.Phone -> KindJson.Phone
        DeviceKind.Laptop -> KindJson.Laptop
    }

    private fun KindJson.toDomain() = when (this) {
        KindJson.Phone -> DeviceKind.Phone
        KindJson.Laptop -> DeviceKind.Laptop
    }
}
