package com.avitohunter.app.ui.viewmodel

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.avitohunter.app.R
import com.avitohunter.app.data.io.TxtLogWriter
import com.avitohunter.app.data.network.AvitoScraperRepository
import com.avitohunter.app.data.repository.AvitoHunterRepository
import com.avitohunter.app.domain.logic.FilterValidator
import com.avitohunter.app.domain.logic.SearchTaskShareCodec
import com.avitohunter.app.domain.logic.SellerUrlNormalizer
import com.avitohunter.app.domain.model.AppSettings
import com.avitohunter.app.domain.model.FeedFilterMode
import com.avitohunter.app.domain.model.FilterConfig
import com.avitohunter.app.domain.model.FoundListing
import com.avitohunter.app.domain.model.MonitorRunState
import com.avitohunter.app.domain.model.MonitorRuntimeSnapshot
import com.avitohunter.app.domain.model.NumericRangeRule
import com.avitohunter.app.domain.model.PreparedReply
import com.avitohunter.app.domain.model.RateLimitDecision
import com.avitohunter.app.domain.model.ReplyStatus
import com.avitohunter.app.domain.model.ParsedListingSummary
import com.avitohunter.app.domain.model.ResponseMode
import com.avitohunter.app.domain.model.ScrapeOutcome
import com.avitohunter.app.domain.model.SearchTask
import com.avitohunter.app.domain.model.ValidationError
import com.avitohunter.app.service.MonitorForegroundService
import com.avitohunter.app.ui.components.UiText
import com.avitohunter.app.ui.utils.AssistLaunchResult
import com.avitohunter.app.ui.utils.AssistReplyLauncher
import com.avitohunter.app.ui.utils.OneClickLaunchResult
import com.avitohunter.app.ui.utils.OneClickReplyLauncher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FeedTaskGroup(
    val taskId: Long,
    val title: String,
    val listings: List<FoundListing>,
    val hasUnreadNew: Boolean = false,
    val totalFoundCount: Int = 0,
    val unreadNewCount: Int = 0
)

data class MonitorUiState(
    val runtime: MonitorRuntimeSnapshot = MonitorRuntimeSnapshot(),
    val tasks: List<SearchTask> = emptyList(),
    val listings: List<FoundListing> = emptyList(),
    val feedGroups: List<FeedTaskGroup> = emptyList(),
    val visibleCount: Int = 0,
    val settings: AppSettings = AppSettings(),
    val filterConfig: FilterConfig = FilterConfig(),
    val feedFilterMode: FeedFilterMode = FeedFilterMode.ALL,
    val trashCount: Int = 0,
    val previewReplies: Map<Long, PreparedReply> = emptyMap(),
    val taskListingCounts: Map<Long, Int> = emptyMap(),
    val selectedTaskIdFilter: Long? = null,
    val blacklistingListingIds: Set<Long> = emptySet()
)

private data class CoreMonitorData(
    val runtime: MonitorRuntimeSnapshot,
    val tasks: List<SearchTask>,
    val allVisible: List<FoundListing>,
    val settings: AppSettings
)

private data class AuxMonitorData(
    val filterConfig: FilterConfig,
    val feedMode: FeedFilterMode,
    val trashCount: Int,
    val previews: Map<Long, PreparedReply>
)

data class DuplicateSellerPrompt(
    val listing: FoundListing,
    val messageText: String
)

sealed interface MonitorUiEvent {
    data class ShowToast(val text: UiText, val isLong: Boolean = false) : MonitorUiEvent
    data class ShowTaskTrashedUndo(val taskId: Long, val taskName: String) : MonitorUiEvent
    data class ShowSellerBlacklistedUndo(val canonicalKey: String) : MonitorUiEvent
    data class ShowListingHiddenUndo(val listingId: Long, val title: String) : MonitorUiEvent
}

class MonitorViewModel(
    private val repository: AvitoHunterRepository,
    private val txtLogWriter: TxtLogWriter,
    private val scraperRepository: AvitoScraperRepository
) : ViewModel() {

    private val previewRepliesFlow = MutableStateFlow<Map<Long, PreparedReply>>(emptyMap())
    private val feedFilterModeFlow = MutableStateFlow(FeedFilterMode.ALL)
    private val selectedTaskIdFilterFlow = MutableStateFlow<Long?>(null)
    private val blacklistingListingIdsFlow = MutableStateFlow<Set<Long>>(emptySet())

    private val _taskFormErrors = MutableStateFlow<Set<ValidationError>>(emptySet())
    val taskFormErrors: StateFlow<Set<ValidationError>> = _taskFormErrors.asStateFlow()

    private val _duplicateSellerPrompt = MutableStateFlow<DuplicateSellerPrompt?>(null)
    val duplicateSellerPrompt: StateFlow<DuplicateSellerPrompt?> = _duplicateSellerPrompt.asStateFlow()

    private val _events = MutableSharedFlow<MonitorUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<MonitorUiEvent> = _events.asSharedFlow()

    private val coreDataFlow = combine(
        MonitorForegroundService.runtimeState,
        repository.searchTasksFlow,
        repository.visibleListingsFlow,
        repository.appSettingsFlow
    ) { runtime, tasks, allVisible, settings ->
        CoreMonitorData(runtime, tasks, allVisible, settings)
    }

    private val auxDataFlow = combine(
        repository.filterConfigFlow,
        feedFilterModeFlow,
        repository.trashFlow,
        previewRepliesFlow
    ) { filterConfig, feedMode, trash, previews ->
        AuxMonitorData(filterConfig, feedMode, trash.totalCount, previews)
    }

    val uiState: StateFlow<MonitorUiState> = combine(
        coreDataFlow,
        auxDataFlow,
        selectedTaskIdFilterFlow,
        blacklistingListingIdsFlow
    ) { core, aux, selectedTaskId, blacklistingIds ->
        val showBlacklisted = core.settings.showBlacklistedInFeed || !aux.filterConfig.blacklistMasterEnabled
        val perTaskLimit = core.settings.maxFeedListings
        val baseVisible = core.allVisible
            .filter { listing ->
                val passBlacklist = showBlacklisted || !listing.isBlacklistedSeller
                val passMode = when (aux.feedMode) {
                    FeedFilterMode.ALL -> true
                    FeedFilterMode.UNREPLIED_ONLY -> listing.replyStatus == ReplyStatus.NOT_REPLIED
                }
                passBlacklist && passMode
            }
            .groupBy { it.taskId }
            .values
            .flatMap { taskItems -> taskItems.take(perTaskLimit) }
            .sortedByDescending { it.foundAtMillis }

        val countsByTask = baseVisible.groupingBy { it.taskId }.eachCount()
        val effectiveTaskFilter = selectedTaskId?.takeIf { id -> core.tasks.any { it.id == id } }
        val filteredListings = if (effectiveTaskFilter != null) {
            baseVisible.filter { it.taskId == effectiveTaskFilter }
        } else {
            baseVisible
        }

        val tasksById = core.tasks.associateBy { it.id }
        val groups = filteredListings
            .groupBy { it.taskId }
            .entries
            .map { (taskId, items) ->
                val task = tasksById[taskId]
                val title = task?.name ?: if (taskId == 0L) "Демо" else "Поиск #$taskId"
                FeedTaskGroup(
                    taskId = taskId,
                    title = title,
                    listings = items.sortedByDescending { it.foundAtMillis },
                    hasUnreadNew = task?.hasUnreadNew == true && items.isNotEmpty(),
                    totalFoundCount = task?.totalFoundCount ?: items.size,
                    unreadNewCount = task?.unreadNewCount ?: 0
                )
            }
            .sortedByDescending { group -> group.listings.maxOfOrNull { it.foundAtMillis } ?: 0L }

        MonitorUiState(
            runtime = core.runtime,
            tasks = core.tasks,
            listings = filteredListings,
            feedGroups = groups,
            visibleCount = filteredListings.size,
            settings = core.settings,
            filterConfig = aux.filterConfig,
            feedFilterMode = aux.feedMode,
            trashCount = aux.trashCount,
            previewReplies = aux.previews,
            taskListingCounts = countsByTask,
            selectedTaskIdFilter = effectiveTaskFilter,
            blacklistingListingIds = blacklistingIds
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MonitorUiState()
    )

    fun toggleMonitor(context: Context) {
        val state = uiState.value
        val runState = state.runtime.runState
        val isRunning = runState == MonitorRunState.ACTIVE ||
            runState == MonitorRunState.SILENT_NIGHT ||
            runState == MonitorRunState.PAUSED_NIGHT

        if (isRunning) {
            MonitorForegroundService.pause(context)
            return
        }

        if (state.tasks.none { it.isEnabled }) {
            viewModelScope.launch {
                _events.emit(MonitorUiEvent.ShowToast(UiText(R.string.monitor_toast_no_enabled_tasks)))
            }
            return
        }

        val lastCaptchaAt = state.runtime.lastCaptchaHitAtMillis
        val isRecent429 = runState == MonitorRunState.PAUSED_CAPTCHA ||
            (lastCaptchaAt != null && System.currentTimeMillis() - lastCaptchaAt < RECENT_429_WARN_MS)
        if (isRecent429) {
            viewModelScope.launch {
                _events.emit(MonitorUiEvent.ShowToast(UiText(R.string.monitor_toast_429_wait_hint), isLong = true))
            }
        }
        MonitorForegroundService.forceRestart(context)
    }

    fun scanOnceNow(context: Context) {
        if (uiState.value.tasks.none { it.isEnabled }) {
            viewModelScope.launch {
                _events.emit(MonitorUiEvent.ShowToast(UiText(R.string.monitor_toast_no_enabled_tasks)))
            }
            return
        }
        MonitorForegroundService.scanOnce(context)
        viewModelScope.launch {
            _events.emit(MonitorUiEvent.ShowToast(UiText(R.string.monitor_toast_scan_once_started)))
        }
    }

    fun retryNow(context: Context) {
        val state = uiState.value
        if (state.tasks.none { it.isEnabled }) {
            viewModelScope.launch {
                _events.emit(MonitorUiEvent.ShowToast(UiText(R.string.monitor_toast_no_enabled_tasks)))
            }
            return
        }
        val lastCaptchaAt = state.runtime.lastCaptchaHitAtMillis
        val isRecent429 = state.runtime.runState == MonitorRunState.PAUSED_CAPTCHA ||
            (lastCaptchaAt != null && System.currentTimeMillis() - lastCaptchaAt < RECENT_429_WARN_MS)
        MonitorForegroundService.forceRestart(context)
        viewModelScope.launch {
            if (isRecent429) {
                _events.emit(MonitorUiEvent.ShowToast(UiText(R.string.monitor_toast_429_wait_hint), isLong = true))
            } else {
                _events.emit(MonitorUiEvent.ShowToast(UiText(R.string.monitor_toast_restarted)))
            }
        }
    }

    fun stopMonitor(context: Context) {
        MonitorForegroundService.stop(context)
    }

    fun setFeedFilterMode(mode: FeedFilterMode) {
        feedFilterModeFlow.value = mode
    }

    fun setPreferredBrowserPackage(packageName: String, label: String) {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(preferredBrowserPackage = packageName) }
            _events.emit(MonitorUiEvent.ShowToast(UiText(R.string.monitor_toast_browser_changed, listOf(label))))
        }
    }

    fun markTaskRead(taskId: Long) {
        if (taskId <= 0L) return
        viewModelScope.launch {
            repository.setTaskHasUnreadNew(taskId, false)
        }
    }

    fun toggleTaskFilter(taskId: Long) {
        markTaskRead(taskId)
        selectedTaskIdFilterFlow.update { current -> if (current == taskId) null else taskId }
    }

    fun shareSearchTask(context: Context, task: SearchTask) {
        val shareText = SearchTaskShareCodec.encodeToShareText(task)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, task.name)
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        runCatching {
            context.startActivity(
                Intent.createChooser(intent, context.getString(R.string.monitor_share_task_chooser))
            )
        }
    }

    fun toggleShowBlacklistedInFeed() {
        viewModelScope.launch {
            repository.updateAppSettings { it.copy(showBlacklistedInFeed = !it.showBlacklistedInFeed) }
        }
    }

    fun clearFeed() {
        viewModelScope.launch {
            repository.clearFeed()
            _events.emit(MonitorUiEvent.ShowToast(UiText(R.string.monitor_toast_feed_cleared)))
        }
    }

    fun markListingViewed(listingId: Long, taskId: Long = 0L) {
        viewModelScope.launch {
            repository.markListingViewed(listingId)
            if (taskId > 0L) {
                repository.setTaskHasUnreadNew(taskId, false)
            }
        }
    }

    fun resolveCaptchaTargetUrl(): String {
        val state = uiState.value
        return state.runtime.captchaUrl?.takeIf { it.isNotBlank() }
            ?: state.tasks.firstOrNull { it.isEnabled }?.url
            ?: state.tasks.firstOrNull()?.url
            ?: DEFAULT_AVITO_URL
    }

    fun onCaptchaCookiesCollected(context: Context, rawCookieHeaders: List<String>) {
        val importedCount = scraperRepository.importAntiBotCookies(rawCookieHeaders)
        MonitorForegroundService.forceRestart(context)
        viewModelScope.launch {
            if (importedCount > 0) {
                _events.emit(
                    MonitorUiEvent.ShowToast(
                        UiText(R.string.captcha_solver_toast_cookies_transferred, listOf(importedCount))
                    )
                )
            } else {
                _events.emit(
                    MonitorUiEvent.ShowToast(UiText(R.string.captcha_solver_toast_restarted_no_cookies))
                )
            }
        }
    }

    fun clearTaskFormErrors() {
        _taskFormErrors.value = emptySet()
    }

    fun saveSearchTask(
        existingTask: SearchTask?,
        name: String,
        url: String,
        numericRules: List<NumericRangeRule>,
        targetPriceRub: Int?,
        minPriceRub: Int? = null,
        maxPriceRub: Int? = null,
        onSaved: () -> Unit
    ) {
        val validation = FilterValidator.validateSearchTask(name, url, numericRules)
        if (!validation.isValid) {
            _taskFormErrors.value = validation.errors
            return
        }
        val normalizedRaw = FilterValidator.normalizeAndValidateSearchUrl(url) ?: return
        val normalizedUrl = FilterValidator.ensureAvitoSortByDate(normalizedRaw)
        val safeMin = minPriceRub?.takeIf { it >= 0 }
        val safeMax = maxPriceRub?.takeIf { it > 0 && (safeMin == null || it >= safeMin) }
        _taskFormErrors.value = emptySet()

        viewModelScope.launch {
            val urlChanged = existingTask == null || existingTask.url != normalizedUrl
            repository.upsertSearchTask(
                SearchTask(
                    id = existingTask?.id ?: 0L,
                    name = name.trim(),
                    url = normalizedUrl,
                    isEnabled = existingTask?.isEnabled ?: true,
                    numericRules = numericRules,
                    targetPriceRub = targetPriceRub?.takeIf { it > 0 },
                    minPriceRub = safeMin,
                    maxPriceRub = safeMax,
                    isInitializedBaseline = if (urlChanged) false else existingTask!!.isInitializedBaseline,
                    lastCheckedAtMillis = if (urlChanged) null else existingTask?.lastCheckedAtMillis,
                    lastListingFoundAtMillis = if (urlChanged) null else existingTask?.lastListingFoundAtMillis,
                    lastListingPublishedAtMillis = if (urlChanged) null else existingTask?.lastListingPublishedAtMillis,
                    lastErrorText = if (urlChanged) null else existingTask?.lastErrorText,
                    hasUnreadNew = if (urlChanged) false else (existingTask?.hasUnreadNew ?: false),
                    totalFoundCount = if (urlChanged) 0 else (existingTask?.totalFoundCount ?: 0),
                    unreadNewCount = if (urlChanged) 0 else (existingTask?.unreadNewCount ?: 0),
                    isDeleted = false,
                    createdAtMillis = existingTask?.createdAtMillis ?: System.currentTimeMillis()
                )
            )
            _events.emit(MonitorUiEvent.ShowToast(UiText(R.string.monitor_toast_task_saved)))
            onSaved()
        }
    }

    fun setTaskEnabled(id: Long, enabled: Boolean) {
        viewModelScope.launch { repository.setSearchTaskEnabled(id, enabled) }
    }

    fun moveTaskToTrash(task: SearchTask) {
        viewModelScope.launch {
            repository.moveSearchTaskToTrash(task.id)
            _events.emit(MonitorUiEvent.ShowTaskTrashedUndo(task.id, task.name))
        }
    }

    fun undoTaskTrash(taskId: Long) {
        viewModelScope.launch { repository.restoreSearchTask(taskId) }
    }

    fun hideListing(listingId: Long, title: String = "") {
        viewModelScope.launch {
            repository.hideListing(listingId)
            if (title.isNotBlank()) {
                _events.emit(MonitorUiEvent.ShowListingHiddenUndo(listingId, title))
            }
        }
    }

    fun restoreListing(listingId: Long) {
        viewModelScope.launch { repository.restoreListing(listingId) }
    }

    fun blacklistSeller(listing: FoundListing) {
        if (listing.id in blacklistingListingIdsFlow.value) return
        viewModelScope.launch {
            val directCandidate = listing.sellerUrl.ifBlank { listing.sellerCanonicalKey }
            val directKey = SellerUrlNormalizer.normalize(directCandidate)
            if (directKey != null) {
                repository.blacklistSeller(rawSellerUrl = directCandidate, note = listing.sellerName)
                _events.emit(MonitorUiEvent.ShowSellerBlacklistedUndo(directKey))
                return@launch
            }

            // В выдаче нет ссылки на профиль продавца -> делаем 1 тихий запрос внутрь объявления
            blacklistingListingIdsFlow.update { it + listing.id }
            try {
                val settings = repository.getAppSettings()
                val summary = ParsedListingSummary(
                    avitoItemId = listing.avitoItemId,
                    title = listing.title,
                    priceRub = listing.priceRub,
                    listingUrl = listing.listingUrl,
                    imageUrl = listing.imageUrl,
                    sellerNameHint = listing.sellerName,
                    sellerRatingHint = listing.sellerRating,
                    sellerReviewsCountHint = listing.sellerReviewsCount
                )
                when (val outcome = scraperRepository.fetchListingDetails(summary, settings)) {
                    is ScrapeOutcome.Success -> {
                        val details = outcome.data
                        val resolvedKey = SellerUrlNormalizer.normalize(details.sellerUrl)
                        if (resolvedKey != null) {
                            repository.updateListingSellerInfo(
                                listingId = listing.id,
                                sellerName = details.sellerName,
                                sellerUrl = details.sellerUrl,
                                canonicalKey = resolvedKey,
                                sellerRating = details.sellerRating,
                                sellerReviewsCount = details.sellerReviewsCount
                            )
                            repository.blacklistSeller(
                                rawSellerUrl = details.sellerUrl,
                                note = details.sellerName
                            )
                            _events.emit(MonitorUiEvent.ShowSellerBlacklistedUndo(resolvedKey))
                        } else {
                            _events.emit(MonitorUiEvent.ShowToast(UiText(R.string.monitor_toast_seller_url_missing)))
                        }
                    }
                    is ScrapeOutcome.CaptchaOrBlock -> {
                        _events.emit(MonitorUiEvent.ShowToast(UiText(R.string.monitor_toast_seller_fetch_captcha)))
                    }
                    is ScrapeOutcome.NetworkError -> {
                        _events.emit(MonitorUiEvent.ShowToast(UiText(R.string.monitor_toast_seller_url_missing)))
                    }
                }
            } finally {
                blacklistingListingIdsFlow.update { it - listing.id }
            }
        }
    }

    fun undoBlacklistSeller(canonicalKey: String) {
        viewModelScope.launch { repository.hardDeleteBlacklistSeller(canonicalKey) }
    }

    fun cycleTemplateForListing(listing: FoundListing) {
        viewModelScope.launch {
            val currentId = previewRepliesFlow.value[listing.id]?.templateId
            val next = repository.prepareReplyForListing(listing, excludeTemplateId = currentId)
            if (next != null) {
                previewRepliesFlow.update { it + (listing.id to next) }
                _events.emit(
                    MonitorUiEvent.ShowToast(
                        UiText(R.string.monitor_toast_template_switched, listOf(next.templateTitle))
                    )
                )
            } else {
                _events.emit(
                    MonitorUiEvent.ShowToast(UiText(R.string.monitor_toast_no_active_templates))
                )
            }
        }
    }

    fun triggerReplyForListing(
        context: Context,
        listing: FoundListing,
        onOpenWebView: (Long) -> Unit,
        ignore24hWarning: Boolean = false
    ) {
        viewModelScope.launch {
            repository.markListingViewed(listing.id)
            val settings = repository.getAppSettings()
            val prepared = previewRepliesFlow.value[listing.id]
                ?: repository.prepareReplyForListing(listing)

            if (prepared == null) {
                _events.emit(
                    MonitorUiEvent.ShowToast(UiText(R.string.monitor_toast_no_active_templates))
                )
                return@launch
            }
            previewRepliesFlow.update { it + (listing.id to prepared) }

            if (!ignore24hWarning) {
                val limitDecision = repository.checkReplyRateLimit(listing.sellerCanonicalKey)
                if (limitDecision is RateLimitDecision.SellerCooldownActive) {
                    _duplicateSellerPrompt.value = DuplicateSellerPrompt(
                        listing = listing,
                        messageText = prepared.renderedText
                    )
                    return@launch
                }
            }

            executeReplyByMode(
                context = context,
                listing = listing,
                messageText = prepared.renderedText,
                settings = settings,
                onOpenWebView = onOpenWebView
            )
        }
    }

    fun confirmDuplicateSellerReply(
        context: Context,
        onOpenWebView: (Long) -> Unit
    ) {
        val prompt = _duplicateSellerPrompt.value ?: return
        _duplicateSellerPrompt.value = null
        triggerReplyForListing(
            context = context,
            listing = prompt.listing,
            onOpenWebView = onOpenWebView,
            ignore24hWarning = true
        )
    }

    fun dismissDuplicateSellerPrompt() {
        _duplicateSellerPrompt.value = null
    }

    fun handleNotificationListingId(
        context: Context,
        listingId: Long,
        onOpenWebView: (Long) -> Unit
    ) {
        viewModelScope.launch {
            val listing = repository.getListingById(listingId) ?: return@launch
            triggerReplyForListing(context, listing, onOpenWebView)
        }
    }

    fun openOrShareLogFile(context: Context, share: Boolean) {
        viewModelScope.launch {
            val settings = repository.getAppSettings()
            val uri = txtLogWriter.resolveReadableLogUri(settings.logFileUri)
            if (uri == null) {
                _events.emit(
                    MonitorUiEvent.ShowToast(UiText(R.string.monitor_toast_log_not_created))
                )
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
                _events.emit(
                    MonitorUiEvent.ShowToast(UiText(R.string.monitor_toast_no_app_for_txt))
                )
            }
        }
    }

    private suspend fun executeReplyByMode(
        context: Context,
        listing: FoundListing,
        messageText: String,
        settings: AppSettings,
        onOpenWebView: (Long) -> Unit
    ) {
        when (settings.responseMode) {
            ResponseMode.ONE_CLICK_CLIPBOARD -> {
                val result = OneClickReplyLauncher.copyAndOpenListing(
                    context = context,
                    listingUrl = listing.listingUrl,
                    messageText = messageText
                )
                if (result is OneClickLaunchResult.OpenedInAvito ||
                    result is OneClickLaunchResult.OpenedInBrowser
                ) {
                    repository.recordReplyEvent(
                        listingId = listing.id,
                        avitoItemId = listing.avitoItemId,
                        sellerCanonicalKey = listing.sellerCanonicalKey,
                        status = ReplyStatus.CHAT_OPENED,
                        usedText = messageText
                    )
                    val preview = messageText.take(45)
                    _events.emit(
                        MonitorUiEvent.ShowToast(UiText(R.string.monitor_toast_copied_preview, listOf(preview)))
                    )
                }
            }

            ResponseMode.EMBEDDED_WEBVIEW -> onOpenWebView(listing.id)

            ResponseMode.ACCESSIBILITY_ASSISTANT -> {
                val allowAutoSend = if (settings.assistAutoSendEnabled) {
                    repository.checkReplyRateLimit(listing.sellerCanonicalKey) is RateLimitDecision.Allowed
                } else {
                    false
                }

                when (
                    AssistReplyLauncher.launchAssistForListing(
                        context = context,
                        listing = listing,
                        avitoItemId = listing.avitoItemId,
                        messageText = messageText,
                        autoSend = allowAutoSend
                    )
                ) {
                    AssistLaunchResult.LaunchedInAvito -> {
                        _events.emit(MonitorUiEvent.ShowToast(UiText(R.string.assist_toast_launched)))
                    }
                    AssistLaunchResult.AssistServiceNotEnabled -> {
                        _events.emit(MonitorUiEvent.ShowToast(UiText(R.string.assist_error_not_enabled)))
                    }
                    AssistLaunchResult.AvitoAppNotInstalled -> {
                        _events.emit(MonitorUiEvent.ShowToast(UiText(R.string.assist_error_avito_missing)))
                    }
                    AssistLaunchResult.InvalidListingUrl -> Unit
                }
            }
        }
    }

    companion object {
        const val DEFAULT_AVITO_URL = "https://m.avito.ru/"
        private const val RECENT_429_WARN_MS = 90_000L
    }
}
