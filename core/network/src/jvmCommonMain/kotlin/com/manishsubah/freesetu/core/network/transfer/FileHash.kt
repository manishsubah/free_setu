package com.manishsubah.freesetu.core.network.transfer

import com.manishsubah.freesetu.core.network.toHex
import java.security.MessageDigest

/** The SHA-256 of a file, calculated while its data passes by. */
internal class FileHash {
    private val digest = MessageDigest.getInstance("SHA-256")

    fun add(bytes: ByteArray, length: Int) = digest.update(bytes, 0, length)

    fun finish(): String = digest.digest().toHex()
}
