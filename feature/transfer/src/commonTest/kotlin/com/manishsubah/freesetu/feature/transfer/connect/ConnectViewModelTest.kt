package com.manishsubah.freesetu.feature.transfer.connect

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.PeerConnector
import com.manishsubah.freesetu.feature.transfer.send.SendTarget
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectViewModelTest {

    private val phoneKey = KeyFingerprint("a".repeat(64))
    private val laptopKey = KeyFingerprint("b".repeat(64))
    private val otherKey = KeyFingerprint("c".repeat(64))

    private val address = PeerAddress("10.0.2.2", 48620)

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun trustsNobodyUntilTheUserConfirmsTheKey() {
        val connector = FakeConnector(laptopKey)
        val viewModel = ConnectViewModel(connector)
        viewModel.onAddressChange("10.0.2.2")

        viewModel.onConnect()
        assertEquals(ConnectStep.CheckKey(laptopKey), viewModel.state.value.step)

        viewModel.onKeyMatches(laptopKey)
        val target = SendTarget("10.0.2.2:48620", address, laptopKey)
        assertEquals(ConnectStep.Connected(target), viewModel.state.value.step)
        assertEquals(listOf(null, laptopKey), connector.trustedPeers)
        assertEquals(phoneKey, viewModel.state.value.ownKey)
    }

    @Test
    fun aDifferentKeyIsNeverTrusted() {
        val connector = FakeConnector(laptopKey)
        val viewModel = ConnectViewModel(connector)
        viewModel.onAddressChange("10.0.2.2")
        viewModel.onConnect()
        viewModel.onKeyDiffers()
        viewModel.onConnect()
        assertEquals(listOf<KeyFingerprint?>(null, null), connector.trustedPeers)
    }

    @Test
    fun asksAgainWhenTheLaptopsKeyChanges() {
        val connector = FakeConnector(laptopKey)
        val viewModel = ConnectViewModel(connector)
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
        val viewModel = ConnectViewModel(connector)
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
        val viewModel = ConnectViewModel(connector)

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
        val viewModel = ConnectViewModel(connector)
        viewModel.onAddressChange("10.0.2.2")
        viewModel.onConnect()
        assertEquals(ConnectStep.Connecting, viewModel.state.value.step)
        viewModel.onAddressChange("10.0.2.3")
        assertEquals(ConnectStep.EnterAddress, viewModel.state.value.step)
        assertEquals(1, connector.stoppedAttempts)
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
