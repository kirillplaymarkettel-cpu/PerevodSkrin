package com.avitohunter.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.avitohunter.app.R
import com.avitohunter.app.data.repository.AvitoHunterRepository
import com.avitohunter.app.domain.model.FoundListing
import com.avitohunter.app.domain.model.PreparedReply
import com.avitohunter.app.domain.model.RateLimitDecision
import com.avitohunter.app.domain.model.ReplyStatus
import com.avitohunter.app.domain.model.WebViewJsEventType
import com.avitohunter.app.service.MonitorNotificationHelper
import com.avitohunter.app.ui.components.UiText
import com.avitohunter.app.ui.webview.AvitoWebSelectors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class WebViewAutomationStage {
    LOADING,
    OPENING_CHAT,
    READY_MANUAL_SEND,
    AUTO_SEND_COUNTDOWN,
    SENT,
    AUTH_REQUIRED,
    SELECTOR_FALLBACK,
    RATE_LIMITED,
    SELLER_COOLDOWN
}

data class AvitoWebViewUiState(
    val isInitialized: Boolean = false,
    val isLoginOnly: Boolean = false,
    val initialUrl: String = "",
    val listing: FoundListing? = null,
    val preparedReply: PreparedReply? = null,
    val autoSendEnabled: Boolean = false,
    val stage: WebViewAutomationStage = WebViewAutomationStage.LOADING,
    val countdownSecondsLeft: Int = 0,
    val showAutoSendRiskDialog: Boolean = false
)

sealed interface WebViewCommand {
    data class ExecuteJs(val script: String) : WebViewCommand
    data class CopyFallbackToClipboard(val text: String) : WebViewCommand
    data class ShowToast(val message: UiText) : WebViewCommand
    data object CloseScreen : WebViewCommand
}

class AvitoWebViewViewModel(
    private val repository: AvitoHunterRepository,
    private val notificationHelper: MonitorNotificationHelper
) : ViewModel() {

    private val _uiState = MutableStateFlow(AvitoWebViewUiState())
    val uiState: StateFlow<AvitoWebViewUiState> = _uiState.asStateFlow()

    private val _commands = MutableSharedFlow<WebViewCommand>(extraBufferCapacity = 8)
    val commands: SharedFlow<WebViewCommand> = _commands.asSharedFlow()

    private var autoSendJob: Job? = null
    private var openChatAttempted = false
    private var insertAttemptedAfterOpen = false
    private var currentListingId: Long? = null

    fun initialize(listingId: Long?) {
        if (listingId == null || listingId <= 0L) {
            currentListingId = null
            _uiState.value = AvitoWebViewUiState(
                isInitialized = true,
                isLoginOnly = true,
                initialUrl = AvitoWebSelectors.AVITO_LOGIN_URL,
                stage = WebViewAutomationStage.LOADING
            )
            return
        }

        if (currentListingId == listingId && _uiState.value.isInitialized && _uiState.value.listing != null) {
            return
        }
        currentListingId = listingId
        openChatAttempted = false
        insertAttemptedAfterOpen = false
        autoSendJob?.cancel()

        viewModelScope.launch {
            val listing = repository.getListingById(listingId)
            val settings = repository.getAppSettings()
            if (listing == null) {
                _commands.emit(WebViewCommand.CloseScreen)
                return@launch
            }

            val prepared = repository.prepareReplyForListing(listing)
            _uiState.value = AvitoWebViewUiState(
                isInitialized = true,
                isLoginOnly = false,
                initialUrl = listing.listingUrl,
                listing = listing,
                preparedReply = prepared,
                autoSendEnabled = settings.webViewAutoSendEnabled,
                stage = WebViewAutomationStage.LOADING
            )
            if (prepared == null) {
                _commands.emit(
                    WebViewCommand.ShowToast(UiText(R.string.monitor_toast_no_active_templates))
                )
            }
        }
    }

    fun onPageFinished(url: String?) {
        val state = _uiState.value
        if (!state.isInitialized || state.isLoginOnly || url.isNullOrBlank()) return
        if (state.stage == WebViewAutomationStage.SENT) return

        viewModelScope.launch {
            if (!openChatAttempted) {
                openChatAttempted = true
                _uiState.update { it.copy(stage = WebViewAutomationStage.OPENING_CHAT) }
                delay(700L)
                _commands.emit(WebViewCommand.ExecuteJs(AvitoWebSelectors.buildOpenChatScript()))
            } else if (!insertAttemptedAfterOpen && url.contains("/messenger", ignoreCase = true)) {
                insertAttemptedAfterOpen = true
                delay(900L)
                insertPreparedText()
            }
        }
    }

    fun onJsEvent(rawType: String, detail: String) {
        val eventType = runCatching { WebViewJsEventType.valueOf(rawType) }.getOrNull() ?: return
        val state = _uiState.value
        if (state.isLoginOnly) return

        when (eventType) {
            WebViewJsEventType.AUTH_REQUIRED -> {
                autoSendJob?.cancel()
                _uiState.update { it.copy(stage = WebViewAutomationStage.AUTH_REQUIRED) }
            }

            WebViewJsEventType.CHAT_BUTTON_CLICKED -> {
                viewModelScope.launch {
                    delay(1_400L)
                    insertAttemptedAfterOpen = true
                    insertPreparedText()
                }
            }

            WebViewJsEventType.ALREADY_IN_CHAT -> {
                insertAttemptedAfterOpen = true
                insertPreparedText()
            }

            WebViewJsEventType.TEXT_INSERTED -> {
                onTextSuccessfullyInserted()
            }

            WebViewJsEventType.MESSAGE_SENT -> {
                autoSendJob?.cancel()
                _uiState.update {
                    it.copy(stage = WebViewAutomationStage.SENT, countdownSecondsLeft = 0)
                }
                val listing = state.listing
                val replyText = state.preparedReply?.renderedText
                if (listing != null && !replyText.isNullOrBlank()) {
                    viewModelScope.launch {
                        repository.recordReplyEvent(
                            listingId = listing.id,
                            avitoItemId = listing.avitoItemId,
                            sellerCanonicalKey = listing.sellerCanonicalKey,
                            status = ReplyStatus.SENT,
                            usedText = replyText
                        )
                        notificationHelper.notifyAutoReplySent(listing.title)
                    }
                }
            }

            WebViewJsEventType.SELECTOR_NOT_FOUND, WebViewJsEventType.SCRIPT_ERROR -> {
                autoSendJob?.cancel()
                _uiState.update { it.copy(stage = WebViewAutomationStage.SELECTOR_FALLBACK) }
                val text = state.preparedReply?.renderedText
                if (!text.isNullOrBlank()) {
                    viewModelScope.launch {
                        _commands.emit(WebViewCommand.CopyFallbackToClipboard(text))
                        _commands.emit(
                            WebViewCommand.ShowToast(UiText(R.string.webview_toast_fallback_copied))
                        )
                    }
                }
            }
        }
    }

    fun switchTemplate() {
        val listing = _uiState.value.listing ?: return
        val currentTemplateId = _uiState.value.preparedReply?.templateId
        autoSendJob?.cancel()

        viewModelScope.launch {
            val next = repository.prepareReplyForListing(
                listing = listing,
                excludeTemplateId = currentTemplateId
            )
            if (next != null) {
                _uiState.update {
                    it.copy(
                        preparedReply = next,
                        stage = WebViewAutomationStage.READY_MANUAL_SEND,
                        countdownSecondsLeft = 0
                    )
                }
                _commands.emit(
                    WebViewCommand.ShowToast(
                        UiText(R.string.monitor_toast_template_switched, listOf(next.templateTitle))
                    )
                )
            } else {
                _commands.emit(
                    WebViewCommand.ShowToast(UiText(R.string.monitor_toast_no_active_templates))
                )
            }
        }
    }

    fun insertPreparedText() {
        val text = _uiState.value.preparedReply?.renderedText
        if (text.isNullOrBlank()) {
            viewModelScope.launch {
                _commands.emit(
                    WebViewCommand.ShowToast(UiText(R.string.monitor_toast_no_active_templates))
                )
            }
            return
        }
        viewModelScope.launch {
            _commands.emit(WebViewCommand.ExecuteJs(AvitoWebSelectors.buildInsertMessageScript(text)))
        }
    }

    fun onAutoSendToggleRequested(enable: Boolean) {
        if (enable) {
            _uiState.update { it.copy(showAutoSendRiskDialog = true) }
        } else {
            autoSendJob?.cancel()
            _uiState.update {
                it.copy(
                    autoSendEnabled = false,
                    countdownSecondsLeft = 0,
                    stage = if (it.stage == WebViewAutomationStage.AUTO_SEND_COUNTDOWN) {
                        WebViewAutomationStage.READY_MANUAL_SEND
                    } else {
                        it.stage
                    }
                )
            }
            viewModelScope.launch {
                repository.updateAppSettings { it.copy(webViewAutoSendEnabled = false) }
            }
        }
    }

    fun confirmEnableAutoSend() {
        _uiState.update { it.copy(showAutoSendRiskDialog = false, autoSendEnabled = true) }
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(webViewAutoSendEnabled = true) }
        }
    }

    fun dismissAutoSendDialog() {
        _uiState.update { it.copy(showAutoSendRiskDialog = false) }
    }

    fun blacklistCurrentSeller() {
        val listing = _uiState.value.listing ?: return
        autoSendJob?.cancel()
        viewModelScope.launch {
            repository.blacklistSeller(listing.sellerUrl, listing.sellerName)
            _commands.emit(WebViewCommand.ShowToast(UiText(R.string.webview_toast_blacklisted)))
            _commands.emit(WebViewCommand.CloseScreen)
        }
    }

    private fun onTextSuccessfullyInserted() {
        val state = _uiState.value
        val listing = state.listing ?: return
        val text = state.preparedReply?.renderedText.orEmpty()

        viewModelScope.launch {
            repository.recordReplyEvent(
                listingId = listing.id,
                avitoItemId = listing.avitoItemId,
                sellerCanonicalKey = listing.sellerCanonicalKey,
                status = ReplyStatus.CHAT_OPENED,
                usedText = text
            )

            if (!state.autoSendEnabled) {
                _uiState.update { it.copy(stage = WebViewAutomationStage.READY_MANUAL_SEND) }
                return@launch
            }

            when (val limitDecision = repository.checkReplyRateLimit(listing.sellerCanonicalKey)) {
                is RateLimitDecision.SellerCooldownActive -> {
                    _uiState.update { it.copy(stage = WebViewAutomationStage.SELLER_COOLDOWN) }
                    _commands.emit(
                        WebViewCommand.ShowToast(UiText(R.string.monitor_warn_seller_24h))
                    )
                }

                is RateLimitDecision.HourlyLimitExceeded -> {
                    _uiState.update { it.copy(stage = WebViewAutomationStage.RATE_LIMITED) }
                    _commands.emit(
                        WebViewCommand.ShowToast(
                            UiText(
                                R.string.monitor_warn_hourly_limit,
                                listOf(limitDecision.sentInLastHour, limitDecision.hourlyLimit)
                            )
                        )
                    )
                }

                is RateLimitDecision.Allowed -> {
                    startAutoSendCountdown(limitDecision.humanDelayMillis)
                }
            }
        }
    }

    private fun startAutoSendCountdown(delayMillis: Long) {
        autoSendJob?.cancel()
        autoSendJob = viewModelScope.launch {
            val totalSeconds = ((delayMillis + 999L) / 1_000L).toInt().coerceAtLeast(4)
            for (sec in totalSeconds downTo 1) {
                if (!_uiState.value.autoSendEnabled) {
                    _uiState.update {
                        it.copy(stage = WebViewAutomationStage.READY_MANUAL_SEND, countdownSecondsLeft = 0)
                    }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        stage = WebViewAutomationStage.AUTO_SEND_COUNTDOWN,
                        countdownSecondsLeft = sec
                    )
                }
                delay(1_000L)
            }
            if (_uiState.value.autoSendEnabled) {
                _commands.emit(WebViewCommand.ExecuteJs(AvitoWebSelectors.buildClickSendScript()))
            }
        }
    }

    override fun onCleared() {
        autoSendJob?.cancel()
        super.onCleared()
    }
}
