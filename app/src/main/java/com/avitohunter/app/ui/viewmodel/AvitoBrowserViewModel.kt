package com.avitohunter.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.avitohunter.app.R
import com.avitohunter.app.data.repository.AvitoHunterRepository
import com.avitohunter.app.domain.logic.SellerUrlNormalizer
import com.avitohunter.app.ui.components.UiText
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class BrowserMode {
    PICK_SEARCH_URL,
    VIEW_LISTING,
    SOLVE_CAPTCHA
}

data class AvitoBrowserUiState(
    val currentUrl: String = "",
    val pageTitle: String = "",
    val detectedSellerUrl: String? = null,
    val detectedSellerCanonicalKey: String? = null,
    val detectedSellerName: String = "",
    val isSellerBlacklisted: Boolean = false,
    val isBlacklistActionBusy: Boolean = false,
    val captchaLooksSolved: Boolean = false,
    val activeBlacklistKeys: Set<String> = emptySet()
)

class AvitoBrowserViewModel(
    private val repository: AvitoHunterRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(AvitoBrowserUiState())
    val uiState: StateFlow<AvitoBrowserUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<UiText>(extraBufferCapacity = 8)
    val events: SharedFlow<UiText> = _events.asSharedFlow()

    init {
        viewModelScope.launch {
            repository.blacklistFlow.collect { sellers ->
                val activeKeys = sellers.filter { it.isEnabled }.map { it.canonicalKey }.toSet()
                val currentKey = _uiState.value.detectedSellerCanonicalKey
                _uiState.update {
                    it.copy(
                        activeBlacklistKeys = activeKeys,
                        isSellerBlacklisted = if (currentKey != null) {
                            sellers.any { s -> s.canonicalKey == currentKey }
                        } else {
                            it.isSellerBlacklisted
                        }
                    )
                }
            }
        }
    }

    fun onPageNavigated(url: String, title: String) {
        _uiState.update {
            it.copy(
                currentUrl = url,
                pageTitle = title,
                detectedSellerUrl = null,
                detectedSellerCanonicalKey = null,
                detectedSellerName = "",
                isSellerBlacklisted = false
            )
        }
    }

    fun onCaptchaSolvedDetected() {
        _uiState.update { it.copy(captchaLooksSolved = true) }
    }

    fun onSellerDetected(rawSellerUrl: String?, sellerName: String?) {
        val canonicalKey = rawSellerUrl?.let { SellerUrlNormalizer.normalize(it) }
        if (canonicalKey == null) {
            _uiState.update {
                it.copy(
                    detectedSellerUrl = null,
                    detectedSellerCanonicalKey = null,
                    detectedSellerName = "",
                    isSellerBlacklisted = false
                )
            }
            return
        }

        viewModelScope.launch {
            val exists = repository.isSellerBlacklisted(canonicalKey)
            _uiState.update {
                it.copy(
                    detectedSellerUrl = SellerUrlNormalizer.toFullUrl(canonicalKey),
                    detectedSellerCanonicalKey = canonicalKey,
                    detectedSellerName = sellerName.orEmpty().trim(),
                    isSellerBlacklisted = exists
                )
            }
        }
    }

    /** Добавляет продавца в ЧС и меняет визуальное состояние кнопки ТОЛЬКО после подтверждения записи в БД. */
    fun addDetectedSellerToBlacklist(onConfirmedAdded: () -> Unit) {
        val state = _uiState.value
        val sellerUrl = state.detectedSellerUrl ?: return
        if (state.isBlacklistActionBusy) return

        viewModelScope.launch {
            _uiState.update { it.copy(isBlacklistActionBusy = true) }
            try {
                val savedKey = repository.blacklistSeller(sellerUrl, state.detectedSellerName)
                val verified = savedKey != null && repository.isSellerBlacklisted(savedKey)
                _uiState.update { it.copy(isSellerBlacklisted = verified) }
                if (verified) {
                    onConfirmedAdded()
                    _events.emit(UiText(R.string.browser_toast_seller_blacklisted))
                }
            } finally {
                _uiState.update { it.copy(isBlacklistActionBusy = false) }
            }
        }
    }

    fun removeDetectedSellerFromBlacklist() {
        val key = _uiState.value.detectedSellerCanonicalKey ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBlacklistActionBusy = true) }
            try {
                repository.moveBlacklistSellerToTrash(key)
                _uiState.update { it.copy(isSellerBlacklisted = false) }
                _events.emit(UiText(R.string.browser_toast_seller_removed))
            } finally {
                _uiState.update { it.copy(isBlacklistActionBusy = false) }
            }
        }
    }

    fun addSelectedTextToStopWords(selectedText: String) {
        val cleaned = selectedText.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            val result = repository.addStopWordsRaw(cleaned)
            if (result.addedCount > 0) {
                _events.emit(UiText(R.string.browser_toast_stopword_added, listOf(cleaned.take(40))))
            } else {
                _events.emit(UiText(R.string.browser_toast_stopword_exists, listOf(cleaned.take(40))))
            }
        }
    }
}
