package com.manishsubah.freesetu.feature.settings

import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.DeviceNameStore
import com.manishsubah.freesetu.core.domain.DeviceNames
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceNameViewModelTest {
    private val system = checkNotNull(DeviceName.from("System"))
    private var saved: DeviceName? = null
    private var writes = 0
    private var fail = false
    private var gate: CompletableDeferred<Unit>? = null
    private var systemReads = 0
    private val store = object : DeviceNameStore {
        override suspend fun read(): DeviceName? {
            check(!fail)
            return saved
        }
        override suspend fun write(name: DeviceName?) {
            writes++
            gate?.await()
            check(!fail)
            saved = name
        }
    }
    private val names = DeviceNames(store, DeviceKind.Phone) { systemReads++; system }
    private val model by lazy { DeviceNameViewModel(names) }
    private val state get() = model.state.value as NameUiState.Ready

    @BeforeTest
    fun setup() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun teardown() = Dispatchers.resetMain()

    @Test
    fun invalidUnchangedAndCancelledEditsNeverWrite() {
        model.edit()
        for (value in listOf("System", " ", "a\u202Eb", "a".repeat(41))) {
            model.change(value)
            assertFalse(state.canSave)
            model.save()
        }
        model.change("New")
        model.cancel()
        assertNull(state.draft)
        assertEquals(0, writes)
    }

    @Test
    fun onlyOneSaveCanRunAndTheNameChangesOnCommit() {
        gate = CompletableDeferred()
        model.edit()
        model.change("  My   Phone  ")
        model.save()
        model.save()
        model.cancel()
        assertTrue(state.busy)
        assertEquals(system, state.current)
        gate?.complete(Unit)
        assertEquals("My Phone", state.current.value)
        assertEquals(1, writes)
    }

    @Test
    fun failedSaveKeepsDraftAndRetryUsesIt() {
        model.edit()
        model.change("New")
        fail = true
        model.save()
        assertTrue(state.failed)
        assertEquals(system, state.current)
        assertEquals("New", state.draft)
        fail = false
        model.save()
        assertEquals("New", saved?.value)
    }

    @Test
    fun customNameSkipsSystemLookupUntilPreviewAndResetNeedsConfirmation() = runTest {
        saved = DeviceName.from("Private")
        assertEquals("Private", state.current.value)
        assertEquals("Private", names.forPairing().name.value)
        assertEquals(0, systemReads)
        model.previewReset()
        assertEquals(system, state.resetTo)
        model.cancel()
        assertEquals(0, writes)
        model.previewReset()
        model.save()
        assertNull(saved)
        assertEquals(system, names.forPairing().name)
    }

    @Test
    fun failedReadNeverSharesSystemNameAndRetryRestoresAlias() = runTest {
        saved = DeviceName.from("Private")
        fail = true
        assertEquals(NameUiState.Failed, model.state.value)
        assertEquals("Phone", names.forPairing().name.value)
        assertEquals(0, systemReads)
        fail = false
        model.load()
        assertEquals(saved, state.current)
    }
}
