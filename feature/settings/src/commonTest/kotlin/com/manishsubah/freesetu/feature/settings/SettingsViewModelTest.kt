package com.manishsubah.freesetu.feature.settings

import com.manishsubah.freesetu.core.domain.KeyFingerprint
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
class SettingsViewModelTest {

    private val key = CompletableDeferred<KeyFingerprint>()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun retryAfterFailureRunsOnlyOneRead() {
        var calls = 0
        val model = SettingsViewModel {
            if (++calls == 1) error("Read failed")
            key.await()
        }
        assertEquals(SettingsUiState.Failed, model.state.value)
        repeat(2) { model.retry() }
        assertEquals(SettingsUiState.Loading, model.state.value)
        val fingerprint = KeyFingerprint("b".repeat(64))
        key.complete(fingerprint)
        assertEquals(SettingsUiState.Ready(fingerprint), model.state.value)
        assertEquals(2, calls)
    }

    @Test
    fun showsTheKeyOnceItIsRead() {
        val viewModel = SettingsViewModel { key.await() }
        assertEquals(SettingsUiState.Loading, viewModel.state.value)

        val ownKey = KeyFingerprint("a".repeat(64))
        key.complete(ownKey)
        assertEquals(SettingsUiState.Ready(ownKey), viewModel.state.value)
    }

    @Test
    fun saysSoWhenTheKeyCannotBeRead() {
        val viewModel = SettingsViewModel { key.await() }
        key.completeExceptionally(IllegalStateException("Keystore is broken"))
        assertEquals(SettingsUiState.Failed, viewModel.state.value)
    }
}
