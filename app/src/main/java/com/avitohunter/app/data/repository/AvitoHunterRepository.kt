package com.avitohunter.app.data.repository

import androidx.room.withTransaction
import com.avitohunter.app.data.backup.BackupStorageGateway
import com.avitohunter.app.data.db.AvitoHunterDatabase
import com.avitohunter.app.data.db.BlacklistedSellerEntity
import com.avitohunter.app.data.db.FoundListingEntity
import com.avitohunter.app.data.db.ReplyHistoryEntity
import com.avitohunter.app.data.db.SeenListingEntity
import com.avitohunter.app.data.db.toDomain
import com.avitohunter.app.data.db.toEntity
import com.avitohunter.app.data.prefs.SettingsDataStore
import com.avitohunter.app.domain.logic.MessageTemplateEngine
import com.avitohunter.app.domain.logic.ReplyRateLimiter
import com.avitohunter.app.domain.logic.SellerUrlNormalizer
import com.avitohunter.app.domain.logic.StopWordsManager
import com.avitohunter.app.domain.model.AppConfigurationSnapshot
import com.avitohunter.app.domain.model.AppSettings
import com.avitohunter.app.domain.model.BlacklistedSeller
import com.avitohunter.app.domain.model.BlacklistImportResult
import com.avitohunter.app.domain.model.FilterConfig
import com.avitohunter.app.domain.model.FoundListing
import com.avitohunter.app.domain.model.MessageTemplate
import com.avitohunter.app.domain.model.PreparedReply
import com.avitohunter.app.domain.model.RateLimitDecision
import com.avitohunter.app.domain.model.ReplyStatus
import com.avitohunter.app.domain.model.SearchTask
import com.avitohunter.app.domain.model.StopWordsMergeResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.util.Locale

data class TrashSnapshot(
    val tasks: List<SearchTask> = emptyList(),
    val templates: List<MessageTemplate> = emptyList(),
    val blacklist: List<BlacklistedSeller> = emptyList(),
    val stopWords: List<String> = emptyList()
) {
    val totalCount: Int
        get() = tasks.size + templates.size + blacklist.size + stopWords.size
}

class AvitoHunterRepository(
    private val database: AvitoHunterDatabase,
    private val settingsDataStore: SettingsDataStore,
    private val templateEngine: MessageTemplateEngine = MessageTemplateEngine(),
    private val rateLimiter: ReplyRateLimiter = ReplyRateLimiter()
) : BackupStorageGateway {

    private val searchTaskDao = database.searchTaskDao()
    private val foundListingDao = database.foundListingDao()
    private val seenListingDao = database.seenListingDao()
    private val blacklistDao = database.blacklistDao()
    private val templateDao = database.messageTemplateDao()
    private val replyHistoryDao = database.replyHistoryDao()

    @Volatile
    private var lastPruneAtMillis: Long = 0L

    val searchTasksFlow: Flow<List<SearchTask>> =
        searchTaskDao.observeActive().map { list -> list.map { it.toDomain() } }

    val visibleListingsFlow: Flow<List<FoundListing>> =
        foundListingDao.observeVisible().map { list -> list.map { it.toDomain() } }

    val blacklistFlow: Flow<List<BlacklistedSeller>> =
        blacklistDao.observeActive().map { list -> list.map { it.toDomain() } }

    val templatesFlow: Flow<List<MessageTemplate>> =
        templateDao.observeActive().map { list -> list.map { it.toDomain() } }

    val filterConfigFlow: Flow<FilterConfig> = settingsDataStore.filterConfigFlow
    val appSettingsFlow: Flow<AppSettings> = settingsDataStore.appSettingsFlow

    val trashFlow: Flow<TrashSnapshot> = combine(
        searchTaskDao.observeTrashed().map { list -> list.map { it.toDomain() } },
        templateDao.observeTrashed().map { list -> list.map { it.toDomain() } },
        blacklistDao.observeTrashed().map { list -> list.map { it.toDomain() } },
        filterConfigFlow.map { it.trashedStopWords }
    ) { tasks, templates, blacklist, stopWords ->
        TrashSnapshot(
            tasks = tasks,
            templates = templates,
            blacklist = blacklist,
            stopWords = stopWords
        )
    }

    suspend fun getEnabledSearchTasks(): List<SearchTask> =
        searchTaskDao.getEnabled().map { it.toDomain() }

    suspend fun upsertSearchTask(task: SearchTask): Long {
        return if (task.id == 0L) {
            searchTaskDao.insert(task.toEntity())
        } else {
            searchTaskDao.update(task.toEntity())
            task.id
        }
    }

    suspend fun setSearchTaskEnabled(id: Long, enabled: Boolean) =
        searchTaskDao.setEnabled(id, enabled)

    suspend fun markTaskBaselineInitialized(id: Long) =
        searchTaskDao.setBaselineInitialized(id, true)

    suspend fun updateTaskCheckStatus(id: Long, checkedAtMillis: Long, errorText: String?) =
        searchTaskDao.updateCheckStatus(id, checkedAtMillis, errorText)

    suspend fun updateTaskLastListingTimes(id: Long, foundAtMillis: Long, publishedAtMillis: Long?) =
        searchTaskDao.updateLastListingTimes(id, foundAtMillis, publishedAtMillis)

    suspend fun setTaskHasUnreadNew(id: Long, hasUnread: Boolean) {
        if (hasUnread) {
            searchTaskDao.setHasUnreadNew(id, true)
        } else {
            searchTaskDao.markTaskRead(id)
        }
    }

    suspend fun incrementTaskFoundCounters(id: Long) =
        searchTaskDao.incrementFoundCounters(id)

    suspend fun markTaskRead(id: Long) =
        searchTaskDao.markTaskRead(id)

    suspend fun moveSearchTaskToTrash(id: Long) = searchTaskDao.setDeleted(id, true)
    suspend fun restoreSearchTask(id: Long) = searchTaskDao.setDeleted(id, false)
    suspend fun hardDeleteSearchTask(id: Long) = searchTaskDao.hardDeleteById(id)

    suspend fun getListingById(id: Long): FoundListing? =
        foundListingDao.getById(id)?.toDomain()

    suspend fun getSeenItemIds(): Set<String> =
        seenListingDao.getAllIds().toHashSet()

    suspend fun markItemSeen(avitoItemId: String) {
        if (avitoItemId.isNotBlank()) {
            seenListingDao.insert(SeenListingEntity(avitoItemId = avitoItemId))
        }
    }

    suspend fun markItemsSeenBatch(avitoItemIds: Collection<String>) {
        val entities = avitoItemIds
            .filter { it.isNotBlank() }
            .distinct()
            .map { SeenListingEntity(avitoItemId = it) }
        if (entities.isNotEmpty()) {
            seenListingDao.insertAll(entities)
        }
    }

    suspend fun saveFoundListing(listing: FoundListing, maxFeedLimit: Int): Long {
        return database.withTransaction {
            if (listing.avitoItemId.isNotBlank()) {
                seenListingDao.insert(SeenListingEntity(avitoItemId = listing.avitoItemId))
            }
            val id = foundListingDao.insert(listing.toEntity())
            foundListingDao.trimVisibleForTask(listing.taskId, maxOf(maxFeedLimit, MAX_DB_FEED_RETENTION).coerceIn(5, 200))
            id
        }
    }

    suspend fun trimFeedToLimit(limit: Int) {
        val safe = maxOf(limit, MAX_DB_FEED_RETENTION).coerceIn(5, 200)
        foundListingDao.getVisibleTaskIds().forEach { taskId ->
            foundListingDao.trimVisibleForTask(taskId, safe)
        }
    }

    suspend fun hideListing(id: Long) = foundListingDao.hideById(id)
    suspend fun restoreListing(id: Long) = foundListingDao.unhideById(id)
    suspend fun markListingViewed(id: Long) = foundListingDao.markViewed(id)
    suspend fun clearFeed() {
        database.withTransaction {
            foundListingDao.clearAll()
            searchTaskDao.clearAllUnreadNew()
        }
    }

    suspend fun pruneOldHistoryIfNeeded() {
        val now = System.currentTimeMillis()
        if (now - lastPruneAtMillis < PRUNE_INTERVAL_MS) return
        lastPruneAtMillis = now
        seenListingDao.pruneOlderThan(now - SEEN_RETENTION_MS)
        replyHistoryDao.pruneOlderThan(now - REPLY_HISTORY_RETENTION_MS)
    }

    suspend fun insertDemoListings() {
        val now = System.currentTimeMillis()
        val settings = getAppSettings()
        val demos = listOf(
            FoundListingEntity(
                taskId = 0L,
                avitoItemId = "demo_${now}_1",
                title = "iPhone 15 Pro 256 ГБ Natural Titanium",
                priceRub = 76_500,
                batteryPercent = 91,
                matchedAttributeBadge = "АКБ 91%",
                sellerName = "Дмитрий",
                sellerRating = 4.9,
                sellerUrl = "https://www.avito.ru/user/demo111aaa/profile",
                sellerCanonicalKey = "avito.ru/user/demo111aaa",
                listingUrl = "https://www.avito.ru/krasnodar/telefony/iphone_15_pro_256_demo1",
                foundAtMillis = now,
                isTopPrice = true
            ),
            FoundListingEntity(
                taskId = 0L,
                avitoItemId = "demo_${now}_2",
                title = "Logitech G502 X Lightspeed белая, полный комплект",
                priceRub = 6_900,
                batteryPercent = null,
                matchedAttributeBadge = null,
                sellerName = "Елена",
                sellerRating = 5.0,
                sellerUrl = "https://www.avito.ru/user/demo222bbb/profile",
                sellerCanonicalKey = "avito.ru/user/demo222bbb",
                listingUrl = "https://www.avito.ru/krasnodar/tovary_dlya_kompyutera/logitech_g502_x_demo2",
                foundAtMillis = now - 120_000L
            ),
            FoundListingEntity(
                taskId = 0L,
                avitoItemId = "demo_${now}_3",
                title = "Игровой ПК Ryzen 9 / RTX 3060 / ОЗУ 32 ГБ",
                priceRub = 68_000,
                batteryPercent = null,
                matchedAttributeBadge = "ОЗУ 32",
                sellerName = "Андрей",
                sellerRating = 4.7,
                sellerUrl = "https://www.avito.ru/user/demo333ccc/profile",
                sellerCanonicalKey = "avito.ru/user/demo333ccc",
                listingUrl = "https://www.avito.ru/krasnodar/nastolnye_kompyutery/pc_ryzen_demo3",
                foundAtMillis = now - 300_000L
            )
        )
        database.withTransaction {
            foundListingDao.insertAll(demos)
            foundListingDao.trimVisibleForTask(0L, maxOf(settings.maxFeedListings, MAX_DB_FEED_RETENTION).coerceIn(5, 200))
        }
    }

    suspend fun getEnabledBlacklistKeys(): Set<String> =
        blacklistDao.getEnabledCanonicalKeys().toHashSet()

    suspend fun isSellerBlacklisted(rawSellerUrlOrKey: String): Boolean {
        val canonicalKey = SellerUrlNormalizer.normalize(rawSellerUrlOrKey) ?: return false
        return blacklistDao.isPresentAndNotDeleted(canonicalKey)
    }

    suspend fun updateListingSellerInfo(
        listingId: Long,
        sellerName: String,
        sellerUrl: String,
        canonicalKey: String,
        sellerRating: Double?,
        sellerReviewsCount: Int?
    ) = foundListingDao.updateSellerInfo(
        listingId = listingId,
        sellerName = sellerName,
        sellerUrl = sellerUrl,
        canonicalKey = canonicalKey,
        sellerRating = sellerRating,
        sellerReviewsCount = sellerReviewsCount
    )

    suspend fun blacklistSeller(
        rawSellerUrl: String,
        note: String = ""
    ): String? {
        val canonicalKey = SellerUrlNormalizer.normalize(rawSellerUrl) ?: return null
        val entity = BlacklistedSellerEntity(
            canonicalKey = canonicalKey,
            originalUrl = SellerUrlNormalizer.toFullUrl(canonicalKey),
            note = note.trim(),
            isEnabled = true,
            isDeleted = false
        )
        val cleanNote = note.trim()
        val isRealSellerName = cleanNote.length >= 2 &&
            !cleanNote.equals("Продавец", ignoreCase = true) &&
            !cleanNote.contains("avito.ru", ignoreCase = true) &&
            !cleanNote.contains("olx.", ignoreCase = true) &&
            !cleanNote.contains("ebay.", ignoreCase = true)
        database.withTransaction {
            blacklistDao.upsert(entity)
            foundListingDao.setBlacklistedFlagBySeller(canonicalKey, true)
            if (isRealSellerName) {
                foundListingDao.setBlacklistedFlagBySellerName(cleanNote, true)
            }
        }
        return canonicalKey
    }

    suspend fun setBlacklistSellerEnabled(canonicalKey: String, enabled: Boolean) {
        blacklistDao.setEnabled(canonicalKey, enabled)
    }

    suspend fun moveBlacklistSellerToTrash(canonicalKey: String) {
        database.withTransaction {
            blacklistDao.setDeleted(canonicalKey, true)
            foundListingDao.setBlacklistedFlagBySeller(canonicalKey, false)
        }
    }

    suspend fun restoreBlacklistSeller(canonicalKey: String) {
        database.withTransaction {
            blacklistDao.setDeleted(canonicalKey, false)
            foundListingDao.setBlacklistedFlagBySeller(canonicalKey, true)
        }
    }

    suspend fun hardDeleteBlacklistSeller(canonicalKey: String) {
        database.withTransaction {
            blacklistDao.hardDeleteByKey(canonicalKey)
            foundListingDao.setBlacklistedFlagBySeller(canonicalKey, false)
        }
    }

    suspend fun moveAllBlacklistToTrash() {
        val keys = blacklistDao.getAllActiveCanonicalKeys()
        database.withTransaction {
            blacklistDao.softClearAll()
            keys.forEach { foundListingDao.setBlacklistedFlagBySeller(it, false) }
        }
    }

    suspend fun importBlacklistBatch(rawText: String): BlacklistImportResult {
        val existing = blacklistDao.getAllActiveCanonicalKeys().toHashSet()
        val parsed = SellerUrlNormalizer.parseAndMergeBatch(rawText, existing)
        if (parsed.newItems.isNotEmpty()) {
            database.withTransaction {
                parsed.newItems.forEach { item ->
                    blacklistDao.upsert(
                        BlacklistedSellerEntity(
                            canonicalKey = item.canonicalKey,
                            originalUrl = item.originalUrl,
                            isEnabled = true,
                            isDeleted = false
                        )
                    )
                    foundListingDao.setBlacklistedFlagBySeller(item.canonicalKey, true)
                }
            }
        }
        return parsed
    }

    suspend fun addStopWordsRaw(rawInput: String): StopWordsMergeResult {
        val current = getFilterConfig()
        val merged = StopWordsManager.mergeRawInput(current.stopWords, rawInput)
        val mergedLower = merged.merged.map { it.lowercase(Locale.ROOT) }.toSet()
        val cleanedTrash = current.trashedStopWords.filterNot {
            it.lowercase(Locale.ROOT) in mergedLower
        }
        saveFilterConfig(current.copy(stopWords = merged.merged, trashedStopWords = cleanedTrash))
        return merged
    }

    suspend fun toggleStopWordPaused(word: String) {
        val key = StopWordsManager.normalizeWord(word).lowercase(Locale.ROOT)
        updateFilterConfig { current ->
            val nextPaused = current.pausedStopWords.toMutableSet()
            if (!nextPaused.add(key)) {
                nextPaused.remove(key)
            }
            current.copy(pausedStopWords = nextPaused)
        }
    }

    suspend fun moveStopWordToTrash(word: String) {
        val cleaned = StopWordsManager.normalizeWord(word)
        val key = cleaned.lowercase(Locale.ROOT)
        updateFilterConfig { current ->
            val updatedWords = StopWordsManager.removeWord(current.stopWords, cleaned)
            val updatedPaused = current.pausedStopWords.filterNot { it == key }.toSet()
            val updatedTrash = StopWordsManager.mergeStopWords(current.trashedStopWords, listOf(cleaned)).merged
            current.copy(
                stopWords = updatedWords,
                pausedStopWords = updatedPaused,
                trashedStopWords = updatedTrash
            )
        }
    }

    suspend fun restoreStopWord(word: String) {
        val cleaned = StopWordsManager.normalizeWord(word)
        updateFilterConfig { current ->
            val updatedWords = StopWordsManager.mergeStopWords(current.stopWords, listOf(cleaned)).merged
            val updatedTrash = StopWordsManager.removeWord(current.trashedStopWords, cleaned)
            current.copy(stopWords = updatedWords, trashedStopWords = updatedTrash)
        }
    }

    suspend fun hardDeleteTrashedStopWord(word: String) {
        updateFilterConfig { current ->
            current.copy(trashedStopWords = StopWordsManager.removeWord(current.trashedStopWords, word))
        }
    }

    suspend fun moveAllStopWordsToTrash() {
        updateFilterConfig { current ->
            val mergedTrash = StopWordsManager.mergeStopWords(
                current.trashedStopWords,
                current.stopWords
            ).merged
            current.copy(
                stopWords = emptyList(),
                pausedStopWords = emptySet(),
                trashedStopWords = mergedTrash
            )
        }
    }

    suspend fun upsertTemplate(template: MessageTemplate): Long {
        return if (template.id == 0L) {
            templateDao.insert(template.toEntity())
        } else {
            templateDao.update(template.toEntity())
            template.id
        }
    }

    suspend fun setTemplateEnabled(id: Long, enabled: Boolean) = templateDao.setEnabled(id, enabled)
    suspend fun moveTemplateToTrash(id: Long) = templateDao.setDeleted(id, true)
    suspend fun restoreTemplate(id: Long) = templateDao.setDeleted(id, false)
    suspend fun hardDeleteTemplate(id: Long) = templateDao.hardDeleteById(id)

    suspend fun emptyAllTrash() {
        database.withTransaction {
            searchTaskDao.emptyTrash()
            templateDao.emptyTrash()
            blacklistDao.emptyTrash()
        }
        updateFilterConfig { it.copy(trashedStopWords = emptyList()) }
    }

    suspend fun prepareReplyForListing(
        listing: FoundListing,
        excludeTemplateId: Long? = null
    ): PreparedReply? {
        val templates = templateDao.getAllActive().map { it.toDomain() }
        val settings = settingsDataStore.getAppSettings()
        val prepared = templateEngine.generateMessage(
            templates = templates,
            orderMode = settings.templateOrderMode,
            modelTitle = listing.title,
            priceRub = listing.priceRub,
            enableVariables = settings.templateVariablesEnabled,
            enableSynonymizer = settings.templateSynonymizerEnabled,
            lastUsedTemplateId = settings.lastUsedTemplateId,
            lastSequentialIndex = settings.lastSequentialTemplateIndex,
            excludeTemplateId = excludeTemplateId
        ) ?: return null

        settingsDataStore.updateAppSettings {
            it.copy(
                lastUsedTemplateId = prepared.templateId,
                lastSequentialTemplateIndex = prepared.sequentialIndex
            )
        }
        return prepared
    }

    suspend fun checkReplyRateLimit(sellerUrlOrKey: String): RateLimitDecision {
        val settings = settingsDataStore.getAppSettings()
        val since = System.currentTimeMillis() - ReplyRateLimiter.SELLER_COOLDOWN_MILLIS
        val recent = replyHistoryDao.getSince(since).map { it.toDomain() }
        return rateLimiter.evaluate(
            sellerUrlOrCanonicalKey = sellerUrlOrKey,
            recentHistory = recent,
            maxSentPerHour = settings.maxAutoMessagesPerHour
        )
    }

    suspend fun recordReplyEvent(
        listingId: Long,
        avitoItemId: String,
        sellerCanonicalKey: String,
        status: ReplyStatus,
        usedText: String
    ) {
        val now = System.currentTimeMillis()
        val normalizedKey = SellerUrlNormalizer.normalize(sellerCanonicalKey) ?: sellerCanonicalKey
        database.withTransaction {
            foundListingDao.updateReplyStatus(
                listingId = listingId,
                status = status.name,
                usedText = usedText,
                repliedAtMillis = now
            )
            replyHistoryDao.insert(
                ReplyHistoryEntity(
                    listingId = listingId,
                    avitoItemId = avitoItemId,
                    sellerCanonicalKey = normalizedKey,
                    status = status.name,
                    usedText = usedText,
                    repliedAtMillis = now
                )
            )
        }
    }

    suspend fun getFilterConfig(): FilterConfig = settingsDataStore.getFilterConfig()
    suspend fun saveFilterConfig(config: FilterConfig) = settingsDataStore.saveFilterConfig(config)
    suspend fun updateFilterConfig(transform: (FilterConfig) -> FilterConfig) =
        settingsDataStore.updateFilterConfig(transform)

    suspend fun getAppSettings(): AppSettings = settingsDataStore.getAppSettings()
    suspend fun saveAppSettings(settings: AppSettings) = settingsDataStore.saveAppSettings(settings)
    suspend fun updateAppSettings(transform: (AppSettings) -> AppSettings) =
        settingsDataStore.updateAppSettings(transform)

    override suspend fun readFullSnapshot(): AppConfigurationSnapshot {
        return AppConfigurationSnapshot(
            searchTasks = searchTaskDao.getAllActive().map { it.toDomain() },
            filterConfig = settingsDataStore.getFilterConfig(),
            blacklist = blacklistDao.getAllActive().map { it.toDomain() },
            templates = templateDao.getAllActive().map { it.toDomain() },
            settings = settingsDataStore.getAppSettings()
        )
    }

    override suspend fun writeFullSnapshot(
        snapshot: AppConfigurationSnapshot,
        replaceAll: Boolean
    ) {
        database.withTransaction {
            searchTaskDao.clearAll()
            searchTaskDao.insertAll(snapshot.searchTasks.map { it.copy(id = 0L, isDeleted = false).toEntity() })

            blacklistDao.clearAll()
            blacklistDao.insertAllIgnore(snapshot.blacklist.map { it.copy(isDeleted = false).toEntity() })

            templateDao.clearAll()
            templateDao.insertAll(snapshot.templates.map { it.copy(id = 0L, isDeleted = false).toEntity() })

            snapshot.blacklist.forEach {
                foundListingDao.setBlacklistedFlagBySeller(it.canonicalKey, it.isEnabled)
            }
        }
        settingsDataStore.saveFilterConfig(snapshot.filterConfig)
        settingsDataStore.saveAppSettings(snapshot.settings)
    }

    companion object {
        private const val PRUNE_INTERVAL_MS = 24L * 60L * 60L * 1_000L
        private const val SEEN_RETENTION_MS = 30L * 24L * 60L * 60L * 1_000L
        private const val REPLY_HISTORY_RETENTION_MS = 14L * 24L * 60L * 60L * 1_000L
        private const val MAX_DB_FEED_RETENTION = 100
    }
}
