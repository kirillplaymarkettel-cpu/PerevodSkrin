package com.avitohunter.app.ui.viewmodel

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.avitohunter.app.R
import com.avitohunter.app.data.backup.ConfigBackupManager
import com.avitohunter.app.data.io.DiagnosticLogStore
import com.avitohunter.app.data.io.TxtFileManager
import com.avitohunter.app.data.io.TxtLogWriter
import com.avitohunter.app.service.MonitorNotificationHelper
import com.avitohunter.app.data.repository.AvitoHunterRepository
import com.avitohunter.app.domain.logic.FilterValidator
import com.avitohunter.app.domain.model.AppSettings
import com.avitohunter.app.domain.model.ReminderSoundSource
import com.avitohunter.app.domain.model.SwipeActionMode
import com.avitohunter.app.domain.model.BackupImportMode
import com.avitohunter.app.domain.model.BackupParseError
import com.avitohunter.app.domain.model.BackupParseResult
import com.avitohunter.app.domain.model.ForegroundServiceMode
import com.avitohunter.app.domain.model.NightBehavior
import com.avitohunter.app.domain.model.ProxyType
import com.avitohunter.app.domain.model.ResponseMode
import com.avitohunter.app.domain.model.ScrapeEngineMode
import com.avitohunter.app.domain.model.ThemeMode
import com.avitohunter.app.domain.model.ValidatedBackupPreview
import com.avitohunter.app.domain.model.ValidationError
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

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val validationErrors: Set<ValidationError> = emptySet(),
    val pendingBackupPreview: ValidatedBackupPreview? = null,
    val isBackupBusy: Boolean = false,
    val autoSavedBadgeVisible: Boolean = false,
    val trashCount: Int = 0,
    val diagnosticLogLines: List<String> = emptyList()
)

class SettingsViewModel(
    private val repository: AvitoHunterRepository,
    private val txtFileManager: TxtFileManager,
    private val txtLogWriter: TxtLogWriter,
    private val notificationHelper: MonitorNotificationHelper,
    private val backupManager: ConfigBackupManager
) : ViewModel() {

    private val validationErrorsFlow = MutableStateFlow<Set<ValidationError>>(emptySet())
    private val pendingPreviewFlow = MutableStateFlow<ValidatedBackupPreview?>(null)
    private val isBackupBusyFlow = MutableStateFlow(false)
    private val autoSavedBadgeFlow = MutableStateFlow(false)

    private var antiBanAutoSaveJob: Job? = null
    private var badgeHideJob: Job? = null

    private val _events = MutableSharedFlow<UiText>(extraBufferCapacity = 8)
    val events: SharedFlow<UiText> = _events.asSharedFlow()

    private val baseStateFlow = combine(
        repository.appSettingsFlow,
        validationErrorsFlow,
        pendingPreviewFlow,
        isBackupBusyFlow,
        autoSavedBadgeFlow
    ) { settings, errors, preview, busy, savedBadge ->
        SettingsUiState(
            settings = settings,
            validationErrors = errors,
            pendingBackupPreview = preview,
            isBackupBusy = busy,
            autoSavedBadgeVisible = savedBadge
        )
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        baseStateFlow,
        repository.trashFlow,
        DiagnosticLogStore.logLinesFlow
    ) { base, trash, diagLines ->
        base.copy(
            trashCount = trash.totalCount,
            diagnosticLogLines = diagLines
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState()
    )

    fun setResponseMode(mode: ResponseMode) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(responseMode = mode) }
            flashAutoSaved()
        }
    }

    fun setForegroundServiceMode(mode: ForegroundServiceMode) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(foregroundServiceMode = mode) }
            flashAutoSaved()
        }
    }

    fun setScrapeEngineMode(mode: ScrapeEngineMode) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(scrapeEngineMode = mode) }
            flashAutoSaved()
        }
    }

    fun setMaxFeedListings(limit: Int) {
        viewModelScope.launch {
            val safe = limit.coerceIn(10, 200)
            repository.updateAppSettings { it.copy(maxFeedListings = safe) }
            flashAutoSaved()
        }
    }

    fun setPreferredBrowserPackage(packageName: String) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(preferredBrowserPackage = packageName) }
            flashAutoSaved()
        }
    }

    fun setNotificationSoundEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(notificationSoundEnabled = enabled) }
            flashAutoSaved()
        }
    }

    fun setNotificationVibrationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(notificationVibrationEnabled = enabled) }
            flashAutoSaved()
        }
    }

    fun setWakeScreenOnListing(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(wakeScreenOnListing = enabled) }
            flashAutoSaved()
        }
    }

    fun openNotificationSoundSettings(context: Context) {
        notificationHelper.openListingsChannelSettings(context, soundEnabled = uiState.value.settings.notificationSoundEnabled, vibrate = uiState.value.settings.notificationVibrationEnabled)
    }

    fun openOrShareLogFile(context: Context, share: Boolean) {
        viewModelScope.launch {
            val settings = repository.getAppSettings()
            val uri = txtLogWriter.resolveReadableLogUri(settings.logFileUri)
            if (uri == null) {
                _events.emit(UiText(R.string.monitor_toast_log_not_created))
                return@launch
            }
            val intent = if (share) {
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }.let { Intent.createChooser(it, context.getString(R.string.monitor_share_log_chooser)) }
            } else {
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "text/plain")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            try {
                context.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                _events.emit(UiText(R.string.monitor_toast_no_app_for_txt))
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(themeMode = mode) }
        }
    }

    fun setAssistAutoSendEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(assistAutoSendEnabled = enabled) }
            flashAutoSaved()
        }
    }

    fun setNightModeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(nightModeEnabled = enabled) }
            flashAutoSaved()
        }
    }

    fun setNightStartTime(hour: Int, minute: Int) {
        viewModelScope.launch {
            repository.updateAppSettings {
                it.copy(
                    nightStartHour = hour.coerceIn(0, 23),
                    nightStartMinute = minute.coerceIn(0, 59)
                )
            }
            flashAutoSaved()
        }
    }

    fun setNightEndTime(hour: Int, minute: Int) {
        viewModelScope.launch {
            repository.updateAppSettings {
                it.copy(
                    nightEndHour = hour.coerceIn(0, 23),
                    nightEndMinute = minute.coerceIn(0, 59)
                )
            }
            flashAutoSaved()
        }
    }

    fun setNightBehavior(behavior: NightBehavior) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(nightBehavior = behavior) }
            flashAutoSaved()
        }
    }

    fun scheduleAntiBanAndProxyAutoSave(
        minIntervalSec: Int,
        maxIntervalSec: Int,
        maxMessagesPerHour: Int,
        proxyType: ProxyType,
        proxyHost: String,
        proxyPort: Int?,
        proxyUsername: String,
        proxyPassword: String
    ) {
        antiBanAutoSaveJob?.cancel()
        antiBanAutoSaveJob = viewModelScope.launch {
            delay(500L)
            val current = repository.getAppSettings()
            val candidate = current.copy(
                checkIntervalMinSec = minIntervalSec,
                checkIntervalMaxSec = maxIntervalSec,
                maxAutoMessagesPerHour = maxMessagesPerHour,
                proxyType = proxyType,
                proxyHost = proxyHost.trim(),
                proxyPort = proxyPort,
                proxyUsername = proxyUsername.trim(),
                proxyPassword = proxyPassword
            )
            val validation = FilterValidator.validateSettings(candidate)
            if (!validation.isValid) {
                validationErrorsFlow.value = validation.errors
                return@launch
            }
            validationErrorsFlow.value = emptySet()
            repository.saveAppSettings(candidate)
            flashAutoSaved()
        }
    }

    fun addDemoListings() {
        viewModelScope.launch {
            repository.insertDemoListings()
            _events.emit(UiText(R.string.monitor_toast_demo_added))
        }
    }

    fun onCustomLogFileSelected(context: Context, uri: Uri) {
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, flags)
        }
        val displayName = txtFileManager.resolveDisplayName(uri)
        viewModelScope.launch {
            repository.updateAppSettings {
                it.copy(
                    logFileUri = uri.toString(),
                    logFileDisplayName = displayName
                )
            }
            _events.emit(UiText(R.string.settings_toast_log_selected, listOf(displayName)))
        }
    }

    fun resetCustomLogFile() {
        viewModelScope.launch {
            repository.updateAppSettings {
                it.copy(logFileUri = null, logFileDisplayName = null)
            }
            _events.emit(UiText(R.string.settings_toast_log_reset))
        }
    }

    fun exportBackupToUri(uri: Uri) {
        if (isBackupBusyFlow.value) return
        viewModelScope.launch {
            isBackupBusyFlow.value = true
            try {
                backupManager.exportToUri(uri)
                    .onSuccess { _events.emit(UiText(R.string.backup_toast_export_ok)) }
                    .onFailure { _events.emit(UiText(R.string.backup_error_invalid_file)) }
            } finally {
                isBackupBusyFlow.value = false
            }
        }
    }

    fun parseBackupFromUri(uri: Uri) {
        if (isBackupBusyFlow.value) return
        viewModelScope.launch {
            isBackupBusyFlow.value = true
            try {
                backupManager.parseFromUri(uri)
                    .onSuccess { result ->
                        when (result) {
                            is BackupParseResult.Valid -> {
                                pendingPreviewFlow.value = result.preview
                            }
                            is BackupParseResult.Invalid -> {
                                val errRes = when (result.error) {
                                    BackupParseError.UNSUPPORTED_SCHEMA_VERSION ->
                                        R.string.backup_error_unsupported_version
                                    BackupParseError.EMPTY_CONTENT,
                                    BackupParseError.INVALID_JSON_SYNTAX ->
                                        R.string.backup_error_invalid_file
                                }
                                _events.emit(UiText(errRes))
                            }
                        }
                    }
                    .onFailure {
                        _events.emit(UiText(R.string.backup_error_invalid_file))
                    }
            } finally {
                isBackupBusyFlow.value = false
            }
        }
    }

    fun confirmBackupImport(mode: BackupImportMode) {
        val preview = pendingPreviewFlow.value ?: return
        pendingPreviewFlow.value = null

        viewModelScope.launch {
            isBackupBusyFlow.value = true
            try {
                backupManager.applyValidatedBackup(preview.snapshot, mode)
                    .onSuccess { report ->
                        _events.emit(
                            UiText(
                                R.string.backup_toast_import_ok,
                                listOf(
                                    report.tasksAddedOrSet,
                                    report.stopWordsAddedOrSet,
                                    report.blacklistAddedOrSet,
                                    report.templatesAddedOrSet
                                )
                            )
                        )
                    }
                    .onFailure {
                        _events.emit(UiText(R.string.backup_error_invalid_file))
                    }
            } finally {
                isBackupBusyFlow.value = false
            }
        }
    }

    fun dismissBackupImportDialog() {
        pendingPreviewFlow.value = null
    }

    private suspend fun buildDiagnosticHeaderLines(): List<String> {
        val s = repository.getAppSettings()
        val f = repository.getFilterConfig()
        val tasks = repository.getEnabledSearchTasks()
        val blCount = repository.getEnabledBlacklistKeys().size
        val seenCount = repository.getSeenItemIds().size
        return buildList {
            add("Settings: engine=${s.scrapeEngineMode}, interval=${s.checkIntervalMinSec}-${s.checkIntervalMaxSec}s, proxy=${s.proxyType}, night=${s.nightModeEnabled}(${s.nightBehavior}), feedLimit=${s.maxFeedListings}, showBL=${s.showBlacklistedInFeed}")
            add("Filters: stopWords=${f.stopWords.size}(master=${f.stopWordsMasterEnabled}), reqWords=${f.requiredModelWords}, whiteWords=${f.whiteWords}(${f.whiteWordsMatchMode}), rating=${f.minSellerRating}, reviews=${f.minSellerReviews}, ageM=${f.minAccountAgeMonths}, maxAct=${f.maxActiveListings}, privOnly=${f.privateSellersOnly}, blActive=$blCount(master=${f.blacklistMasterEnabled})")
            add("DB: seenIds=$seenCount, enabledTasks=${tasks.size}")
            tasks.forEach { t ->
                add("  Task[${t.id}]: '${t.name}' baseInit=${t.isInitializedBaseline} price=${t.minPriceRub}..${t.maxPriceRub} rules=${t.numericRules.size} url=${t.url}")
            }
        }
    }

    fun copyDiagnosticLog(context: Context) {
        viewModelScope.launch {
            val report = DiagnosticLogStore.buildReportText(buildDiagnosticHeaderLines())
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("AvitoHunterDiagnosticLog", report))
            _events.emit(UiText(R.string.settings_diag_toast_copied))
        }
    }

    fun shareDiagnosticLog(context: Context) {
        viewModelScope.launch {
            val uri = DiagnosticLogStore.writeAndGetShareUri(context, buildDiagnosticHeaderLines())
            if (uri == null) {
                _events.emit(UiText(R.string.settings_diag_toast_share_err))
                return@launch
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }.let { Intent.createChooser(it, context.getString(R.string.settings_diag_share_chooser)) }
            try {
                context.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                _events.emit(UiText(R.string.monitor_toast_no_app_for_txt))
            }
        }
    }

    fun clearDiagnosticLog() {
        DiagnosticLogStore.clear()
        viewModelScope.launch {
            _events.emit(UiText(R.string.settings_diag_toast_cleared))
        }
    }

    fun setShowListingReplyButton(show: Boolean) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(showListingReplyButton = show) }
            flashAutoSaved()
        }
    }

    fun setSwipeActionMode(mode: SwipeActionMode) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(swipeActionMode = mode) }
            flashAutoSaved()
        }
    }

    fun setReminderRepeatEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(reminderRepeatEnabled = enabled) }
            flashAutoSaved()
        }
    }

    fun setReminderRepeatCount(count: Int) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(reminderRepeatCount = count.coerceIn(1, 10)) }
            flashAutoSaved()
        }
    }

    fun setReminderRepeatIntervalMin(minutes: Int) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(reminderRepeatIntervalMin = minutes.coerceIn(1, 60)) }
            flashAutoSaved()
        }
    }

    fun setReminderSoundSource(source: ReminderSoundSource, customUri: String? = null) {
        viewModelScope.launch {
            repository.updateAppSettings {
                it.copy(
                    reminderSoundSource = source,
                    reminderCustomSoundUri = customUri ?: it.reminderCustomSoundUri
                )
            }
            flashAutoSaved()
        }
    }

    fun setReminderMaxDurationSec(seconds: Int) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(reminderMaxDurationSec = seconds.coerceIn(0, 60)) }
            flashAutoSaved()
        }
    }

    fun setReminderOnManualPauseEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(reminderOnManualPauseEnabled = enabled) }
            flashAutoSaved()
        }
    }

    fun setReminderRespectNightMode(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(reminderRespectNightMode = enabled) }
            flashAutoSaved()
        }
    }

    fun previewReminderSound(context: Context) {
        val app = context.applicationContext as? com.avitohunter.app.AvitoHunterApp ?: return
        val s = uiState.value.settings
        app.container.reminderSoundManager.playReminder(s, isNightNow = false)
    }

    fun stopReminderPreview(context: Context) {
        val app = context.applicationContext as? com.avitohunter.app.AvitoHunterApp ?: return
        app.container.reminderSoundManager.stop()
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
