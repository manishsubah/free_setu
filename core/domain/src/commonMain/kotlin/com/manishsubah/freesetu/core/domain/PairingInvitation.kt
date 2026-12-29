package com.manishsubah.freesetu.core.domain

import kotlin.jvm.JvmInline

/** A random secret from the QR code. It proves that the other device has seen this screen. */
@JvmInline
value class PairingToken(val hex: String) {
    init {
        require(hex.length == HEX_LENGTH && hex.all { it in '0'..'9' || it in 'a'..'f' }) {
            "A pairing token must be $HEX_LENGTH lowercase hex characters"
        }
    }

    /** Hidden, so the secret cannot end up in a log by accident. */
    override fun toString() = "PairingToken(hidden)"

    companion object {
        const val BYTES = 16
        private const val HEX_LENGTH = BYTES * 2
    }
}

/** Everything a device needs to pair with another one: where that is, how to recognize it, and the secret. */
data class PairingInvitation(
    val addresses: List<PeerAddress>,
    val key: KeyFingerprint,
    val token: PairingToken,
) {
    init {
        require(addresses.size in 1..MAX_ADDRESSES) { "An invitation needs 1 to $MAX_ADDRESSES addresses" }
    }

    /** The content of the QR code. Short, because a code with less text is easier to scan. */
    fun toQrText(): String =
        listOf(PREFIX, VERSION, addresses.joinToString(","), key.hex, token.hex).joinToString(SEPARATOR)

    companion object {
        const val MAX_ADDRESSES = 4

        private const val PREFIX = "freesetu"
        private const val VERSION = "1"
        private const val SEPARATOR = "|"
        private const val PARTS = 5
        private const val MAX_TEXT_LENGTH = 512

        /**
         * Returns null when [text] is not a correct invitation. Anyone can print a QR code, so nothing is assumed.
         *
         * An address on the internet is refused too, even when the rest is correct.
         */
        fun fromQrText(text: String): PairingInvitation? {
            if (text.length > MAX_TEXT_LENGTH) return null
            val parts = text.split(SEPARATOR)
            if (parts.size != PARTS || parts[0] != PREFIX || parts[1] != VERSION) return null
            val addresses = parts[2].split(",").map { address ->
                PeerAddress.parse(address)?.takeIf(PeerAddress::staysLocal) ?: return null
            }
            return try {
                PairingInvitation(addresses, KeyFingerprint(parts[3]), PairingToken(parts[4]))
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}
