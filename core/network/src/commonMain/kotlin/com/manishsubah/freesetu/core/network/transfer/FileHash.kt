package com.manishsubah.freesetu.core.network.transfer

import com.manishsubah.freesetu.core.network.toHex
import com.manishsubah.freesetu.core.network.Sha256

/** The SHA-256 of a file, calculated while its data passes by. */
internal class FileHash {
    private val digest = Sha256()

    fun add(bytes: ByteArray, length: Int) = digest.update(bytes, length)

    fun finish(): String = digest.finish().toHex()
}
