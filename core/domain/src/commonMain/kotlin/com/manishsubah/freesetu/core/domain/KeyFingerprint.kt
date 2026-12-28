package com.manishsubah.freesetu.core.domain

import kotlin.jvm.JvmInline

/** SHA-256 of a device's public key, as 64 lowercase hex characters. This is the device's real identity. */
@JvmInline
value class KeyFingerprint(val hex: String) {
    init {
        require(hex.length == HEX_LENGTH && hex.all { it in '0'..'9' || it in 'a'..'f' }) {
            "A key fingerprint must be $HEX_LENGTH lowercase hex characters"
        }
    }

    override fun toString() = "KeyFingerprint(hidden)"

    private companion object {
        const val HEX_LENGTH = 64
    }
}
