package com.manishsubah.freesetu.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.DeviceNames
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface NameUiState {
    data object Loading : NameUiState
    data object Failed : NameUiState
    data class Ready(
        val current: DeviceName,
        val custom: Boolean,
        val draft: String? = null,
        val resetTo: DeviceName? = null,
        val busy: Boolean = false,
        val failed: Boolean = false,
    ) : NameUiState {
        val candidate get() = draft?.let(DeviceName::edited)
        val canSave get() = !busy && candidate != null && candidate != current
    }
}

class DeviceNameViewModel(private val names: DeviceNames) : ViewModel() {
    private val mutable = MutableStateFlow<NameUiState>(NameUiState.Loading)
    val state = mutable.asStateFlow()
    private val ready get() = (state.value as? NameUiState.Ready)?.takeUnless { it.busy }

    init {
        load()
    }

    fun load() {
        mutable.value = NameUiState.Loading
        perform(NameUiState.Failed) {
            val custom = names.custom()
            NameUiState.Ready(custom ?: names.defaultName(), custom != null)
        }
    }

    fun edit() {
        val current = ready ?: return
        mutable.value = current.copy(draft = current.current.value, failed = false)
    }

    fun change(text: String) {
        val current = ready ?: return
        if (current.draft == null) return
        mutable.value = current.copy(draft = text, failed = false)
    }

    fun cancel() {
        val current = ready ?: return
        mutable.value = current.copy(draft = null, resetTo = null, failed = false)
    }

    fun previewReset() {
        val current = ready ?: return
        if (!current.custom || current.draft != null) return
        mutable.value = current.copy(busy = true)
        perform(current.copy(failed = true)) { current.copy(resetTo = names.defaultName(), failed = false) }
    }

    fun save() {
        val current = ready ?: return
        val reset = current.resetTo != null
        if (!reset && !current.canSave) return
        val name = current.resetTo ?: current.candidate ?: return
        mutable.value = current.copy(busy = true, failed = false)
        perform(current.copy(failed = true)) {
            names.save(if (reset) null else name)
            NameUiState.Ready(name, custom = !reset)
        }
    }

    private fun perform(failure: NameUiState, operation: suspend () -> NameUiState) {
        viewModelScope.launch {
            mutable.value = try {
                operation()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failure
            }
        }
    }
}
