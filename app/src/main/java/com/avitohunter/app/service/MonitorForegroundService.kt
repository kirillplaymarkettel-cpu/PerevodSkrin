package com.avitohunter.app.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.avitohunter.app.AvitoHunterApp
import com.avitohunter.app.data.io.DiagnosticLogStore
import com.avitohunter.app.domain.logic.NightScheduleEvaluator
import com.avitohunter.app.domain.model.FilterDecision
import com.avitohunter.app.domain.model.ForegroundServiceMode
import com.avitohunter.app.domain.model.FoundListing
import com.avitohunter.app.domain.model.MonitorRunState
import com.avitohunter.app.domain.model.ParsedListingDetails
import com.avitohunter.app.domain.model.MonitorRuntimeSnapshot
import com.avitohunter.app.domain.model.NightBehavior
import com.avitohunter.app.domain.model.RejectReason
import com.avitohunter.app.domain.model.ScrapeOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random

private sealed interface ScanCycleOutcome {
    data object Completed : ScanCycleOutcome
    data class CaptchaHit(val url: String, val reason: String) : ScanCycleOutcome
}

class MonitorForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null
    private var oneShotJob: Job? = null
    private val scanCycleMutex = Mutex()

    private val appContainer by lazy { (application as AvitoHunterApp).container }
    @Volatile
    private var rateLimitBackoffMs: Long = 0L
    @Volatile
    private var lastForceRestartAtMillis: Long = 0L
    private val notificationHelper by lazy { appContainer.notificationHelper }

    private fun computeBlockCooldownMs(reason: String): Long {
        val isRateLimit = reason.contains("429") || reason.contains("439")
        return if (isRateLimit) {
            val next = if (rateLimitBackoffMs == 0L) {
                RATE_LIMIT_MIN_BACKOFF_MS
            } else {
                (rateLimitBackoffMs * 2L).coerceAtMost(CAPTCHA_COOLDOWN_MS)
            }
            rateLimitBackoffMs = next
            DiagnosticLogStore.log("BACKOFF", "reason=$reason nextPauseSec=${next / 1000L}")
            next
        } else {
            CAPTCHA_COOLDOWN_MS
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notificationHelper.ensureChannelsCreated()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val fgsMode = runCatching {
            runBlocking(Dispatchers.IO) { appContainer.repository.getAppSettings().foregroundServiceMode }
        }.getOrDefault(ForegroundServiceMode.SPECIAL_USE_UNLIMITED)

        when (intent?.action) {
            ACTION_START, ACTION_RESUME -> {
                if (!startForegroundCompat(fgsMode)) return START_NOT_STICKY
                startMonitorLoop(forceRestart = false, fgsMode = fgsMode)
            }
            ACTION_FORCE_RESTART -> {
                if (!startForegroundCompat(fgsMode)) return START_NOT_STICKY
                appContainer.pauseReminderScheduler.resetOnAppOpened()
                startMonitorLoop(forceRestart = true, fgsMode = fgsMode)
            }
            ACTION_SCAN_ONCE -> {
                if (!startForegroundCompat(fgsMode)) return START_NOT_STICKY
                runOneShotManualScan()
            }
            ACTION_PAUSE -> {
                loopJob?.cancel()
                loopJob = null
                oneShotJob?.cancel()
                oneShotJob = null
                _runtimeState.update {
                    it.copy(
                        runState = MonitorRunState.PAUSED_MANUAL,
                        isScanningNow = false,
                        activeTaskId = null,
                        activeTaskName = null,
                        nextCheckAtMillis = null,
                        lastErrorMessage = null
                    )
                }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                serviceScope.launch {
                    val s = runCatching { appContainer.repository.getAppSettings() }.getOrNull()
                    if (s?.reminderOnManualPauseEnabled == true) {
                        appContainer.pauseReminderScheduler.onPauseOrStop("manual_pause")
                    }
                }
            }
            ACTION_STOP -> {
                loopJob?.cancel()
                loopJob = null
                oneShotJob?.cancel()
                oneShotJob = null
                _runtimeState.update {
                    it.copy(
                        runState = MonitorRunState.IDLE,
                        isScanningNow = false,
                        activeTaskId = null,
                        activeTaskName = null,
                        lastCheckAtMillis = null,
                        nextCheckAtMillis = null,
                        sessionStartedAtMillis = null,
                        captchaCooldownUntilMillis = null,
                        lastCaptchaHitAtMillis = null,
                        captchaUrl = null,
                        captchaReason = null,
                        lastErrorMessage = null
                    )
                }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onTimeout(startId: Int) {
        handleSystemTimeout()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        handleSystemTimeout()
    }

    private fun handleSystemTimeout() {
        loopJob?.cancel()
        loopJob = null
        _runtimeState.update {
            it.copy(
                runState = MonitorRunState.PAUSED_TIMEOUT_6H,
                isScanningNow = false,
                activeTaskId = null,
                activeTaskName = null,
                nextCheckAtMillis = null
            )
        }
        notificationHelper.notifyTimeoutStopped()
        appContainer.pauseReminderScheduler.onPauseOrStop("timeout_6h")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        loopJob?.cancel()
        oneShotJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    /**
     * Мгновенная разовая проверка по кнопке ↻ справа:
     * работает даже во время Ночной паузы или простоя, не сбивая расписание сна.
     */
    private fun runOneShotManualScan() {
        if (oneShotJob?.isActive == true) return
        val previousState = _runtimeState.value.runState
        val wasRunningLoop = loopJob?.isActive == true

        oneShotJob = serviceScope.launch {
            try {
                updateSnapshot {
                    it.copy(
                        isScanningNow = true,
                        lastErrorMessage = null
                    )
                }
                val cycleOutcome = scanCycleMutex.withLock {
                    withShortWakeLock {
                        runSingleScanCycle(silentNight = false)
                    }
                }
                val now = System.currentTimeMillis()
                if (cycleOutcome is ScanCycleOutcome.CaptchaHit) {
                    val cooldownMs = computeBlockCooldownMs(cycleOutcome.reason)
                    val until = now + cooldownMs
                    updateSnapshot {
                        it.copy(
                            runState = MonitorRunState.PAUSED_CAPTCHA,
                            isScanningNow = false,
                            activeTaskId = null,
                            activeTaskName = null,
                            lastCheckAtMillis = now,
                            nextCheckAtMillis = until,
                            captchaCooldownUntilMillis = until,
                            lastCaptchaHitAtMillis = now,
                            captchaUrl = cycleOutcome.url,
                            captchaReason = cycleOutcome.reason,
                            lastErrorMessage = cycleOutcome.reason
                        )
                    }
                    notificationHelper.notifyCaptchaPaused()
                    appContainer.pauseReminderScheduler.onPauseOrStop("captcha")
                } else {
                    rateLimitBackoffMs = 0L
                    updateSnapshot {
                        it.copy(
                            runState = previousState,
                            isScanningNow = false,
                            activeTaskId = null,
                            activeTaskName = null,
                            lastCheckAtMillis = now,
                            lastCaptchaHitAtMillis = null,
                            sessionStartedAtMillis = it.sessionStartedAtMillis ?: now
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateSnapshot {
                    it.copy(
                        runState = previousState,
                        isScanningNow = false,
                        activeTaskId = null,
                        activeTaskName = null,
                        lastErrorMessage = e.message
                    )
                }
            } finally {
                if (!wasRunningLoop &&
                    (previousState == MonitorRunState.IDLE || previousState == MonitorRunState.PAUSED_MANUAL)
                ) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    private fun startMonitorLoop(forceRestart: Boolean, fgsMode: ForegroundServiceMode) {
        val currentState = _runtimeState.value.runState
        val isActivelyScanning = currentState == MonitorRunState.ACTIVE ||
            currentState == MonitorRunState.SILENT_NIGHT

        if (!forceRestart && loopJob?.isActive == true && isActivelyScanning) return
        val nowStart = System.currentTimeMillis()
        if (forceRestart && loopJob?.isActive == true && (nowStart - lastForceRestartAtMillis) < 1_500L) return
        if (forceRestart) {
            lastForceRestartAtMillis = nowStart
        }

        oneShotJob?.cancel()
        oneShotJob = null
        loopJob?.cancel()
        loopJob = null

        val sessionStart = System.currentTimeMillis()
        updateSnapshot {
            it.copy(
                runState = MonitorRunState.ACTIVE,
                activeTaskId = null,
                activeTaskName = null,
                sessionStartedAtMillis = sessionStart,
                lastCheckAtMillis = null,
                captchaCooldownUntilMillis = null,
                captchaUrl = null,
                captchaReason = null,
                lastErrorMessage = null
            )
        }

        loopJob = serviceScope.launch {
            var wasInSilentNight = false
            var sent55hReminder = false

            while (isActive) {
                try {
                    val repo = appContainer.repository
                    repo.pruneOldHistoryIfNeeded()

                    val settings = repo.getAppSettings()

                    if (fgsMode == ForegroundServiceMode.DATA_SYNC_6H &&
                        !sent55hReminder &&
                        System.currentTimeMillis() - sessionStart >= REMINDER_55H_MS
                    ) {
                        sent55hReminder = true
                        notificationHelper.notifySessionExtendReminder()
                    }

                    val isNight = NightScheduleEvaluator.isNightTime(settings)

                    if (wasInSilentNight && !isNight) {
                        val nightTotal = _runtimeState.value.nightFoundCount
                        if (nightTotal > 0) {
                            notificationHelper.notifyNightSummary(nightTotal, soundEnabled = settings.notificationSoundEnabled, vibrate = settings.notificationVibrationEnabled)
                        }
                        updateSnapshot { it.copy(nightFoundCount = 0) }
                        wasInSilentNight = false
                    }

                    if (isNight && settings.nightBehavior == NightBehavior.FULL_PAUSE) {
                        updateSnapshot {
                            it.copy(
                                runState = MonitorRunState.PAUSED_NIGHT,
                                isScanningNow = false,
                                activeTaskId = null,
                                activeTaskName = null,
                                nextCheckAtMillis = System.currentTimeMillis() + NIGHT_POLL_DELAY_MS
                            )
                        }
                        delay(NIGHT_POLL_DELAY_MS)
                        continue
                    }

                    val silentNight = isNight && settings.nightBehavior == NightBehavior.SILENT_COLLECT
                    wasInSilentNight = silentNight
                    updateSnapshot {
                        it.copy(
                            runState = if (silentNight) MonitorRunState.SILENT_NIGHT else MonitorRunState.ACTIVE,
                            isScanningNow = true,
                            nextCheckAtMillis = null
                        )
                    }

                    val cycleOutcome = scanCycleMutex.withLock {
                        withShortWakeLock {
                            runSingleScanCycle(silentNight = silentNight)
                        }
                    }

                    updateSnapshot {
                        it.copy(
                            isScanningNow = false,
                            activeTaskId = null,
                            activeTaskName = null,
                            lastCheckAtMillis = System.currentTimeMillis(),
                            lastCaptchaHitAtMillis = null
                        )
                    }

                    if (cycleOutcome is ScanCycleOutcome.CaptchaHit) {
                        val cooldownMs = computeBlockCooldownMs(cycleOutcome.reason)
                        val nowHit = System.currentTimeMillis()
                        val until = nowHit + cooldownMs
                        updateSnapshot {
                            it.copy(
                                runState = MonitorRunState.PAUSED_CAPTCHA,
                                isScanningNow = false,
                                activeTaskId = null,
                                activeTaskName = null,
                                nextCheckAtMillis = until,
                                captchaCooldownUntilMillis = until,
                                lastCaptchaHitAtMillis = nowHit,
                                captchaUrl = cycleOutcome.url,
                                captchaReason = cycleOutcome.reason,
                                lastErrorMessage = cycleOutcome.reason
                            )
                        }
                        notificationHelper.notifyCaptchaPaused()
                        appContainer.pauseReminderScheduler.onPauseOrStop("captcha")
                        appContainer.scraperRepository.clearAnonymousSession()
                        delay(cooldownMs)
                        continue
                    }

                    rateLimitBackoffMs = 0L
                    val minSec = settings.checkIntervalMinSec.coerceAtLeast(10)
                    val maxSec = settings.checkIntervalMaxSec.coerceAtLeast(minSec)
                    val sleepMs = Random.nextInt(minSec, maxSec + 1) * 1_000L
                    updateSnapshot {
                        it.copy(nextCheckAtMillis = System.currentTimeMillis() + sleepMs)
                    }
                    delay(sleepMs)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    updateSnapshot {
                        it.copy(
                            isScanningNow = false,
                            activeTaskName = null,
                            lastErrorMessage = e.message,
                            nextCheckAtMillis = System.currentTimeMillis() + ERROR_RETRY_DELAY_MS
                        )
                    }
                    delay(ERROR_RETRY_DELAY_MS)
                }
            }
        }
    }

    private suspend fun runSingleScanCycle(silentNight: Boolean): ScanCycleOutcome {
        val repo = appContainer.repository
        val scraper = appContainer.scraperRepository
        val filterEngine = appContainer.listingFilterEngine
        val logWriter = appContainer.txtLogWriter

        val tasks = repo.getEnabledSearchTasks()
        if (tasks.isEmpty()) return ScanCycleOutcome.Completed

        val settings = repo.getAppSettings()
        val filterConfig = repo.getFilterConfig()
        val seenIds = repo.getSeenItemIds().toMutableSet()
        val activeBlacklistKeys = repo.getEnabledBlacklistKeys()
        val allowSoftPassBlacklist = settings.showBlacklistedInFeed || !filterConfig.blacklistMasterEnabled

        val newlyNotifiableListings = mutableListOf<FoundListing>()
        var detailFetchesThisCycle = 0
        DiagnosticLogStore.log(
            "CYCLE",
            "START tasks=${tasks.size} seenIds=${seenIds.size} engine=${settings.scrapeEngineMode} silentNight=$silentNight"
        )

        for ((taskIndex, task) in tasks.withIndex()) {
            if (taskIndex > 0) {
                delay(Random.nextLong(3_000L, 6_000L))
            }
            updateSnapshot { it.copy(activeTaskId = task.id, activeTaskName = task.name) }
            DiagnosticLogStore.log("TASK", "'${task.name}' baseInit=${task.isInitializedBaseline} url=${task.url.take(75)}")

            when (val searchOutcome = scraper.fetchSearchListings(task.url, settings)) {
                is ScrapeOutcome.CaptchaOrBlock -> {
                    repo.updateTaskCheckStatus(task.id, System.currentTimeMillis(), searchOutcome.reason)
                    return ScanCycleOutcome.CaptchaHit(
                        url = searchOutcome.blockedUrl.ifBlank { task.url },
                        reason = searchOutcome.reason
                    )
                }
                is ScrapeOutcome.NetworkError -> {
                    repo.updateTaskCheckStatus(task.id, System.currentTimeMillis(), searchOutcome.message)
                    updateSnapshot { it.copy(lastErrorMessage = searchOutcome.message) }
                    continue
                }
                is ScrapeOutcome.Success -> {
                    repo.updateTaskCheckStatus(task.id, System.currentTimeMillis(), null)
                    updateSnapshot { it.copy(lastErrorMessage = null) }
                    val rawSummaries = searchOutcome.data

                    // Тихий первый проход нового поиска: запоминаем текущие объявления
                    // БЕЗ захода внутрь карточек (0 лишних запросов -> защита от HTTP 429)
                    if (!task.isInitializedBaseline) {
                        if (rawSummaries.isNotEmpty()) {
                            val baselineIds = rawSummaries.map { it.avitoItemId }
                            repo.markItemsSeenBatch(baselineIds)
                            seenIds.addAll(baselineIds)
                            repo.markTaskBaselineInitialized(task.id)
                            DiagnosticLogStore.log("BASELINE", "'${task.name}' initialized with ${baselineIds.size} items (quiet first pass)")
                        } else {
                            DiagnosticLogStore.log("BASELINE", "'${task.name}' still 0 items -> baseline NOT initialized")
                        }
                        continue
                    }

                    val needDeepDetails = filterEngine.requiresFullDetailsFetch(filterConfig, task.numericRules)
                    var dupCount = 0
                    var preRejCount = 0
                    var passedCount = 0

                    for (summary in rawSummaries) {
                        val preDecision = filterEngine.preFilterSummary(
                            summary = summary,
                            config = filterConfig,
                            seenItemIds = seenIds,
                            activeBlacklistedKeys = activeBlacklistKeys,
                            allowBlacklistedSoftPass = allowSoftPassBlacklist,
                            taskMinPriceRub = task.minPriceRub,
                            taskMaxPriceRub = task.maxPriceRub
                        )
                        if (preDecision is FilterDecision.Rejected) {
                            if (preDecision.reason == RejectReason.DUPLICATE_ITEM) {
                                dupCount++
                            } else {
                                preRejCount++
                                DiagnosticLogStore.log("PRE_REJ", "${summary.avitoItemId} reason=${preDecision.reason} (${preDecision.detail}) '${summary.title.take(30)}'")
                            }
                            if (preDecision.reason != RejectReason.DUPLICATE_ITEM) {
                                repo.markItemSeen(summary.avitoItemId)
                                seenIds.add(summary.avitoItemId)
                                updateSnapshot {
                                    it.copy(
                                        sessionFilteredOutCount = it.sessionFilteredOutCount + 1,
                                        lastRejectReason = preDecision.reason
                                    )
                                }
                            }
                            continue
                        }

                        passedCount++
                        // Точечный заход внутрь: только для свежих лотов и только когда реально нужны глубокие фильтры
                        val details: ParsedListingDetails = if (needDeepDetails) {
                            if (detailFetchesThisCycle >= MAX_DETAIL_FETCHES_PER_CYCLE) {
                                // Оставляем остальные новые объявления на следующий цикл, чтобы не ловить HTTP 429
                                break
                            }
                            if (detailFetchesThisCycle > 0) {
                                delay(Random.nextLong(3_000L, 5_000L))
                            }
                            detailFetchesThisCycle++
                            when (val detailsOutcome = scraper.fetchListingDetails(summary, settings)) {
                                is ScrapeOutcome.CaptchaOrBlock -> {
                                    repo.updateTaskCheckStatus(task.id, System.currentTimeMillis(), detailsOutcome.reason)
                                    return ScanCycleOutcome.CaptchaHit(
                                        url = detailsOutcome.blockedUrl.ifBlank { summary.listingUrl },
                                        reason = detailsOutcome.reason
                                    )
                                }
                                is ScrapeOutcome.NetworkError -> {
                                    updateSnapshot { it.copy(lastErrorMessage = detailsOutcome.message) }
                                    continue
                                }
                                is ScrapeOutcome.Success -> detailsOutcome.data
                            }
                        } else {
                            // Лёгкий режим: берём данные прямо со страницы поиска (0 доп. запросов)
                            val fallbackSeller = runCatching {
                                java.net.URI(summary.listingUrl).host?.removePrefix("www.")?.removePrefix("m.")
                            }.getOrNull() ?: "Продавец"
                            ParsedListingDetails(
                                avitoItemId = summary.avitoItemId,
                                title = summary.title,
                                priceRub = summary.priceRub,
                                listingUrl = summary.listingUrl,
                                imageUrl = summary.imageUrl,
                                description = summary.snippet,
                                sellerName = summary.sellerNameHint ?: fallbackSeller,
                                sellerUrl = summary.sellerUrlHint.orEmpty(),
                                sellerRating = summary.sellerRatingHint,
                                sellerReviewsCount = summary.sellerReviewsCountHint,
                                accountSinceText = null,
                                accountAgeMonths = null,
                                activeListingsCount = null,
                                isCompanyOrShop = summary.isCompanyHint == true,
                                publishedAtMillis = summary.publishedAtMillisHint,
                                publishedTimeIsApprox = summary.publishedTimeIsApproxHint
                            )
                        }

                        val fullDecision = filterEngine.evaluateFullListing(
                            details = details,
                            config = filterConfig,
                            seenItemIds = seenIds,
                            activeBlacklistedKeys = activeBlacklistKeys,
                            taskNumericRules = task.numericRules,
                            allowBlacklistedSoftPass = allowSoftPassBlacklist
                        )
                        repo.markItemSeen(details.avitoItemId)
                        seenIds.add(details.avitoItemId)

                        when (fullDecision) {
                            is FilterDecision.Rejected -> {
                                updateSnapshot {
                                    it.copy(
                                        sessionFilteredOutCount = it.sessionFilteredOutCount + 1,
                                        lastRejectReason = fullDecision.reason
                                    )
                                }
                            }
                            is FilterDecision.Accepted -> {
                                val isTopPrice = task.targetPriceRub != null &&
                                    details.priceRub > 0 &&
                                    details.priceRub <= task.targetPriceRub

                                val foundAt = System.currentTimeMillis()
                                val publishedAt = details.publishedAtMillis ?: summary.publishedAtMillisHint
                                val publishedApprox = if (details.publishedAtMillis != null) {
                                    details.publishedTimeIsApprox
                                } else {
                                    summary.publishedTimeIsApproxHint
                                }
                                val listing = FoundListing(
                                    taskId = task.id,
                                    avitoItemId = details.avitoItemId,
                                    title = details.title,
                                    priceRub = details.priceRub,
                                    batteryPercent = fullDecision.batteryPercent,
                                    matchedAttributeBadge = fullDecision.matchedAttributeBadge,
                                    imageUrl = details.imageUrl ?: summary.imageUrl,
                                    sellerName = details.sellerName,
                                    sellerRating = details.sellerRating ?: summary.sellerRatingHint,
                                    sellerReviewsCount = details.sellerReviewsCount ?: summary.sellerReviewsCountHint,
                                    sellerUrl = details.sellerUrl,
                                    sellerCanonicalKey = fullDecision.sellerCanonicalKey,
                                    listingUrl = details.listingUrl,
                                    foundAtMillis = foundAt,
                                    publishedAtMillis = publishedAt,
                                    publishedTimeIsApprox = publishedApprox,
                                    isBlacklistedSeller = fullDecision.isBlacklistedSeller,
                                    isTopPrice = isTopPrice
                                )
                                val savedId = repo.saveFoundListing(listing, settings.maxFeedListings)
                                repo.updateTaskLastListingTimes(
                                    id = task.id,
                                    foundAtMillis = foundAt,
                                    publishedAtMillis = publishedAt
                                )
                                val savedListing = listing.copy(id = savedId)

                                if (!fullDecision.isBlacklistedSeller) {
                                    repo.incrementTaskFoundCounters(task.id)
                                    logWriter.appendListing(savedListing, settings.logFileUri)
                                    updateSnapshot {
                                        it.copy(
                                            sessionFoundCount = it.sessionFoundCount + 1,
                                            nightFoundCount = if (silentNight) it.nightFoundCount + 1 else it.nightFoundCount
                                        )
                                    }
                                    if (!silentNight) {
                                        newlyNotifiableListings.add(savedListing)
                                    }
                                }
                            }
                        }
                    }
                    DiagnosticLogStore.log(
                        "TASK_DONE",
                        "'${task.name}' raw=${rawSummaries.size} dup=$dupCount preRej=$preRejCount passed=$passedCount deep=$needDeepDetails"
                    )
                }
            }
        }
        updateSnapshot { it.copy(activeTaskId = null, activeTaskName = null) }
        DiagnosticLogStore.log("CYCLE", "END newlyFound=${newlyNotifiableListings.size} detailFetches=$detailFetchesThisCycle")

        if (newlyNotifiableListings.isNotEmpty()) {
            notificationHelper.notifyListingsBatch(newlyNotifiableListings, soundEnabled = false, vibrate = false, wakeScreen = settings.wakeScreenOnListing)
            appContainer.reminderSoundManager.playListingAlert(settings, isNightNow = isNight)
        }

        return ScanCycleOutcome.Completed
    }

    private suspend fun <T> withShortWakeLock(block: suspend () -> T): T {
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = runCatching {
            powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)?.apply {
                setReferenceCounted(false)
                acquire(MAX_SCAN_WAKELOCK_MS)
            }
        }.getOrNull()

        return try {
            block()
        } finally {
            runCatching {
                if (wakeLock?.isHeld == true) wakeLock.release()
            }
        }
    }

    private fun startForegroundCompat(mode: ForegroundServiceMode): Boolean {
        val notification = notificationHelper.buildStatusNotification(_runtimeState.value)
        val serviceType = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                mode == ForegroundServiceMode.SPECIAL_USE_UNLIMITED ->
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            else -> 0
        }

        return try {
            ServiceCompat.startForeground(
                this,
                MonitorNotificationHelper.FOREGROUND_NOTIFICATION_ID,
                notification,
                serviceType
            )
            true
        } catch (e: Exception) {
            _runtimeState.update {
                it.copy(
                    runState = MonitorRunState.PAUSED_MANUAL,
                    lastErrorMessage = e.message
                )
            }
            stopSelf()
            false
        }
    }

    private fun updateSnapshot(transform: (MonitorRuntimeSnapshot) -> MonitorRuntimeSnapshot) {
        _runtimeState.update(transform)
        val notification = notificationHelper.buildStatusNotification(_runtimeState.value)
        runCatching {
            NotificationManagerCompat.from(this).notify(
                MonitorNotificationHelper.FOREGROUND_NOTIFICATION_ID,
                notification
            )
        }
    }

    companion object {
        const val ACTION_START = "com.avitohunter.app.action.START_MONITOR"
        const val ACTION_PAUSE = "com.avitohunter.app.action.PAUSE_MONITOR"
        const val ACTION_RESUME = "com.avitohunter.app.action.RESUME_MONITOR"
        const val ACTION_FORCE_RESTART = "com.avitohunter.app.action.FORCE_RESTART_MONITOR"
        const val ACTION_SCAN_ONCE = "com.avitohunter.app.action.SCAN_ONCE_MONITOR"
        const val ACTION_STOP = "com.avitohunter.app.action.STOP_MONITOR"

        private const val RATE_LIMIT_MIN_BACKOFF_MS = 2L * 60L * 1_000L
        private const val CAPTCHA_COOLDOWN_MS = 15L * 60L * 1_000L
        private const val NIGHT_POLL_DELAY_MS = 60_000L
        private const val ERROR_RETRY_DELAY_MS = 15_000L
        private const val REMINDER_55H_MS = (5L * 60L + 30L) * 60L * 1_000L
        private const val MAX_SCAN_WAKELOCK_MS = 90_000L
        private const val MAX_DETAIL_FETCHES_PER_CYCLE = 5
        private const val WAKE_LOCK_TAG = "AvitoHunter:ScanCycleWakeLock"

        private val _runtimeState = MutableStateFlow(MonitorRuntimeSnapshot())
        val runtimeState: StateFlow<MonitorRuntimeSnapshot> = _runtimeState.asStateFlow()

        fun start(context: Context): Boolean = sendCommand(context, ACTION_START)
        fun forceRestart(context: Context): Boolean = sendCommand(context, ACTION_FORCE_RESTART)
        fun scanOnce(context: Context): Boolean = sendCommand(context, ACTION_SCAN_ONCE)
        fun pause(context: Context): Boolean = sendCommand(context, ACTION_PAUSE)
        fun stop(context: Context): Boolean = sendCommand(context, ACTION_STOP)

        private fun sendCommand(context: Context, action: String): Boolean {
            val intent = Intent(context, MonitorForegroundService::class.java).apply {
                this.action = action
            }
            return try {
                if (action == ACTION_STOP || action == ACTION_PAUSE) {
                    context.startService(intent)
                } else {
                    context.startForegroundService(intent)
                }
                true
            } catch (e: Exception) {
                _runtimeState.update { it.copy(lastErrorMessage = e.message) }
                false
            }
        }
    }
}
