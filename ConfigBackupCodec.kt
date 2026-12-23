package com.avitohunter.app.domain.logic

import com.avitohunter.app.domain.model.AppConfigurationSnapshot
import com.avitohunter.app.domain.model.AppSettings
import com.avitohunter.app.domain.model.AppSettingsBackupDto
import com.avitohunter.app.domain.model.AvitoHunterBackupDto
import com.avitohunter.app.domain.model.BackupApplyReport
import com.avitohunter.app.domain.model.BackupImportMode
import com.avitohunter.app.domain.model.BackupParseError
import com.avitohunter.app.domain.model.BackupParseResult
import com.avitohunter.app.domain.model.BlacklistedSeller
import com.avitohunter.app.domain.model.BlacklistedSellerBackupDto
import com.avitohunter.app.domain.model.FilterConfig
import com.avitohunter.app.domain.model.FilterConfigBackupDto
import com.avitohunter.app.domain.model.ForegroundServiceMode
import com.avitohunter.app.domain.model.MessageTemplate
import com.avitohunter.app.domain.model.MessageTemplateBackupDto
import com.avitohunter.app.domain.model.NightBehavior
import com.avitohunter.app.domain.model.ProxyType
import com.avitohunter.app.domain.model.ResponseMode
import com.avitohunter.app.domain.model.SwipeActionMode
import com.avitohunter.app.domain.model.ReminderSoundSource
import com.avitohunter.app.domain.model.ScrapeEngineMode
import com.avitohunter.app.domain.model.SearchTask
import com.avitohunter.app.domain.model.SearchTaskBackupDto
import com.avitohunter.app.domain.model.TemplateOrderMode
import com.avitohunter.app.domain.model.ThemeMode
import com.avitohunter.app.domain.model.TimeDisplayMode
import com.avitohunter.app.domain.model.ValidatedBackupPreview
import com.avitohunter.app.domain.model.WhiteWordsMatchMode
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

object ConfigBackupCodec {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(
        snapshot: AppConfigurationSnapshot,
        appVersionName: String = "3.2",
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val dto = AvitoHunterBackupDto(
            schemaVersion = AvitoHunterBackupDto.CURRENT_SCHEMA_VERSION,
            exportedAtMillis = nowMillis,
            appVersionName = appVersionName,
            searchTasks = snapshot.searchTasks.filterNot { it.isDeleted }.map {
                SearchTaskBackupDto(
                    name = it.name,
                    url = it.url,
                    isEnabled = it.isEnabled,
                    numericRules = it.numericRules,
                    targetPriceRub = it.targetPriceRub,
                    minPriceRub = it.minPriceRub,
                    maxPriceRub = it.maxPriceRub
                )
            },
            filters = snapshot.filterConfig.toDto(),
            blacklist = snapshot.blacklist.filterNot { it.isDeleted }.map {
                BlacklistedSellerBackupDto(
                    canonicalKey = it.canonicalKey,
                    originalUrl = it.originalUrl,
                    note = it.note,
                    isEnabled = it.isEnabled
                )
            },
            templates = snapshot.templates.filterNot { it.isDeleted }.map {
                MessageTemplateBackupDto(title = it.title, body = it.body, isEnabled = it.isEnabled)
            },
            settings = snapshot.settings.toDto()
        )
        return json.encodeToString(dto)
    }

    fun decodeAndValidate(rawJson: String): BackupParseResult {
        if (rawJson.isBlank()) {
            return BackupParseResult.Invalid(BackupParseError.EMPTY_CONTENT)
        }

        val dto = try {
            json.decodeFromString<AvitoHunterBackupDto>(rawJson)
        } catch (e: SerializationException) {
            return BackupParseResult.Invalid(BackupParseError.INVALID_JSON_SYNTAX, e.message.orEmpty())
        } catch (e: IllegalArgumentException) {
            return BackupParseResult.Invalid(BackupParseError.INVALID_JSON_SYNTAX, e.message.orEmpty())
        }

        if (dto.schemaVersion !in 1..AvitoHunterBackupDto.CURRENT_SCHEMA_VERSION) {
            return BackupParseResult.Invalid(
                BackupParseError.UNSUPPORTED_SCHEMA_VERSION,
                dto.schemaVersion.toString()
            )
        }

        var skippedTasks = 0
        val seenTaskUrls = LinkedHashSet<String>()
        val validTasks = mutableListOf<SearchTask>()
        dto.searchTasks.forEach { item ->
            val trimmedName = item.name.trim()
            val normalizedUrl = FilterValidator.normalizeAndValidateSearchUrl(item.url)
            if (trimmedName.isEmpty() || normalizedUrl == null) {
                skippedTasks++
            } else if (seenTaskUrls.add(normalizedUrl.lowercase(Locale.ROOT))) {
                val safeMinPrice = item.minPriceRub?.takeIf { it >= 0 }
                val safeMaxPrice = item.maxPriceRub?.takeIf { it > 0 && (safeMinPrice == null || it >= safeMinPrice) }
                validTasks.add(
                    SearchTask(
                        name = trimmedName,
                        url = normalizedUrl,
                        isEnabled = item.isEnabled,
                        numericRules = item.numericRules.filter { FilterValidator.validateNumericRule(it) },
                        targetPriceRub = item.targetPriceRub?.takeIf { it > 0 },
                        minPriceRub = safeMinPrice,
                        maxPriceRub = safeMaxPrice
                    )
                )
            }
        }

        var skippedBlacklist = 0
        val seenBlacklist = LinkedHashSet<String>()
        val validBlacklist = mutableListOf<BlacklistedSeller>()
        dto.blacklist.forEach { item ->
            val key = SellerUrlNormalizer.normalize(item.canonicalKey)
                ?: SellerUrlNormalizer.normalize(item.originalUrl)
            if (key == null) {
                skippedBlacklist++
            } else if (seenBlacklist.add(key)) {
                validBlacklist.add(
                    BlacklistedSeller(
                        canonicalKey = key,
                        originalUrl = SellerUrlNormalizer.toFullUrl(key),
                        note = item.note.trim(),
                        isEnabled = item.isEnabled
                    )
                )
            }
        }

        val validTemplates = dto.templates.mapNotNull { item ->
            val title = item.title.trim()
            val body = item.body.trim()
            if (title.isEmpty() || body.isEmpty()) null
            else MessageTemplate(title = title, body = body, isEnabled = item.isEnabled)
        }

        val snapshot = AppConfigurationSnapshot(
            searchTasks = validTasks,
            filterConfig = dto.filters.toSanitizedDomain(),
            blacklist = validBlacklist,
            templates = validTemplates,
            settings = dto.settings.toSanitizedDomain()
        )

        return BackupParseResult.Valid(
            ValidatedBackupPreview(
                snapshot = snapshot,
                schemaVersion = dto.schemaVersion,
                skippedInvalidTasks = skippedTasks,
                skippedInvalidBlacklist = skippedBlacklist
            )
        )
    }

    fun applyImport(
        current: AppConfigurationSnapshot,
        incoming: AppConfigurationSnapshot,
        mode: BackupImportMode
    ): Pair<AppConfigurationSnapshot, BackupApplyReport> {
        if (mode == BackupImportMode.REPLACE) {
            val preservedLocalSettings = incoming.settings.copy(
                proxyPassword = current.settings.proxyPassword,
                logFileUri = current.settings.logFileUri,
                logFileDisplayName = current.settings.logFileDisplayName,
                reminderCustomSoundUri = current.settings.reminderCustomSoundUri
            )
            val replaced = incoming.copy(settings = preservedLocalSettings)
            val report = BackupApplyReport(
                mode = BackupImportMode.REPLACE,
                tasksAddedOrSet = replaced.searchTasks.size,
                stopWordsAddedOrSet = replaced.filterConfig.stopWords.size,
                blacklistAddedOrSet = replaced.blacklist.size,
                templatesAddedOrSet = replaced.templates.size
            )
            return replaced to report
        }

        val existingTaskUrls = current.searchTasks
            .map { it.url.trim().lowercase(Locale.ROOT) }
            .toMutableSet()
        val addedTasks = incoming.searchTasks.filter { task ->
            existingTaskUrls.add(task.url.trim().lowercase(Locale.ROOT))
        }

        val mergedStopWords = StopWordsManager.mergeStopWords(
            existing = current.filterConfig.stopWords,
            incoming = incoming.filterConfig.stopWords
        )
        val mergedRequiredWords = StopWordsManager.mergeStopWords(
            existing = current.filterConfig.requiredModelWords,
            incoming = incoming.filterConfig.requiredModelWords
        )
        val mergedWhiteWords = StopWordsManager.mergeStopWords(
            existing = current.filterConfig.whiteWords,
            incoming = incoming.filterConfig.whiteWords
        )

        val mergedFilters = current.filterConfig.copy(
            requiredModelWords = mergedRequiredWords.merged,
            stopWords = mergedStopWords.merged,
            whiteWords = mergedWhiteWords.merged
        )

        val existingBlacklistKeys = current.blacklist
            .map { it.canonicalKey.lowercase(Locale.ROOT) }
            .toMutableSet()
        val addedBlacklist = incoming.blacklist.filter { entry ->
            existingBlacklistKeys.add(entry.canonicalKey.lowercase(Locale.ROOT))
        }

        val existingTemplateSignatures = current.templates
            .map { templateSignature(it) }
            .toMutableSet()
        val addedTemplates = incoming.templates.filter { tpl ->
            existingTemplateSignatures.add(templateSignature(tpl))
        }

        val mergedSnapshot = AppConfigurationSnapshot(
            searchTasks = current.searchTasks + addedTasks,
            filterConfig = mergedFilters,
            blacklist = current.blacklist + addedBlacklist,
            templates = current.templates + addedTemplates,
            settings = current.settings
        )

        val report = BackupApplyReport(
            mode = BackupImportMode.MERGE,
            tasksAddedOrSet = addedTasks.size,
            stopWordsAddedOrSet = mergedStopWords.addedCount,
            blacklistAddedOrSet = addedBlacklist.size,
            templatesAddedOrSet = addedTemplates.size
        )
        return mergedSnapshot to report
    }

    private fun templateSignature(template: MessageTemplate): String =
        "${template.title.trim().lowercase(Locale.ROOT)}::${template.body.trim().lowercase(Locale.ROOT)}"

    private fun FilterConfig.toDto() = FilterConfigBackupDto(
        requiredModelWords = requiredModelWords,
        stopWords = stopWords,
        pausedStopWords = pausedStopWords.toList(),
        stopWordsMasterEnabled = stopWordsMasterEnabled,
        blacklistMasterEnabled = blacklistMasterEnabled,
        whiteWords = whiteWords,
        whiteWordsMatchMode = whiteWordsMatchMode.name,
        minSellerRating = minSellerRating,
        minSellerReviews = minSellerReviews,
        showSellersWithoutReviews = showSellersWithoutReviews,
        minAccountAgeMonths = minAccountAgeMonths,
        maxActiveListings = maxActiveListings,
        privateSellersOnly = privateSellersOnly
    )

    private fun FilterConfigBackupDto.toSanitizedDomain() = FilterConfig(
        requiredModelWords = StopWordsManager.mergeStopWords(emptyList(), requiredModelWords).merged,
        stopWords = StopWordsManager.mergeStopWords(emptyList(), stopWords).merged,
        pausedStopWords = pausedStopWords.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.toSet(),
        stopWordsMasterEnabled = stopWordsMasterEnabled,
        blacklistMasterEnabled = blacklistMasterEnabled,
        whiteWords = StopWordsManager.mergeStopWords(emptyList(), whiteWords).merged,
        whiteWordsMatchMode = safeEnum(whiteWordsMatchMode, WhiteWordsMatchMode.ANY),
        minSellerRating = minSellerRating?.takeIf { it in 1.0..5.0 },
        minSellerReviews = minSellerReviews.coerceAtLeast(0),
        showSellersWithoutReviews = showSellersWithoutReviews,
        minAccountAgeMonths = minAccountAgeMonths.coerceAtLeast(0),
        maxActiveListings = maxActiveListings.coerceAtLeast(0),
        privateSellersOnly = privateSellersOnly
    )

    private fun AppSettings.toDto() = AppSettingsBackupDto(
        responseMode = responseMode.name,
        foregroundServiceMode = foregroundServiceMode.name,
        scrapeEngineMode = scrapeEngineMode.name,
        maxFeedListings = maxFeedListings,
        showBlacklistedInFeed = showBlacklistedInFeed,
        nightModeEnabled = nightModeEnabled,
        nightStartHour = nightStartHour,
        nightStartMinute = nightStartMinute,
        nightEndHour = nightEndHour,
        nightEndMinute = nightEndMinute,
        nightBehavior = nightBehavior.name,
        checkIntervalMinSec = checkIntervalMinSec,
        checkIntervalMaxSec = checkIntervalMaxSec,
        maxAutoMessagesPerHour = maxAutoMessagesPerHour,
        proxyType = proxyType.name,
        proxyHost = proxyHost,
        proxyPort = proxyPort,
        proxyUsername = proxyUsername,
        themeMode = themeMode.name,
        templateOrderMode = templateOrderMode.name,
        templateVariablesEnabled = templateVariablesEnabled,
        templateSynonymizerEnabled = templateSynonymizerEnabled,
        webViewAutoSendEnabled = webViewAutoSendEnabled,
        assistAutoSendEnabled = assistAutoSendEnabled,
        preferredBrowserPackage = preferredBrowserPackage,
        notificationSoundEnabled = notificationSoundEnabled,
        notificationVibrationEnabled = notificationVibrationEnabled,
        wakeScreenOnListing = wakeScreenOnListing,
        swipeActionMode = swipeActionMode.name,
        reminderRepeatEnabled = reminderRepeatEnabled,
        reminderRepeatCount = reminderRepeatCount,
        reminderRepeatIntervalMin = reminderRepeatIntervalMin,
        reminderSoundSource = reminderSoundSource.name,
        reminderMaxDurationSec = reminderMaxDurationSec,
        reminderRespectNightMode = reminderRespectNightMode,
        reminderOnManualPauseEnabled = reminderOnManualPauseEnabled,
        showListingReplyButton = showListingReplyButton,
        fetchDetailsForTimeAndSeller = fetchDetailsForTimeAndSeller,
        timeDisplayMode = timeDisplayMode.name
    )

    private fun AppSettingsBackupDto.toSanitizedDomain(): AppSettings {
        val safeMinInterval = checkIntervalMinSec.coerceAtLeast(FilterValidator.MIN_CHECK_INTERVAL_SEC)
        val safeMaxInterval = checkIntervalMaxSec.coerceAtLeast(safeMinInterval)
        return AppSettings(
            responseMode = safeEnum(responseMode, ResponseMode.ONE_CLICK_CLIPBOARD),
            foregroundServiceMode = safeEnum(
                foregroundServiceMode,
                ForegroundServiceMode.SPECIAL_USE_UNLIMITED
            ),
            scrapeEngineMode = safeEnum(scrapeEngineMode, ScrapeEngineMode.AUTO_HYBRID),
            maxFeedListings = maxFeedListings.coerceIn(10, 200),
            showBlacklistedInFeed = showBlacklistedInFeed,
            nightModeEnabled = nightModeEnabled,
            nightStartHour = nightStartHour.coerceIn(0, 23),
            nightStartMinute = nightStartMinute.coerceIn(0, 59),
            nightEndHour = nightEndHour.coerceIn(0, 23),
            nightEndMinute = nightEndMinute.coerceIn(0, 59),
            nightBehavior = safeEnum(nightBehavior, NightBehavior.FULL_PAUSE),
            checkIntervalMinSec = safeMinInterval,
            checkIntervalMaxSec = safeMaxInterval,
            maxAutoMessagesPerHour = maxAutoMessagesPerHour.coerceIn(
                FilterValidator.MIN_MESSAGES_PER_HOUR,
                FilterValidator.MAX_MESSAGES_PER_HOUR
            ),
            proxyType = safeEnum(proxyType, ProxyType.NONE),
            proxyHost = proxyHost.trim(),
            proxyPort = proxyPort?.takeIf { it in 1..65535 },
            proxyUsername = proxyUsername.trim(),
            proxyPassword = "",
            themeMode = safeEnum(themeMode, ThemeMode.SYSTEM),
            templateOrderMode = safeEnum(templateOrderMode, TemplateOrderMode.RANDOM_NO_REPEAT),
            templateVariablesEnabled = templateVariablesEnabled,
            templateSynonymizerEnabled = templateSynonymizerEnabled,
            webViewAutoSendEnabled = webViewAutoSendEnabled,
            assistAutoSendEnabled = assistAutoSendEnabled,
            preferredBrowserPackage = preferredBrowserPackage.trim(),
            notificationSoundEnabled = notificationSoundEnabled,
            notificationVibrationEnabled = notificationVibrationEnabled,
            wakeScreenOnListing = wakeScreenOnListing,
            swipeActionMode = safeEnum(swipeActionMode, SwipeActionMode.REVEAL_CONFIRM),
            reminderRepeatEnabled = reminderRepeatEnabled,
            reminderRepeatCount = reminderRepeatCount.coerceIn(1, 10),
            reminderRepeatIntervalMin = reminderRepeatIntervalMin.coerceIn(1, 60),
            reminderSoundSource = safeEnum(reminderSoundSource, ReminderSoundSource.BUILTIN_1),
            reminderMaxDurationSec = reminderMaxDurationSec.coerceIn(0, 60),
            reminderRespectNightMode = reminderRespectNightMode,
            reminderOnManualPauseEnabled = reminderOnManualPauseEnabled,
            showListingReplyButton = showListingReplyButton,
            fetchDetailsForTimeAndSeller = fetchDetailsForTimeAndSeller,
            timeDisplayMode = safeEnum(timeDisplayMode, TimeDisplayMode.SMART)
        )
    }

    private inline fun <reified T : Enum<T>> safeEnum(raw: String, fallback: T): T =
        enumValues<T>().firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: fallback
}
