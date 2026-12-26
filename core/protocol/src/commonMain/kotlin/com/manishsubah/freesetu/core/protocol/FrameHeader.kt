package com.manishsubah.freesetu.core.protocol

private const val CONTROL_LIMIT = 4 * 1024
private const val OFFER_LIMIT = 2 * 1024 * 1024

/** The numbers are part of the protocol. Never change or reuse one. */
internal enum class FrameType(val code: Int, val maxLength: Int) {
    Offer(1, OFFER_LIMIT),
    Answer(2, 24 * 1024), // Up to 1,000 decimal Long offsets and JSON separators.
    FileStart(3, CONTROL_LIMIT),
    FileData(4, FrameHeader.MAX_DATA_LENGTH),
    FileEnd(5, CONTROL_LIMIT),
    FileUnreadable(6, CONTROL_LIMIT),
    FileResult(7, CONTROL_LIMIT),
    Complete(8, CONTROL_LIMIT),
    Cancel(9, CONTROL_LIMIT),
    PairRequest(10, CONTROL_LIMIT),
    PairAccepted(11, CONTROL_LIMIT),
    PairRefused(12, CONTROL_LIMIT),
    MatchOffer(13, CONTROL_LIMIT),
    MatchNumber(14, CONTROL_LIMIT),
    MatchReveal(15, CONTROL_LIMIT),
    MatchConfirmed(16, CONTROL_LIMIT),
}

/**
 * The first bytes of everything that is sent: one byte for the type, then four for the length of what follows.
 *
 * Only [read] and [forFileData] create one, and both check the length. So nobody can reserve memory for a length
 * that was not checked.
 */
class FrameHeader private constructor(internal val type: FrameType, val length: Int) {

    /** True when raw bytes of a file follow. Otherwise a message follows. */
    val isFileData: Boolean get() = type == FrameType.FileData

    fun toBytes(): ByteArray = ByteArray(SIZE).also { bytes ->
        bytes[0] = type.code.toByte()
        repeat(Int.SIZE_BYTES) { bytes[1 + it] = (length shr shiftFor(it)).toByte() }
    }

    companion object {
        const val SIZE = 1 + Int.SIZE_BYTES
        const val MAX_DATA_LENGTH = 64 * 1024

        fun forFileData(length: Int): FrameHeader = create(FrameType.FileData, length)

        /** Throws a [ProtocolException] when the type is unknown or the length is over the limit for that type. */
        fun read(bytes: ByteArray): FrameHeader {
            if (bytes.size != SIZE) throw ProtocolException("The header is not complete")
            val code = bytes[0].toInt()
            val type = FrameType.entries.firstOrNull { it.code == code } ?: throw ProtocolException("Unknown type")
            val length = (0 until Int.SIZE_BYTES).fold(0) { sum, i ->
                sum or ((bytes[1 + i].toInt() and 0xFF) shl shiftFor(i))
            }
            return create(type, length)
        }

        internal fun create(type: FrameType, length: Int): FrameHeader {
            // Zero is refused too. Endless empty frames would keep a transfer busy without ever finishing it.
            if (length !in 1..type.maxLength) throw ProtocolException("The length is not allowed")
            return FrameHeader(type, length)
        }

        /** The highest byte comes first, which is the usual order in network protocols. */
        private fun shiftFor(byteIndex: Int) = (Int.SIZE_BYTES - 1 - byteIndex) * Byte.SIZE_BITS
    }
}
