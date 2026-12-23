package com.manishsubah.freesetu.core.protocol

import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.MAX_FILES_PER_TRANSFER
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private const val SHA_256_HEX_LENGTH = 64

/**
 * Everything two devices say to each other, except the content of the files.
 *
 *   sender                               receiver
 *   Offer                             ->
 *                                     <- Answer
 *   for each file:
 *     FileStart, file data, FileEnd   ->
 *                                     <- FileResult
 *   Complete                          ->
 *
 * A message checks itself when it is created, so a wrong one cannot exist, whoever sent it.
 */
sealed interface Message

data class Offer(val files: List<FileOffer>) : Message {
    /** Cannot overflow, because that was checked when the offer was created. */
    val totalSize: Long get() = files.sumOf { it.size }

    init {
        require(files.size in 1..MAX_FILES) { "An offer must have 1 to $MAX_FILES files" }
        var spaceLeft = Long.MAX_VALUE
        files.forEach {
            require(it.size in 0..spaceLeft) { "A file size is not valid" }
            spaceLeft -= it.size
        }
    }

    companion object {
        const val MAX_FILES = MAX_FILES_PER_TRANSFER
    }
}

@Serializable
data class Answer(val decision: Decision) : Message

@Serializable
enum class Decision {
    @SerialName("accepted") Accepted,
    @SerialName("declined") Declined,
    @SerialName("busy") Busy,
    @SerialName("not_enough_space") NotEnoughSpace,
    @SerialName("cannot_save") CannotSave,
}

/** The data that follows belongs to the file at [index] in the offer. */
@Serializable
data class FileStart(val index: Int) : Message {
    init {
        require(index in 0 until Offer.MAX_FILES) { "The file number is not valid" }
    }
}

/** The whole file was sent. [sha256] is its hash in lowercase hex. */
@Serializable
data class FileEnd(val sha256: String) : Message {
    init {
        require(sha256.length == SHA_256_HEX_LENGTH && sha256.all { it in '0'..'9' || it in 'a'..'f' }) {
            "The hash is not valid"
        }
    }
}

/** Sent instead of [FileEnd] when the sender could not read the rest of the file. The next file can still follow. */
@Serializable
data object FileUnreadable : Message

@Serializable
data class FileResult(val isSaved: Boolean) : Message

/** The sender has nothing more to send. */
@Serializable
data object Complete : Message

/** The user stopped the transfer on purpose, so the other device does not report a lost connection. */
@Serializable
data object Cancel : Message
