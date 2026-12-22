package com.avitohunter.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.avitohunter.app.R
import com.avitohunter.app.data.repository.AvitoHunterRepository
import com.avitohunter.app.domain.logic.MessageTemplateEngine
import com.avitohunter.app.domain.model.AppSettings
import com.avitohunter.app.domain.model.MessageTemplate
import com.avitohunter.app.domain.model.TemplateOrderMode
import com.avitohunter.app.ui.components.UiText
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TemplatesUiState(
    val templates: List<MessageTemplate> = emptyList(),
    val orderMode: TemplateOrderMode = TemplateOrderMode.RANDOM_NO_REPEAT,
    val variablesEnabled: Boolean = false,
    val synonymizerEnabled: Boolean = false
)

sealed interface TemplatesUiEvent {
    data class ShowToast(val text: UiText) : TemplatesUiEvent
    data class ShowTemplateTrashedUndo(val templateId: Long, val title: String) : TemplatesUiEvent
}

class TemplatesViewModel(
    private val repository: AvitoHunterRepository,
    private val templateEngine: MessageTemplateEngine
) : ViewModel() {

    private val _events = MutableSharedFlow<TemplatesUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<TemplatesUiEvent> = _events.asSharedFlow()

    val uiState: StateFlow<TemplatesUiState> = combine(
        repository.templatesFlow,
        repository.appSettingsFlow
    ) { templates: List<MessageTemplate>, settings: AppSettings ->
        TemplatesUiState(
            templates = templates,
            orderMode = settings.templateOrderMode,
            variablesEnabled = settings.templateVariablesEnabled,
            synonymizerEnabled = settings.templateSynonymizerEnabled
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = TemplatesUiState()
    )

    fun saveTemplate(
        existingId: Long,
        title: String,
        body: String,
        isEnabled: Boolean = true,
        onSaved: () -> Unit
    ) {
        val cleanTitle = title.trim()
        val cleanBody = body.trim()
        if (cleanTitle.isEmpty() || cleanBody.isEmpty()) {
            viewModelScope.launch {
                _events.emit(TemplatesUiEvent.ShowToast(UiText(R.string.templates_toast_blank_error)))
            }
            return
        }
        viewModelScope.launch {
            repository.upsertTemplate(
                MessageTemplate(
                    id = existingId,
                    title = cleanTitle,
                    body = cleanBody,
                    isEnabled = isEnabled,
                    isDeleted = false
                )
            )
            _events.emit(TemplatesUiEvent.ShowToast(UiText(R.string.templates_toast_saved)))
            onSaved()
        }
    }

    fun setTemplateEnabled(id: Long, enabled: Boolean) {
        viewModelScope.launch { repository.setTemplateEnabled(id, enabled) }
    }

    fun moveTemplateToTrash(template: MessageTemplate) {
        viewModelScope.launch {
            repository.moveTemplateToTrash(template.id)
            _events.emit(TemplatesUiEvent.ShowTemplateTrashedUndo(template.id, template.title))
        }
    }

    fun undoTemplateTrash(id: Long) {
        viewModelScope.launch { repository.restoreTemplate(id) }
    }

    fun setOrderMode(mode: TemplateOrderMode) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(templateOrderMode = mode) }
        }
    }

    fun setVariablesEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(templateVariablesEnabled = enabled) }
        }
    }

    fun setSynonymizerEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(templateSynonymizerEnabled = enabled) }
        }
    }

    fun buildLivePreview(
        rawBody: String,
        sampleModel: String,
        samplePriceRub: Int = 78_500
    ): String {
        val state = uiState.value
        return templateEngine.renderText(
            rawBody = rawBody,
            modelTitle = sampleModel,
            priceRub = samplePriceRub,
            enableVariables = state.variablesEnabled,
            enableSynonymizer = state.synonymizerEnabled
        )
    }
}
