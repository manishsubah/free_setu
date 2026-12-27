package com.manishsubah.freesetu.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.OwnKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface SettingsUiState {
    data object Loading : SettingsUiState
    data object Failed : SettingsUiState
    data class Ready(val ownKey: KeyFingerprint) : SettingsUiState
}

class SettingsViewModel(private val ownKey: OwnKey) : ViewModel() {

    private val _state = MutableStateFlow<SettingsUiState>(SettingsUiState.Loading)
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun retry() {
        if (_state.value == SettingsUiState.Failed) load()
    }

    private fun load() {
        _state.value = SettingsUiState.Loading
        viewModelScope.launch {
            _state.value = try {
                SettingsUiState.Ready(ownKey.read())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                SettingsUiState.Failed
            }
        }
    }
}
