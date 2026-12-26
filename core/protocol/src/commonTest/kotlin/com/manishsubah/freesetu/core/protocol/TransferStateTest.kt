package com.manishsubah.freesetu.core.protocol

import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.SafeFileName
import com.manishsubah.freesetu.core.protocol.TransferState.BeforeOffer
import com.manishsubah.freesetu.core.protocol.TransferState.BetweenFiles
import com.manishsubah.freesetu.core.protocol.TransferState.Ended
import com.manishsubah.freesetu.core.protocol.TransferState.InFile
import com.manishsubah.freesetu.core.protocol.TransferState.WaitingForAnswer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TransferStateTest {

    private val offer = Offer(listOf(FileOffer(SafeFileName.from("a"), 5), FileOffer(SafeFileName.from("b"), 0)))
    private val resume = offer.copy(transferId = "026e9a31-40cc-48b7-97c1-88f7727e9022", resume = true)

    @Test
    fun onlyNegotiatedBytesCanBeSkipped() {
        val start = WaitingForAnswer(resume).after(Answer(Decision.Accepted, listOf(3L, null)), Side.Receiver)
        val partial = start.after(FileStart(0), Side.Sender)
        assertFailsWith<ProtocolException> { partial.afterFileData(3) }
        assertFailsWith<ProtocolException> { partial.after(fileEnd, Side.Sender) }
        val finished = partial.afterFileData(2).after(fileEnd, Side.Sender).after(fileResult, Side.Receiver)
        assertEquals(Ended, finished.after(Complete, Side.Sender))
    }

    @Test
    fun fullPartialStillNeedsItsHashAndPublishedFilesAreSkipped() {
        val start = WaitingForAnswer(resume).after(Answer(Decision.Accepted, listOf(5L, null)), Side.Receiver)
        assertFailsWith<ProtocolException> { start.after(Complete, Side.Sender) }
        val partial = start.after(FileStart(0), Side.Sender)
        assertFailsWith<ProtocolException> { partial.afterFileData(1) }
        partial.after(fileEnd, Side.Sender)
        val done = WaitingForAnswer(resume).after(Answer(Decision.Accepted, listOf(null, null)), Side.Receiver)
        assertEquals(Ended, done.after(Complete, Side.Sender))
    }

    @Test
    fun malformedAndUnsolicitedResumeInformationIsRefused() {
        assertFailsWith<IllegalArgumentException> { offer.copy(resume = true) }
        assertFailsWith<IllegalArgumentException> { resume.copy(transferId = "../file") }
        assertFailsWith<IllegalArgumentException> { Answer(Decision.Accepted, listOf(-1L)) }
        assertFailsWith<IllegalArgumentException> { Answer(Decision.Declined, listOf(0L)) }
        assertFailsWith<ProtocolException> { WaitingForAnswer(resume).after(accepted, Side.Receiver) }
        assertFailsWith<ProtocolException> {
            WaitingForAnswer(offer).after(Answer(Decision.Accepted, listOf(null, null)), Side.Receiver)
        }
        for (offsets in listOf(listOf(1L), listOf(6L, 0L), listOf(0L, 1L), listOf(0L, 0L, 0L))) {
            assertFailsWith<ProtocolException> {
                WaitingForAnswer(resume).after(Answer(Decision.Accepted, offsets), Side.Receiver)
            }
        }
    }

    private val accepted = Answer(Decision.Accepted)
    private val fileEnd = FileEnd("a".repeat(64))
    private val fileResult = FileResult(isSaved = true)

    @Test
    fun aWholeTransferGoesThroughEveryState() {
        var state: TransferState = BeforeOffer
        fun step(expected: TransferState, next: TransferState.() -> TransferState) {
            state = state.next()
            assertEquals(expected, state)
        }
        step(WaitingForAnswer(offer)) { after(offer, Side.Sender) }
        step(BetweenFiles(offer, 0)) { after(accepted, Side.Receiver) }
        step(InFile(offer, 0, 0)) { after(FileStart(0), Side.Sender) }
        step(InFile(offer, 0, 3)) { afterFileData(3) }
        step(InFile(offer, 0, 5)) { afterFileData(2) }
        step(BetweenFiles(offer, 1, unconfirmed = 1)) { after(fileEnd, Side.Sender) }
        step(InFile(offer, 1, 0, unconfirmed = 1)) { after(FileStart(1), Side.Sender) }
        // The first file is confirmed while the second one is on its way.
        step(InFile(offer, 1, 0)) { after(fileResult, Side.Receiver) }
        step(BetweenFiles(offer, 2, unconfirmed = 1)) { after(fileEnd, Side.Sender) }
        step(BetweenFiles(offer, 2)) { after(FileResult(isSaved = false), Side.Receiver) }
        step(Ended) { after(Complete, Side.Sender) }
    }

    /** Tries every message in every state, from both sides. Only the ones listed here may be allowed. */
    @Test
    fun everythingElseIsRefused() {
        val refusals = Decision.entries.filter { it != Decision.Accepted }.map(::Answer)
        val allowed = mapOf(
            BeforeOffer to listOf(offer),
            WaitingForAnswer(offer) to listOf(accepted, Cancel) + refusals,
            BetweenFiles(offer, 0) to listOf(FileStart(0), Cancel),
            BetweenFiles(offer, 1) to listOf(FileStart(1), Cancel),
            BetweenFiles(offer, 2) to listOf(Complete, Cancel),
            InFile(offer, 0, 0) to listOf(FileUnreadable, Cancel),
            InFile(offer, 0, 4) to listOf(FileUnreadable, Cancel),
            InFile(offer, 0, 5) to listOf(fileEnd, FileUnreadable, Cancel),
            InFile(offer, 1, 0) to listOf(fileEnd, FileUnreadable, Cancel),
            BetweenFiles(offer, 1, unconfirmed = 1) to listOf(FileStart(1), fileResult, Cancel),
            BetweenFiles(offer, 1, MAX_UNCONFIRMED_FILES) to listOf(fileResult, Cancel),
            BetweenFiles(offer, 2, unconfirmed = 1) to listOf(fileResult, Cancel),
            InFile(offer, 1, 0, unconfirmed = 1) to listOf(fileEnd, FileUnreadable, fileResult, Cancel),
            Ended to emptyList(),
        )
        val messages = listOf(offer, accepted, fileEnd, fileResult, FileUnreadable, Complete, Cancel) +
            listOf(0, 1, 2).map(::FileStart) + refusals
        val fromReceiver = refusals + accepted + fileResult

        for ((state, expected) in allowed) for (message in messages) for (side in Side.entries) {
            val isRightSide = when (message) {
                // While the receiver decides, it says no with an answer.
                Cancel -> side == Side.Sender || state !is WaitingForAnswer
                in fromReceiver -> side == Side.Receiver
                else -> side == Side.Sender
            }
            val case = "$message from $side in $state"
            if (message in expected && isRightSide) {
                state.after(message, side)
            } else {
                assertFailsWith<ProtocolException>(case) { state.after(message, side) }
            }
        }
    }

    @Test
    fun everyRefusalEndsTheTransfer() {
        Decision.entries.filter { it != Decision.Accepted }.forEach {
            assertEquals(Ended, WaitingForAnswer(offer).after(Answer(it), Side.Receiver))
        }
    }

    @Test
    fun bothSidesCanCancelARunningTransfer() {
        for (side in Side.entries) {
            listOf(BetweenFiles(offer, 0), InFile(offer, 0, 3), BetweenFiles(offer, 2, unconfirmed = 2)).forEach {
                assertEquals(Ended, it.after(Cancel, side), "$side in $it")
            }
        }
    }

    @Test
    fun anUnreadableFileIsSkipped() {
        assertEquals(BetweenFiles(offer, 1), InFile(offer, 0, 3).after(FileUnreadable, Side.Sender))
        // The receiver has nothing to confirm for it.
        assertEquals(BetweenFiles(offer, 2, 1), InFile(offer, 1, 0, unconfirmed = 1).after(FileUnreadable, Side.Sender))
    }

    @Test
    fun aFileNeverGrowsBeyondTheAcceptedSize() {
        assertFailsWith<ProtocolException> { InFile(offer, 0, 0).afterFileData(6) }
        assertFailsWith<ProtocolException> { InFile(offer, 0, 5).afterFileData(1) }
        assertFailsWith<ProtocolException> { InFile(offer, 1, 0).afterFileData(1) }
    }

    @Test
    fun fileDataIsRefusedOutsideAFile() {
        listOf(BeforeOffer, WaitingForAnswer(offer), BetweenFiles(offer, 0), BetweenFiles(offer, 1, unconfirmed = 1), Ended).forEach {
            assertFailsWith<ProtocolException>("$it") { it.afterFileData(1) }
        }
    }
}
