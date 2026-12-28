package com.manishsubah.freesetu.feature.settings

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadFolderViewModelTest {
    private val default = FolderChoice("Downloads", false)
    private val custom = FolderChoice("Inbox", true)
    private var calls = 0
    private val result = CompletableDeferred<FolderChoice?>()
    private val model by lazy {
        DownloadFolderViewModel(object : DownloadFolderActions {
            override suspend fun current() = default
            override suspend fun reset() = default
            override suspend fun open() = error("Unavailable")
            override suspend fun choose(title: String): FolderChoice? {
                calls++
                return result.await()
            }
        })
    }

    @BeforeTest
    fun setup() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun teardown() = Dispatchers.resetMain()

    @Test
    fun settingsStateDoesNotExposeTheDownloadPathInDiagnostics() {
        val path = "/local/private/received"
        val choice = FolderChoice(path, custom = true)
        assertFalse(FolderUiState(choice).toString().contains(path))
        assertEquals(path, choice.path)
    }

    @Test
    fun repeatedClicksOpenOnePickerAndCancelKeepsThePreviousFolder() {
        model.choose("Pick")
        model.choose("Pick")
        assertEquals(1, calls)
        assertTrue(model.state.value.busy)
        result.complete(null)
        assertEquals(FolderUiState(default), model.state.value)
    }

    @Test
    fun failedChoiceDoesNotChangeThePath() {
        model.choose("Pick")
        result.completeExceptionally(IllegalStateException("Unavailable"))
        assertEquals(FolderUiState(default, failed = true), model.state.value)
    }

    @Test
    fun openingAnUnavailableFolderCanBeRecoveredByReset() {
        model.choose("Pick")
        result.complete(custom)
        assertEquals(FolderUiState(custom), model.state.value)
        model.open()
        assertEquals(FolderUiState(custom, failed = true), model.state.value)
        model.reset()
        assertEquals(FolderUiState(default), model.state.value)
    }
}
