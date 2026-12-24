package com.manishsubah.freesetu.core.network.discovery

import android.Manifest.permission.ACCESS_LOCAL_NETWORK
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.Nearby
import com.manishsubah.freesetu.core.domain.WaitingDevices
import com.manishsubah.freesetu.core.network.localNetworkAccess
import com.manishsubah.freesetu.core.network.randomHex
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** This device announces the laptops and finds them itself, because the emulator cannot reach other devices this way. */
class NsdDeviceDiscoveryTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val access = localNetworkAccess { instrumentation.targetContext }
    private val search = NsdSearch(Dispatchers.IO, access) { instrumentation.targetContext }
    private val discovery = NsdDeviceDiscovery(search)

    // New keys each time, because the system can remember the announcements of the last run.
    private val office = KeyFingerprint(randomHex(32))
    private val home = KeyFingerprint(randomHex(32))
    private val stranger = KeyFingerprint(randomHex(32))

    private val announcer = NsdAnnouncer { instrumentation.targetContext }
    private val announcing = Job()

    @BeforeTest
    fun allowLocalNetwork() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            instrumentation.uiAutomation.grantRuntimePermission(instrumentation.targetContext.packageName, ACCESS_LOCAL_NETWORK)
        }
    }

    /** The emulator passes announcements on to the real network, where they would stay for an hour. */
    @AfterTest
    fun takeAnnouncementsBack() = runBlocking { withTimeout(10.seconds) { announcing.cancelAndJoin() } }

    /** Several at once, because older versions of Android can look up only one service at a time. */
    @Test
    fun findsPairedLaptopsUntilTheyLeave() = runBlocking {
        withTimeout(60.seconds) {
            val officeAnnouncement = announce(office, port = 40001)
            announce(stranger, port = 40002)
            announce(home, port = 40003)

            val nearby = discovery.nearby(setOf(office, home))
            val both = nearby.firstWith(setOf(office, home))
            assertEquals(setOf(40001), both.getValue(office).map { it.port }.toSet())
            assertEquals(setOf(40003), both.getValue(home).map { it.port }.toSet())

            var wereBothShown = false
            nearby.filterIsInstance<Nearby.Found>().first { found ->
                if (found.addresses.keys == setOf(office, home)) {
                    wereBothShown = true
                    officeAnnouncement.cancel()
                }
                wereBothShown && found.addresses.keys == setOf(home)
            }
        }
        Unit
    }

    /** The user can allow it in the settings and come back quickly, while the same search is still running. */
    @Test
    fun startsAsSoonAsTheUserAllowsIt() = runBlocking {
        withTimeout(60.seconds) {
            announce(office, port = 40001)
            val access = MutableStateFlow(false)
            val search = NsdSearch(Dispatchers.IO, access) { instrumentation.targetContext }
            val seen = NsdDeviceDiscovery(search)
                .nearby(setOf(office))
                .onEach { if (it == Nearby.NotAllowed) access.value = true }
                .transformWhile {
                    emit(it)
                    it == Nearby.NotAllowed || it == Nearby.Found(emptyMap())
                }
                .toList()
            assertEquals(Nearby.NotAllowed, seen.first())
            assertEquals(setOf(office), assertIs<Nearby.Found>(seen.last()).addresses.keys)
        }
    }

    /** The search for paired laptops can still run while the user opens the pairing screen. */
    @Test
    fun findsWaitingDevicesDuringAnotherSearch() = runBlocking {
        withTimeout(60.seconds) {
            val name = checkNotNull(DeviceName.from("Büro 😀 " + randomHex(3)))
            announce(office, port = 40001)
            announce(home, port = 40002)
            val waiting = announce(pairingAnnouncement(name, port = 40003, random = randomHex(4)))

            val paired = async { discovery.nearby(setOf(office, home)).firstWith(setOf(office, home)) }
            var wasShown = false
            NsdPairingDiscovery(search).waitingDevices().filterIsInstance<WaitingDevices.Found>().first { found ->
                val isShown = found.devices.any { it.name == name && it.address.port == 40003 }
                if (isShown && !wasShown) waiting.cancel()
                wasShown = wasShown || isShown
                wasShown && !isShown
            }
            paired.await()
        }
        Unit
    }

    private suspend fun Flow<Nearby>.firstWith(keys: Set<KeyFingerprint>) =
        filterIsInstance<Nearby.Found>().first { it.addresses.keys == keys }.addresses

    private fun announce(key: KeyFingerprint, port: Int) =
        announce(receiverAnnouncement(key, port, salt = randomHex(SALT_BYTES)))

    private fun announce(service: AnnouncedService): Job =
        CoroutineScope(Dispatchers.IO + announcing).launch { announcer.announce(service, addresses = emptyList()) }
}
