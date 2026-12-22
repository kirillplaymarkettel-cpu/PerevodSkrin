package com.avitohunter.app.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.avitohunter.app.R
import com.avitohunter.app.data.io.TxtFileManager
import com.avitohunter.app.data.repository.AvitoHunterRepository
import com.avitohunter.app.domain.logic.FilterValidator
import com.avitohunter.app.domain.logic.StopWordsManager
import com.avitohunter.app.domain.model.BlacklistedSeller
import com.avitohunter.app.domain.model.FilterConfig
import com.avitohunter.app.domain.model.StopWordPreset
import com.avitohunter.app.domain.model.ValidationError
import com.avitohunter.app.domain.model.WhiteWordsMatchMode
import com.avitohunter.app.ui.components.UiText
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

data class FiltersBlacklistUiState(
    val filterConfig: FilterConfig = FilterConfig(),
    val blacklist: List<BlacklistedSeller> = emptyList(),
    val filteredBlacklist: List<BlacklistedSeller> = emptyList(),
    val blacklistSearchQuery: String = "",
    val validationErrors: Set<ValidationError> = emptySet(),
    val autoSavedBadgeVisible: Boolean = false
)

sealed interface FiltersUiEvent {
    data class ShowToast(val text: UiText) : FiltersUiEvent
    data class ShowStopWordUndo(val word: String) : FiltersUiEvent
    data class ShowBlacklistUndo(val canonicalKey: String) : FiltersUiEvent
}

class FiltersBlacklistViewModel(
    private val repository: AvitoHunterRepository,
    private val txtFileManager: TxtFileManager
) : ViewModel() {

    private val searchQueryFlow = MutableStateFlow("")
    private val validationErrorsFlow = MutableStateFlow<Set<ValidationError>>(emptySet())
    private val autoSavedBadgeFlow = MutableStateFlow(false)

    private var badgeHideJob: Job? = null
    private var autoSaveWordsJob: Job? = null
    private var autoSaveSellerJob: Job? = null

    private val _events = MutableSharedFlow<FiltersUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<FiltersUiEvent> = _events.asSharedFlow()

    val uiState: StateFlow<FiltersBlacklistUiState> = combine(
        repository.filterConfigFlow,
        repository.blacklistFlow,
        searchQueryFlow,
        validationErrorsFlow,
        autoSavedBadgeFlow
    ) { config, blacklist, query, errors, savedBadge ->
        val trimmed = query.trim().lowercase(Locale.ROOT)
        val filtered = if (trimmed.isEmpty()) {
            blacklist
        } else {
            blacklist.filter { entry ->
                entry.canonicalKey.lowercase(Locale.ROOT).contains(trimmed) ||
                    entry.note.lowercase(Locale.ROOT).contains(trimmed)
            }
        }
        FiltersBlacklistUiState(
            filterConfig = config,
            blacklist = blacklist,
            filteredBlacklist = filtered,
            blacklistSearchQuery = query,
            validationErrors = errors,
            autoSavedBadgeVisible = savedBadge
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = FiltersBlacklistUiState()
    )

    fun setStopWordsMasterEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateFilterConfig { it.copy(stopWordsMasterEnabled = enabled) }
            flashAutoSaved()
        }
    }

    fun setBlacklistMasterEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateFilterConfig { it.copy(blacklistMasterEnabled = enabled) }
            flashAutoSaved()
        }
    }

    fun addStopWords(rawInput: String) {
        if (rawInput.isBlank()) return
        viewModelScope.launch {
            val merged = repository.addStopWordsRaw(rawInput)
            _events.emit(
                FiltersUiEvent.ShowToast(
                    UiText(R.string.stopwords_toast_merged, listOf(merged.addedCount, merged.duplicateCount))
                )
            )
        }
    }

    fun loadStopWordPreset(preset: StopWordPreset) {
        viewModelScope.launch {
            val current = repository.getFilterConfig()
            val merged = StopWordsManager.mergePreset(current.stopWords, preset)
            repository.saveFilterConfig(current.copy(stopWords = merged.merged))
            _events.emit(
                FiltersUiEvent.ShowToast(
                    UiText(R.string.stopwords_toast_merged, listOf(merged.addedCount, merged.duplicateCount))
                )
            )
        }
    }

    fun toggleStopWordPaused(word: String) {
        viewModelScope.launch {
            repository.toggleStopWordPaused(word)
            flashAutoSaved()
        }
    }

    fun moveStopWordToTrash(word: String) {
        viewModelScope.launch {
            repository.moveStopWordToTrash(word)
            _events.emit(FiltersUiEvent.ShowStopWordUndo(word))
        }
    }

    fun undoStopWordTrash(word: String) {
        viewModelScope.launch { repository.restoreStopWord(word) }
    }

    fun moveAllStopWordsToTrash() {
        viewModelScope.launch {
            repository.moveAllStopWordsToTrash()
            _events.emit(FiltersUiEvent.ShowToast(UiText(R.string.stopwords_toast_cleared)))
        }
    }

    fun importStopWordsFromUri(uri: Uri) {
        viewModelScope.launch {
            txtFileManager.readText(uri)
                .onSuccess { content ->
                    val merged = repository.addStopWordsRaw(content)
                    _events.emit(
                        FiltersUiEvent.ShowToast(
                            UiText(
                                R.string.stopwords_toast_merged,
                                listOf(merged.addedCount, merged.duplicateCount)
                            )
                        )
                    )
                }
                .onFailure {
                    _events.emit(FiltersUiEvent.ShowToast(UiText(R.string.stopwords_toast_io_error)))
                }
        }
    }

    fun exportStopWordsToUri(uri: Uri) {
        viewModelScope.launch {
            val words = repository.getFilterConfig().stopWords
            val formatted = StopWordsManager.formatForExport(words)
            txtFileManager.writeText(uri, formatted)
                .onSuccess { _events.emit(FiltersUiEvent.ShowToast(UiText(R.string.stopwords_toast_exported))) }
                .onFailure { _events.emit(FiltersUiEvent.ShowToast(UiText(R.string.stopwords_toast_io_error))) }
        }
    }

    /** Автосохранение белых и обязательных слов с debounce 450 мс. */
    fun scheduleWordsAutoSave(
        requiredWordsRaw: String,
        whiteWordsRaw: String,
        matchMode: WhiteWordsMatchMode
    ) {
        autoSaveWordsJob?.cancel()
        autoSaveWordsJob = viewModelScope.launch {
            delay(450L)
            repository.updateFilterConfig { current ->
                current.copy(
                    requiredModelWords = FilterValidator.parseCommaSeparatedWords(requiredWordsRaw),
                    whiteWords = FilterValidator.parseCommaSeparatedWords(whiteWordsRaw),
                    whiteWordsMatchMode = matchMode
                )
            }
            flashAutoSaved()
        }
    }

    /** Автосохранение фильтра продавца с debounce 450 мс. */
    fun scheduleSellerAutoSave(
        minRating: Double?,
        minReviews: Int,
        showWithoutReviews: Boolean,
        minAccountAgeMonths: Int,
        maxActiveListings: Int,
        privateSellersOnly: Boolean
    ) {
        autoSaveSellerJob?.cancel()
        autoSaveSellerJob = viewModelScope.launch {
            delay(450L)
            val current = repository.getFilterConfig()
            val candidate = current.copy(
                minSellerRating = minRating,
                minSellerReviews = minReviews,
                showSellersWithoutReviews = showWithoutReviews,
                minAccountAgeMonths = minAccountAgeMonths,
                maxActiveListings = maxActiveListings,
                privateSellersOnly = privateSellersOnly
            )
            val validation = FilterValidator.validateFilters(candidate)
            if (!validation.isValid) {
                validationErrorsFlow.value = validation.errors
                return@launch
            }
            validationErrorsFlow.value = emptySet()
            repository.saveFilterConfig(candidate)
            flashAutoSaved()
        }
    }

    fun setBlacklistSearchQuery(query: String) {
        searchQueryFlow.value = query
    }

    fun addBlacklistBatch(rawUrls: String) {
        if (rawUrls.isBlank()) return
        viewModelScope.launch {
            val result = repository.importBlacklistBatch(rawUrls)
            _events.emit(
                FiltersUiEvent.ShowToast(
                    UiText(
                        R.string.blacklist_toast_import_summary,
                        listOf(result.addedCount, result.duplicateCount, result.errorCount)
                    )
                )
            )
        }
    }

    fun toggleBlacklistSellerEnabled(seller: BlacklistedSeller) {
        viewModelScope.launch {
            repository.setBlacklistSellerEnabled(seller.canonicalKey, !seller.isEnabled)
            flashAutoSaved()
        }
    }

    fun moveBlacklistSellerToTrash(canonicalKey: String) {
        viewModelScope.launch {
            repository.moveBlacklistSellerToTrash(canonicalKey)
            _events.emit(FiltersUiEvent.ShowBlacklistUndo(canonicalKey))
        }
    }

    fun undoBlacklistTrash(canonicalKey: String) {
        viewModelScope.launch { repository.restoreBlacklistSeller(canonicalKey) }
    }

    fun moveAllBlacklistToTrash() {
        viewModelScope.launch {
            repository.moveAllBlacklistToTrash()
            _events.emit(FiltersUiEvent.ShowToast(UiText(R.string.blacklist_toast_cleared)))
        }
    }

    fun importBlacklistFromUri(uri: Uri) {
        viewModelScope.launch {
            txtFileManager.readText(uri)
                .onSuccess { content ->
                    val result = repository.importBlacklistBatch(content)
                    _events.emit(
                        FiltersUiEvent.ShowToast(
                            UiText(
                                R.string.blacklist_toast_import_summary,
                                listOf(result.addedCount, result.duplicateCount, result.errorCount)
                            )
                        )
                    )
                }
                .onFailure {
                    _events.emit(FiltersUiEvent.ShowToast(UiText(R.string.blacklist_toast_io_error)))
                }
        }
    }

    fun exportBlacklistToUri(uri: Uri) {
        viewModelScope.launch {
            val content = uiState.value.blacklist
                .joinToString(separator = "\n") { it.originalUrl }
            txtFileManager.writeText(uri, content)
                .onSuccess { _events.emit(FiltersUiEvent.ShowToast(UiText(R.string.blacklist_toast_exported))) }
                .onFailure { _events.emit(FiltersUiEvent.ShowToast(UiText(R.string.blacklist_toast_io_error))) }
        }
    }

    private fun flashAutoSaved() {
        badgeHideJob?.cancel()
        badgeHideJob = viewModelScope.launch {
            autoSavedBadgeFlow.value = true
            delay(1_800L)
            autoSavedBadgeFlow.value = false
        }
    }
}
