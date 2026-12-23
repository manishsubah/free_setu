package com.manishsubah.freesetu.connect

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.FileSender
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.PeerConnector
import com.manishsubah.freesetu.core.domain.SendEvent
import com.manishsubah.freesetu.core.domain.SendOutcome
import com.manishsubah.freesetu.core.domain.TransferProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectViewModelTest {

    private val phoneKey = KeyFingerprint("a".repeat(64))
    private val laptopKey = KeyFingerprint("b".repeat(64))
    private val otherKey = KeyFingerprint("c".repeat(64))

    private val sender = FakeSender()
    private val file = FileSource { error("The fake sender never opens the file") }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun trustsNobodyUntilTheUserConfirmsTheKey() {
        val connector = FakeConnector(laptopKey)
        val viewModel = ConnectViewModel(connector, sender)
        viewModel.onAddressChange("10.0.2.2")

        viewModel.onConnect()
        assertEquals(ConnectStep.CheckKey(laptopKey), viewModel.state.value.step)

        viewModel.onKeyMatches(laptopKey)
        assertEquals(ConnectStep.ReadyToSend(), viewModel.state.value.step)
        assertEquals(listOf(null, laptopKey), connector.trustedPeers)
        assertEquals(phoneKey, viewModel.state.value.ownKey)
    }

    @Test
    fun aDifferentKeyIsNeverTrusted() {
        val connector = FakeConnector(laptopKey)
        val viewModel = ConnectViewModel(connector, sender)
        viewModel.onAddressChange("10.0.2.2")
        viewModel.onConnect()
        viewModel.onKeyDiffers()
        viewModel.onConnect()
        assertEquals(listOf<KeyFingerprint?>(null, null), connector.trustedPeers)
    }

    @Test
    fun asksAgainWhenTheLaptopsKeyChanges() {
        val connector = FakeConnector(laptopKey)
        val viewModel = ConnectViewModel(connector, sender)
        viewModel.onAddressChange("10.0.2.2")
        viewModel.onConnect()
        viewModel.onKeyMatches(laptopKey)

        connector.actualKey = otherKey
        viewModel.onConnect()
        assertEquals(ConnectStep.CheckKey(otherKey), viewModel.state.value.step)
    }

    @Test
    fun aNewAddressForgetsTheAcceptedKey() {
        val connector = FakeConnector(laptopKey)
        val viewModel = ConnectViewModel(connector, sender)
        viewModel.onAddressChange("10.0.2.2")
        viewModel.onConnect()
        viewModel.onKeyMatches(laptopKey)
        viewModel.onAddressChange("10.0.2.3")
        viewModel.onConnect()
        assertEquals(null, connector.trustedPeers.last())
    }

    @Test
    fun showsEachProblem() {
        val connector = FakeConnector(laptopKey)
        val viewModel = ConnectViewModel(connector, sender)

        viewModel.onAddressChange("not an address")
        viewModel.onConnect()
        assertEquals(ConnectStep.InvalidAddress, viewModel.state.value.step)
        assertEquals(emptyList(), connector.trustedPeers)

        viewModel.onAddressChange("10.0.2.2")
        mapOf(
            ConnectOutcome.NotAcceptedByPeer to ConnectStep.NotAccepted,
            ConnectOutcome.Unreachable to ConnectStep.Unreachable,
            ConnectOutcome.Failed to ConnectStep.Failed,
        ).forEach { (outcome, step) ->
            connector.fixedOutcome = outcome
            viewModel.onConnect()
            assertEquals(step, viewModel.state.value.step)
        }

        viewModel.onPermissionDenied()
        assertEquals(ConnectStep.PermissionNeeded, viewModel.state.value.step)
    }

    @Test
    fun changingTheAddressStopsTheAttempt() {
        val connector = FakeConnector(laptopKey, neverAnswers = true)
        val viewModel = ConnectViewModel(connector, sender)
        viewModel.onAddressChange("10.0.2.2")
        viewModel.onConnect()
        assertEquals(ConnectStep.Connecting, viewModel.state.value.step)
        viewModel.onAddressChange("10.0.2.3")
        assertEquals(ConnectStep.EnterAddress, viewModel.state.value.step)
        assertEquals(1, connector.stoppedAttempts)
    }

    @Test
    fun sendsTheChosenFileOnlyToTheAcceptedKey() {
        val viewModel = connectedViewModel()
        viewModel.onFilePicked(file)
        assertEquals(ConnectStep.OpeningFile, viewModel.state.value.step)
        assertEquals(listOf(laptopKey), sender.sentTo)

        sender.report(SendEvent.WaitingForAnswer("a.txt"))
        assertEquals(ConnectStep.WaitingForAnswer("a.txt"), viewModel.state.value.step)

        val progress = TransferProgress("a.txt", 1, 2)
        sender.report(SendEvent.Sending(progress))
        assertEquals(ConnectStep.Sending(progress), viewModel.state.value.step)

        sender.report(SendEvent.Finished(SendOutcome.Sent("a.txt")))
        assertEquals(ConnectStep.ReadyToSend(SendOutcome.Sent("a.txt")), viewModel.state.value.step)
    }

    @Test
    fun sendsNothingBeforeTheKeyIsAccepted() {
        val viewModel = ConnectViewModel(FakeConnector(laptopKey), sender)
        viewModel.onAddressChange("10.0.2.2")
        viewModel.onConnect()
        viewModel.onFilePicked(file)
        assertEquals(emptyList(), sender.sentTo)
    }

    @Test
    fun aChangedKeyDuringSendingIsAskedAbout() {
        val viewModel = connectedViewModel()
        viewModel.onFilePicked(file)
        val problem = ConnectOutcome.UntrustedPeer(otherKey)
        sender.report(SendEvent.Finished(SendOutcome.NotConnected(problem)))
        assertEquals(ConnectStep.CheckKey(otherKey), viewModel.state.value.step)
    }

    @Test
    fun cancellingStopsTheSender() {
        val viewModel = connectedViewModel()
        viewModel.onFilePicked(file)
        viewModel.onCancelSending()
        assertEquals(1, sender.stopped)
        sender.report(SendEvent.WaitingForAnswer("late.txt"))
        assertEquals(ConnectStep.ReadyToSend(), viewModel.state.value.step)
    }

    private fun connectedViewModel() = ConnectViewModel(FakeConnector(laptopKey), sender).apply {
        onAddressChange("10.0.2.2")
        onConnect()
        onKeyMatches(laptopKey)
    }

    private class FakeSender : FileSender {
        val sentTo = mutableListOf<KeyFingerprint>()
        var stopped = 0
        private val events = Channel<SendEvent>(Channel.UNLIMITED)

        fun report(event: SendEvent) {
            events.trySend(event)
        }

        override fun send(address: PeerAddress, trustedPeer: KeyFingerprint, file: FileSource): Flow<SendEvent> {
            sentTo += trustedPeer
            return events.receiveAsFlow().onCompletion { stopped++ }
        }
    }

    private inner class FakeConnector(
        var actualKey: KeyFingerprint,
        private val neverAnswers: Boolean = false,
    ) : PeerConnector {
        val trustedPeers = mutableListOf<KeyFingerprint?>()
        var fixedOutcome: ConnectOutcome? = null
        var stoppedAttempts = 0

        override suspend fun ownKey() = phoneKey

        override suspend fun connect(address: PeerAddress, trustedPeer: KeyFingerprint?): ConnectOutcome {
            trustedPeers += trustedPeer
            if (neverAnswers) {
                try {
                    awaitCancellation()
                } finally {
                    stoppedAttempts++
                }
            }
            return fixedOutcome
                ?: if (trustedPeer == actualKey) ConnectOutcome.Connected(actualKey) else ConnectOutcome.UntrustedPeer(actualKey)
        }
    }
}
