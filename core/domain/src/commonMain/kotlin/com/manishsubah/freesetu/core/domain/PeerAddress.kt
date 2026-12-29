package com.manishsubah.freesetu.core.domain

/** Where a device can be reached on the local network. */
data class PeerAddress(val host: String, val port: Int) {

    override fun toString() = "$host:$port"

    /** Leaves out the [usualPort], because nobody likes to type it. */
    fun toShortText(usualPort: Int) = if (port == usualPort) host else toString()

    /** False for every address on the internet. Nothing may connect to those. */
    val staysLocal: Boolean get() = staysLocal(host)

    companion object {
        const val DEFAULT_PORT = 48620

        /** Only for pairing with a matching code, so the user does not have to type a port. */
        const val DEFAULT_PAIRING_PORT = 48621

        private val PORTS = 1..65535
        private const val IPV4_PARTS = 4
        private const val MAX_DIGITS_IN_PORT = 5

        /**
         * Reads "192.168.1.5:48620", or "192.168.1.5" with the [usualPort], or returns null when the text is not valid.
         *
         * Names such as "laptop.example.com" are refused, so typing never causes an internet lookup.
         */
        fun parse(text: String, usualPort: Int = DEFAULT_PORT): PeerAddress? {
            val parts = text.trim().split(":")
            val host = parts.first().takeIf(::isIpv4) ?: return null
            val port = when (parts.size) {
                1 -> usualPort
                2 -> parts[1].takeIf { it.isAsciiDigits(MAX_DIGITS_IN_PORT) }?.toInt()?.takeIf { it in PORTS }
                else -> null
            }
            return port?.let { PeerAddress(host, it) }
        }

        /**
         * True for the addresses that home and office networks use. Routers never send those to the internet.
         *
         * Names are refused, because looking one up can lead anywhere.
         */
        fun isPrivate(host: String): Boolean {
            if (!isIpv4(host)) return false
            val (first, second) = host.split(".").map(String::toInt)
            return when (first) {
                10 -> true
                172 -> second in 16..31
                192 -> second == 168
                else -> false
            }
        }

        /** Also true for this device itself, which `adb forward` and the tests use. */
        fun staysLocal(host: String): Boolean = isPrivate(host) || (isIpv4(host) && host.startsWith("127."))

        private fun isIpv4(text: String): Boolean {
            val parts = text.split(".")
            return parts.size == IPV4_PARTS && parts.all { part ->
                part.isAsciiDigits(maxLength = 3) && part.toInt() <= 255 && (part == "0" || !part.startsWith("0"))
            }
        }

        private fun String.isAsciiDigits(maxLength: Int) = length in 1..maxLength && all { it in '0'..'9' }
    }
}
