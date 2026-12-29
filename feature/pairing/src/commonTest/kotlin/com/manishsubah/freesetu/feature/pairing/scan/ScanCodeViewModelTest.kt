package com.manishsubah.freesetu.feature.pairing.scan

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairingGuest
import com.manishsubah.freesetu.core.domain.PairingInvitation
import com.manishsubah.freesetu.core.domain.PairingOutcome
import com.manishsubah.freesetu.core.domain.PairingToken
import com.manishsubah.freesetu.core.domain.PeerAddress
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class ScanCodeViewModelTest {

    private val laptopKey = KeyFingerprint("a".repeat(64))
    private val invitation = PairingInvitation(
        addresses = listOf(PeerAddress("192.168.1.5", 50123)),
        key = laptopKey,
        token = PairingToken("b".repeat(32)),
    )
    private val laptop = PairedDevice(laptopKey, "Office Mac", DeviceKind.Laptop, PeerAddress("192.168.1.5", 48620))

    private var scans = 0
    private var scanned = CompletableDeferred<ScanResult>()
    private val invitations = mutableListOf<PairingInvitation>()
    private var outcome = CompletableDeferred<PairingOutcome>()

    private val viewModel = ScanCodeViewModel(
        scanner = { scans++; scanned.await() },
        guest = object : PairingGuest {
            override suspend fun pair(invitation: PairingInvitation): PairingOutcome {
                invitations += invitation
                return outcome.await()
            }
        },
    )

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun pairsWithTheScannedLaptop() {
        assertEquals(ScanCodeUiState.Ready, state())
        viewModel.onScan()
        assertEquals(ScanCodeUiState.Scanning, state())

        scanned.complete(ScanResult.Found(invitation.toQrText()))
        assertEquals(ScanCodeUiState.Pairing, state())
        assertEquals(listOf(invitation), invitations)

        outcome.complete(PairingOutcome.Paired(laptop))
        assertEquals(ScanCodeUiState.Paired("Office Mac"), state())
    }

    @Test
    fun aSecondQuickPressOpensOneScanner() {
        viewModel.onScan()
        viewModel.onScan()
        assertEquals(1, scans)
    }

    @Test
    fun connectsToNobodyWithoutACorrectCode() {
        mapOf(
            ScanResult.Found("https://example.com") to ScanCodeUiState.OtherCode,
            ScanResult.Found("") to ScanCodeUiState.OtherCode,
            ScanResult.Closed to ScanCodeUiState.Ready,
            ScanResult.CameraDenied to ScanCodeUiState.CameraDenied,
            ScanResult.Unavailable to ScanCodeUiState.ScannerUnavailable,
        ).forEach { (result, expected) ->
            scanned = CompletableDeferred(result)
            viewModel.onScan()
            assertEquals(expected, state())
        }
        assertEquals(emptyList(), invitations)
    }

    @Test
    fun showsEachProblemAndCanScanAgain() {
        scanned.complete(ScanResult.Found(invitation.toQrText()))
        mapOf(
            PairingOutcome.Declined to ScanCodeUiState.Declined,
            PairingOutcome.CodeNotValid to ScanCodeUiState.CodeNotValid,
            PairingOutcome.Failed to ScanCodeUiState.Failed,
            PairingOutcome.NotConnected(ConnectOutcome.Unreachable) to ScanCodeUiState.Unreachable,
            PairingOutcome.NotConnected(ConnectOutcome.UntrustedPeer(laptopKey)) to ScanCodeUiState.WrongDevice,
            PairingOutcome.NotConnected(ConnectOutcome.NotAcceptedByPeer) to ScanCodeUiState.Failed,
            PairingOutcome.NotConnected(ConnectOutcome.Failed) to ScanCodeUiState.Failed,
        ).forEach { (result, problem) ->
            outcome = CompletableDeferred(result)
            viewModel.onScan()
            assertEquals(problem, state())
        }

        viewModel.onPermissionDenied()
        assertEquals(ScanCodeUiState.PermissionNeeded, state())
    }

    private fun state() = viewModel.state.value
}
