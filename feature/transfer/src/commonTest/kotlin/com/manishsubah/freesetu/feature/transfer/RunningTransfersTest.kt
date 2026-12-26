package com.manishsubah.freesetu.feature.transfer

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.ReceiveFailure
import com.manishsubah.freesetu.core.domain.ReceivedFile
import com.manishsubah.freesetu.core.domain.SendOutcome
import com.manishsubah.freesetu.core.domain.SendProblem
import com.manishsubah.freesetu.core.domain.SentFile
import com.manishsubah.freesetu.core.domain.TransferProgress
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveStatus
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveUiState
import com.manishsubah.freesetu.feature.transfer.send.SendStep
import com.manishsubah.freesetu.feature.transfer.send.SendTarget
import com.manishsubah.freesetu.feature.transfer.send.SendUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class RunningTransfersTest {

    private val sending = MutableStateFlow(SendUiState())
    private val receiving = MutableStateFlow<ReceiveUiState>(ReceiveUiState.Starting)
    private val progress = TransferProgress("a.txt", fileNumber = 1, fileCount = 1, doneBytes = 1, totalBytes = 2)
    private val transfers = RunningTransfers(sending, receiving)

    /** The user can leave the app as soon as the files are chosen, so waiting for the other device counts too. */
    @Test
    fun aTransferRunsFromChoosingFilesToTheResult() = changes {
        send(SendStep.OpeningFiles)
        send(SendStep.WaitingForAnswer(listOf("a.txt")))
        send(SendStep.Sending(progress))
        assertEquals(listOf(false, true), it)
        send(SendStep.Ready(SendOutcome.Done(emptyList())))
        assertEquals(listOf(false, true, false), it)
    }

    @Test
    fun receivingCountsWhileFilesArrive() = changes {
        receiving.value = ReceiveUiState.Listening(port = 1)
        assertEquals(listOf(false), it)
        receiving.value = ReceiveUiState.Listening(port = 1, transfer = ReceiveStatus.Receiving(progress))
        assertEquals(listOf(false, true), it)
        receiving.value = ReceiveUiState.Listening(port = 1, transfer = ReceiveStatus.Finished(emptyList()))
        assertEquals(listOf(false, true, false), it)
    }

    @Test
    fun oneDirectionGoesOnWhenTheOtherIsOver() = changes {
        send(SendStep.Sending(progress))
        receiving.value = ReceiveUiState.Listening(port = 1, transfer = ReceiveStatus.Receiving(progress))
        send(SendStep.Cancelled)
        assertEquals(listOf(false, true), it)
    }

    @Test
    fun tellsWhatIsMovingInEachDirection() {
        assertEquals(emptyList(), transfers.current)

        send(SendStep.WaitingForAnswer(listOf("a.txt")))
        val waiting = RunningTransfer(TransferDirection.Sending, "Office Mac", progress = null)
        assertEquals(listOf(waiting), transfers.current)

        send(SendStep.Sending(progress))
        receive(ReceiveStatus.Receiving(progress))
        val sent = RunningTransfer(TransferDirection.Sending, "Office Mac", progress)
        val received = RunningTransfer(TransferDirection.Receiving, "Phone", progress)
        assertEquals(listOf(sent, received), transfers.current)
    }

    @Test
    fun reportsEachResultOnceWhenATransferEnds() = collected(transfers.results) { results ->
        send(SendStep.OpeningFiles)
        assertEquals(emptyList(), results)
        send(SendStep.Ready(SendOutcome.Done(listOf(SentFile("a", SendProblem.NotSaved), SentFile("b"), SentFile("c")))))
        val sent = TransferResult(TransferDirection.Sending, "Office Mac", doneCount = 2, fileCount = 3)
        assertEquals(listOf(sent), results)

        receive(ReceiveStatus.Receiving(progress))
        receive(ReceiveStatus.Finished(listOf(ReceivedFile("d"), ReceivedFile("e", ReceiveFailure.Damaged))))
        val received = TransferResult(TransferDirection.Receiving, "Phone", doneCount = 1, fileCount = 2)
        assertEquals(listOf(sent, received), results)
    }

    @Test
    fun aTransferThatNeverStartedIsAlsoReported() = collected(transfers.results) { results ->
        send(SendStep.OpeningFiles)
        send(SendStep.Ready(SendOutcome.NotConnected(ConnectOutcome.Unreachable)))
        assertEquals(listOf(0), results.map { it.doneCount })
    }

    /** The user already knows. */
    @Test
    fun cancellingHereReportsNoResult() = collected(transfers.results) { results ->
        send(SendStep.Sending(progress))
        send(SendStep.Cancelled)
        receive(ReceiveStatus.Receiving(progress))
        receive(ReceiveStatus.Finished(listOf(ReceivedFile("a", ReceiveFailure.CancelledByReceiver), ReceivedFile("b"))))
        assertEquals(emptyList(), results)
    }

    @Test
    fun reconnectingKeepsTheServiceRunningWithoutReportingFailure() = collected(transfers.results) { results ->
        send(SendStep.Reconnecting(2, 5, false, progress))
        receive(ReceiveStatus.Waiting("a.txt"))
        assertEquals(listOf(
            RunningTransfer(TransferDirection.Sending, "Office Mac", progress, reconnecting = true),
            RunningTransfer(TransferDirection.Receiving, "Phone", null, reconnecting = true),
        ), transfers.current)
        assertEquals(emptyList(), results)
    }

    private fun send(step: SendStep) {
        sending.value = SendUiState(SendTarget("Office Mac", emptyList(), KeyFingerprint("a".repeat(64))), step)
    }

    private fun receive(status: ReceiveStatus) {
        receiving.value = ReceiveUiState.Listening(port = 1, transfer = status, senderName = "Phone")
    }

    private fun changes(test: (List<Boolean>) -> Unit) = collected(transfers.isAnyRunning, test)

    private fun <T> collected(flow: Flow<T>, test: (List<T>) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val seen = mutableListOf<T>()
        backgroundScope.launch { flow.toList(seen) }
        test(seen)
    }
}
