package com.manishsubah.freesetu.core.protocol

import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.SafeFileName
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MessageCodecTest {

    @Test
    fun everyMessageArrivesUnchanged() {
        val messages = listOf(
            Offer(listOf(file("photo.jpg", 3_700_000), file("empty.txt", 0), file("फ़ोटो 😀.png", Long.MAX_VALUE - 3_700_000))),
            Offer(listOf(file("résumé", 9)), "026e9a31-40cc-48b7-97c1-88f7727e9022", resume = true),
            Answer(Decision.Accepted, listOf(null, 0L, 5_000_000_000L)),
            Answer(Decision.Accepted, List(Offer.MAX_FILES) { Long.MAX_VALUE }),
            FileStart(0),
            FileStart(Offer.MAX_FILES - 1),
            FileEnd("0123456789abcdef".repeat(4)),
            FileUnreadable,
            FileResult(isSaved = true),
            FileResult(isSaved = false),
            Complete,
            Cancel,
        ) + Decision.entries.map { Answer(it) }

        messages.forEach { assertEquals(it, decodeFrame(MessageCodec.encode(it))) }
    }

    /** The exact bytes are the protocol. If this test fails, older versions of the app can no longer connect. */
    @Test
    fun theBytesNeverChangeByAccident() {
        assertFrame(1, """{"files":[{"name":"a.txt","size":5}]}""", Offer(listOf(file("a.txt", 5))))
        assertFrame(2, """{"decision":"not_enough_space"}""", Answer(Decision.NotEnoughSpace))
        assertFrame(3, """{"index":7}""", FileStart(7))
        assertFrame(5, """{"sha256":"${"a".repeat(64)}"}""", FileEnd("a".repeat(64)))
        assertFrame(6, "{}", FileUnreadable)
        assertFrame(7, """{"isSaved":true}""", FileResult(isSaved = true))
        assertFrame(8, "{}", Complete)
        assertFrame(9, "{}", Cancel)
        assertTrue(rawHeader(type = 4, length = 65_536).contentEquals(FrameHeader.forFileData(65_536).toBytes()))
    }

    @Test
    fun theLargestOfferFitsInItsLimit() {
        val longestName = SafeFileName.from("é".repeat(5_000))
        val offer = Offer(List(Offer.MAX_FILES) { FileOffer(longestName, Long.MAX_VALUE / Offer.MAX_FILES) })
        assertEquals(offer, decodeFrame(MessageCodec.encode(offer)))
    }

    @Test
    fun theTotalSizeCountsEveryFile() {
        assertEquals(12, Offer(listOf(file("a", 5), file("b", 7))).totalSize)
    }

    private fun file(name: String, size: Long) = FileOffer(SafeFileName.from(name), size)

    private fun assertFrame(type: Int, json: String, message: Message) =
        assertEquals(rawFrame(type, json.encodeToByteArray()).toList(), MessageCodec.encode(message).toList())
}
