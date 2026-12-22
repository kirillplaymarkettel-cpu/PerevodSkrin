package com.avitohunter.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.avitohunter.app.R
import com.avitohunter.app.data.repository.AvitoHunterRepository
import com.avitohunter.app.data.repository.TrashSnapshot
import com.avitohunter.app.ui.components.UiText
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class TrashViewModel(
    private val repository: AvitoHunterRepository
) : ViewModel() {

    private val _events = MutableSharedFlow<UiText>(extraBufferCapacity = 8)
    val events: SharedFlow<UiText> = _events.asSharedFlow()

    val trashState: StateFlow<TrashSnapshot> = repository.trashFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = TrashSnapshot()
    )

    fun restoreTask(id: Long) = viewModelScope.launch {
        repository.restoreSearchTask(id)
        _events.emit(UiText(R.string.trash_toast_restored))
    }

    fun hardDeleteTask(id: Long) = viewModelScope.launch {
        repository.hardDeleteSearchTask(id)
    }

    fun restoreTemplate(id: Long) = viewModelScope.launch {
        repository.restoreTemplate(id)
        _events.emit(UiText(R.string.trash_toast_restored))
    }

    fun hardDeleteTemplate(id: Long) = viewModelScope.launch {
        repository.hardDeleteTemplate(id)
    }

    fun restoreBlacklistSeller(canonicalKey: String) = viewModelScope.launch {
        repository.restoreBlacklistSeller(canonicalKey)
        _events.emit(UiText(R.string.trash_toast_restored))
    }

    fun hardDeleteBlacklistSeller(canonicalKey: String) = viewModelScope.launch {
        repository.hardDeleteBlacklistSeller(canonicalKey)
    }

    fun restoreStopWord(word: String) = viewModelScope.launch {
        repository.restoreStopWord(word)
        _events.emit(UiText(R.string.trash_toast_restored))
    }

    fun hardDeleteStopWord(word: String) = viewModelScope.launch {
        repository.hardDeleteTrashedStopWord(word)
    }

    fun emptyAllTrash() = viewModelScope.launch {
        repository.emptyAllTrash()
        _events.emit(UiText(R.string.trash_toast_emptied))
    }
}
