package com.avitohunter.app.domain.model

import kotlinx.serialization.Serializable

enum class BackupImportMode {
    MERGE,
    REPLACE
}

@Serializable
data class AvitoHunterBackupDto(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAtMillis: Long = System.currentTimeMillis(),
    val appVersionName: String = "3.2",
    val searchTasks: List<SearchTaskBackupDto> = emptyList(),
    val filters: FilterConfigBackupDto = FilterConfigBackupDto(),
    val blacklist: List<BlacklistedSellerBackupDto> = emptyList(),
    val templates: List<MessageTemplateBackupDto> = emptyList(),
    val settings: AppSettingsBackupDto = AppSettingsBackupDto()
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 2
    }
}

@Serializable
data class SearchTaskBackupDto(
    val name: String,
    val url: String,
    val isEnabled: Boolean = true,
    val numericRules: List<NumericRangeRule> = emptyList(),
    val targetPriceRub: Int? = null,
    val minPriceRub: Int? = null,
    val maxPriceRub: Int? = null
)

@Serializable
data class FilterConfigBackupDto(
    val requiredModelWords: List<String> = emptyList(),
    val stopWords: List<String> = emptyList(),
    val pausedStopWords: List<String> = emptyList(),
    val stopWordsMasterEnabled: Boolean = true,
    val blacklistMasterEnabled: Boolean = true,
    val whiteWords: List<String> = emptyList(),
    val whiteWordsMatchMode: String = WhiteWordsMatchMode.ANY.name,
    val minSellerRating: Double? = null,
    val minSellerReviews: Int = 0,
    val showSellersWithoutReviews: Boolean = true,
    val minAccountAgeMonths: Int = 0,
    val maxActiveListings: Int = 0,
    val privateSellersOnly: Boolean = false
)

@Serializable
data class BlacklistedSellerBackupDto(
    val canonicalKey: String,
    val originalUrl: String = "",
    val note: String = "",
    val isEnabled: Boolean = true
)

@Serializable
data class MessageTemplateBackupDto(
    val title: String,
    val body: String,
    val isEnabled: Boolean = true
)

@Serializable
data class AppSettingsBackupDto(
    val responseMode: String = ResponseMode.ONE_CLICK_CLIPBOARD.name,
    val foregroundServiceMode: String = ForegroundServiceMode.SPECIAL_USE_UNLIMITED.name,
    val scrapeEngineMode: String = ScrapeEngineMode.AUTO_HYBRID.name,
    val maxFeedListings: Int = AppSettings.DEFAULT_FEED_LIMIT,
    val showBlacklistedInFeed: Boolean = false,
    val nightModeEnabled: Boolean = false,
    val nightStartHour: Int = 23,
    val nightStartMinute: Int = 0,
    val nightEndHour: Int = 8,
    val nightEndMinute: Int = 0,
    val nightBehavior: String = NightBehavior.FULL_PAUSE.name,
    val checkIntervalMinSec: Int = 45,
    val checkIntervalMaxSec: Int = 90,
    val maxAutoMessagesPerHour: Int = 5,
    val proxyType: String = ProxyType.NONE.name,
    val proxyHost: String = "",
    val proxyPort: Int? = null,
    val proxyUsername: String = "",
    val themeMode: String = ThemeMode.SYSTEM.name,
    val templateOrderMode: String = TemplateOrderMode.RANDOM_NO_REPEAT.name,
    val templateVariablesEnabled: Boolean = false,
    val templateSynonymizerEnabled: Boolean = false,
    val webViewAutoSendEnabled: Boolean = false,
    val assistAutoSendEnabled: Boolean = false,
    val preferredBrowserPackage: String = "",
    val notificationSoundEnabled: Boolean = true,
    val notificationVibrationEnabled: Boolean = true,
    val wakeScreenOnListing: Boolean = false,
    val swipeActionMode: String = SwipeActionMode.REVEAL_CONFIRM.name,
    val reminderRepeatEnabled: Boolean = true,
    val reminderRepeatCount: Int = 3,
    val reminderRepeatIntervalMin: Int = 5,
    val reminderSoundSource: String = ReminderSoundSource.BUILTIN_1.name,
    val reminderMaxDurationSec: Int = 2,
    val reminderRespectNightMode: Boolean = true,
    val reminderOnManualPauseEnabled: Boolean = true,
    val showListingReplyButton: Boolean = false,
    val fetchDetailsForTimeAndSeller: Boolean = false,
    val timeDisplayMode: String = TimeDisplayMode.SMART.name
)

data class AppConfigurationSnapshot(
    val searchTasks: List<SearchTask>,
    val filterConfig: FilterConfig,
    val blacklist: List<BlacklistedSeller>,
    val templates: List<MessageTemplate>,
    val settings: AppSettings
)

data class ValidatedBackupPreview(
    val snapshot: AppConfigurationSnapshot,
    val schemaVersion: Int,
    val skippedInvalidTasks: Int,
    val skippedInvalidBlacklist: Int
)

enum class BackupParseError {
    EMPTY_CONTENT,
    INVALID_JSON_SYNTAX,
    UNSUPPORTED_SCHEMA_VERSION
}

sealed interface BackupParseResult {
    data class Valid(val preview: ValidatedBackupPreview) : BackupParseResult
    data class Invalid(val error: BackupParseError, val detail: String = "") : BackupParseResult
}

data class BackupApplyReport(
    val mode: BackupImportMode,
    val tasksAddedOrSet: Int,
    val stopWordsAddedOrSet: Int,
    val blacklistAddedOrSet: Int,
    val templatesAddedOrSet: Int
)
