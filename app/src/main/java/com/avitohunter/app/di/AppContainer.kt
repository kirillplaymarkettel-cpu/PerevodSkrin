package com.avitohunter.app.di

import android.content.Context
import com.avitohunter.app.data.backup.ConfigBackupManager
import com.avitohunter.app.data.db.AvitoHunterDatabase
import com.avitohunter.app.data.io.DiagnosticLogStore
import com.avitohunter.app.data.io.TxtFileManager
import com.avitohunter.app.data.io.TxtLogWriter
import com.avitohunter.app.data.network.AvitoScraperRepository
import com.avitohunter.app.data.network.HiddenWebViewFetcher
import com.avitohunter.app.data.prefs.SettingsDataStore
import com.avitohunter.app.data.repository.AvitoHunterRepository
import com.avitohunter.app.domain.logic.ListingFilterEngine
import com.avitohunter.app.domain.logic.MessageTemplateEngine
import com.avitohunter.app.domain.logic.ReplyRateLimiter
import com.avitohunter.app.service.AssistOutcome
import com.avitohunter.app.service.AssistTaskStore
import com.avitohunter.app.service.MonitorNotificationHelper
import com.avitohunter.app.service.PauseReminderScheduler
import com.avitohunter.app.service.ReminderSoundManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(context: Context) {

    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: AvitoHunterDatabase = AvitoHunterDatabase.create(appContext)
    val settingsDataStore: SettingsDataStore = SettingsDataStore(appContext)
    val txtFileManager: TxtFileManager = TxtFileManager(appContext)
    val txtLogWriter: TxtLogWriter = TxtLogWriter(appContext)
    val notificationHelper: MonitorNotificationHelper = MonitorNotificationHelper(appContext)
    val reminderSoundManager: ReminderSoundManager = ReminderSoundManager(appContext)
    val pauseReminderScheduler: PauseReminderScheduler = PauseReminderScheduler(appContext)

    val listingFilterEngine: ListingFilterEngine = ListingFilterEngine()
    val templateEngine: MessageTemplateEngine = MessageTemplateEngine()
    val rateLimiter: ReplyRateLimiter = ReplyRateLimiter()

    val hiddenWebViewFetcher: HiddenWebViewFetcher = HiddenWebViewFetcher(appContext)
    val scraperRepository: AvitoScraperRepository = AvitoScraperRepository(
        hiddenWebViewFetcher = hiddenWebViewFetcher
    )

    val repository: AvitoHunterRepository = AvitoHunterRepository(
        database = database,
        settingsDataStore = settingsDataStore,
        templateEngine = templateEngine,
        rateLimiter = rateLimiter
    )

    val backupManager: ConfigBackupManager = ConfigBackupManager(
        context = appContext,
        storageGateway = repository
    )

    init {
        DiagnosticLogStore.init(appContext)
        notificationHelper.ensureChannelsCreated()
        bindAssistOutcomeListener()
    }

    private fun bindAssistOutcomeListener() {
        AssistTaskStore.shared.setOutcomeListener { task, outcome, replyStatus ->
            if (replyStatus != null) {
                appScope.launch {
                    repository.recordReplyEvent(
                        listingId = task.listingId,
                        avitoItemId = task.avitoItemId,
                        sellerCanonicalKey = task.sellerCanonicalKey,
                        status = replyStatus,
                        usedText = task.messageText
                    )
                    if (outcome == AssistOutcome.AUTO_SENT) {
                        val listing = repository.getListingById(task.listingId)
                        if (listing != null) {
                            notificationHelper.notifyAutoReplySent(listing.title)
                        }
                    }
                }
            }
        }
    }
}
