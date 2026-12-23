package com.manishsubah.freesetu.core.domain

/** Where a device can be reached on the local network. */
data class PeerAddress(val host: String, val port: Int) {

    override fun toString() = "$host:$port"

    companion object {
        const val DEFAULT_PORT = 48620
        private val PORTS = 1..65535
        private const val IPV4_PARTS = 4
        private const val MAX_DIGITS_IN_PORT = 5

        /**
         * Reads "192.168.1.5" or "192.168.1.5:48620", or returns null when the text is not valid.
         *
         * Names such as "laptop.example.com" are refused, so typing never causes an internet lookup.
         */
        fun parse(text: String): PeerAddress? {
            val parts = text.trim().split(":")
            val host = parts.first().takeIf(::isIpv4) ?: return null
            val port = when (parts.size) {
                1 -> DEFAULT_PORT
                2 -> parts[1].takeIf { it.isAsciiDigits(MAX_DIGITS_IN_PORT) }?.toInt()?.takeIf { it in PORTS }
                else -> null
            }
            return port?.let { PeerAddress(host, it) }
        }

        private fun isIpv4(text: String): Boolean {
            val parts = text.split(".")
            return parts.size == IPV4_PARTS && parts.all { part ->
                part.isAsciiDigits(maxLength = 3) && part.toInt() <= 255 && (part == "0" || !part.startsWith("0"))
            }
        }

        private fun String.isAsciiDigits(maxLength: Int) = length in 1..maxLength && all { it in '0'..'9' }
    }
}
