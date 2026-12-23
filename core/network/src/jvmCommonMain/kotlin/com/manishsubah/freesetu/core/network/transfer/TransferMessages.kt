package com.manishsubah.freesetu.core.network.transfer

import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.SafeFileName
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/*
 * One connection carries one file:
 *
 *   sender                                  receiver
 *   offer: type, name length, name, size ->
 *                                        <- answer
 *   the bytes of the file, then SHA-256  ->
 *                                        <- result
 */

internal const val CHUNK_SIZE = 64 * 1024
private const val OFFER = 1
private const val MAX_NAME_BYTES = 1024
private const val SHA_256_BYTES = 32

internal enum class Answer(val code: Int) { Accepted(1), Declined(2), Busy(3), NotEnoughSpace(4), CannotSave(5) }

internal enum class TransferResult(val code: Int) { Saved(1), NotSaved(2) }

internal fun newFileHash(): MessageDigest = MessageDigest.getInstance("SHA-256")

internal fun OutputStream.writeOffer(name: String, size: Long) {
    val nameBytes = name.encodeToByteArray()
    if (nameBytes.size > MAX_NAME_BYTES) throw IOException("The file name is too long")
    val message = ByteArrayOutputStream()
    DataOutputStream(message).run {
        writeByte(OFFER)
        writeShort(nameBytes.size)
        write(nameBytes)
        writeLong(size)
    }
    write(message.toByteArray())
}

/** Returns null when the other device closed the connection without offering a file. */
internal fun InputStream.readOffer(): FileOffer? {
    val type = read()
    if (type == -1) return null
    if (type != OFFER) throw IOException("Unknown message type")
    val input = DataInputStream(this)
    val nameLength = input.readUnsignedShort()
    if (nameLength > MAX_NAME_BYTES) throw IOException("The file name is too long")
    val name = ByteArray(nameLength).also(input::readFully).decodeToString(throwOnInvalidSequence = true)
    val size = input.readLong()
    if (size < 0) throw IOException("The file size is not valid")
    return FileOffer(SafeFileName.from(name), size)
}

internal fun InputStream.readHash(): ByteArray = ByteArray(SHA_256_BYTES).also { DataInputStream(this).readFully(it) }

internal fun OutputStream.writeAnswer(answer: Answer) = write(answer.code)

internal fun InputStream.readAnswer(): Answer {
    val code = readCode()
    return Answer.entries.firstOrNull { it.code == code } ?: throw IOException("Unknown answer")
}

internal fun OutputStream.writeResult(result: TransferResult) = write(result.code)

internal fun InputStream.readResult(): TransferResult {
    val code = readCode()
    return TransferResult.entries.firstOrNull { it.code == code } ?: throw IOException("Unknown result")
}

private fun InputStream.readCode(): Int = read().also { if (it == -1) throw EOFException() }
