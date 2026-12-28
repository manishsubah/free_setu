package com.manishsubah.freesetu.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class FolderChoice(val path: String, val custom: Boolean) {
    override fun toString() = "FolderChoice(custom=$custom)"
}

interface DownloadFolderActions {
    suspend fun current(): FolderChoice
    suspend fun choose(title: String): FolderChoice?
    suspend fun reset(): FolderChoice
    suspend fun open()
}

data class FolderUiState(val choice: FolderChoice? = null, val busy: Boolean = false, val failed: Boolean = false)

class DownloadFolderViewModel(private val folders: DownloadFolderActions) : ViewModel() {
    private val mutable = MutableStateFlow(FolderUiState())
    val state = mutable.asStateFlow()

    init {
        reload()
    }

    fun reload() = change { folders.current() }
    fun choose(title: String) = change { folders.choose(title) }
    fun reset() = change { folders.reset() }
    fun open() = change {
        folders.open()
        folders.current()
    }

    private fun change(operation: suspend () -> FolderChoice?) {
        val previous = state.value
        if (previous.busy) return
        mutable.value = previous.copy(busy = true)
        viewModelScope.launch {
            mutable.value = try {
                operation()?.let { FolderUiState(it) } ?: previous
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                previous.copy(failed = true)
            }
        }
    }
}
