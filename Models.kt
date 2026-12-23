package com.avitohunter.app.domain.model

import kotlinx.serialization.Serializable
import java.util.Locale
import java.util.UUID

@Serializable
data class NumericRangeRule(
    val id: String = UUID.randomUUID().toString(),
    val keyword: String,
    val minValue: Int? = null,
    val maxValue: Int? = null,
    val showWhenMissing: Boolean = true,
    val isEnabled: Boolean = true
)

data class SearchTask(
    val id: Long = 0L,
    val name: String,
    val url: String,
    val isEnabled: Boolean = true,
    val numericRules: List<NumericRangeRule> = emptyList(),
    val targetPriceRub: Int? = null,
    val minPriceRub: Int? = null,
    val maxPriceRub: Int? = null,
    val isInitializedBaseline: Boolean = false,
    val lastCheckedAtMillis: Long? = null,
    val lastListingFoundAtMillis: Long? = null,
    val lastListingPublishedAtMillis: Long? = null,
    val lastErrorText: String? = null,
    val hasUnreadNew: Boolean = false,
    val totalFoundCount: Int = 0,
    val unreadNewCount: Int = 0,
    val isDeleted: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class FoundListing(
    val id: Long = 0L,
    val taskId: Long,
    val avitoItemId: String = "",
    val title: String,
    val priceRub: Int,
    val batteryPercent: Int? = null,
    val matchedAttributeBadge: String? = null,
    val imageUrl: String? = null,
    val sellerName: String,
    val sellerRating: Double? = null,
    val sellerReviewsCount: Int? = null,
    val sellerUrl: String,
    val sellerCanonicalKey: String,
    val listingUrl: String,
    val foundAtMillis: Long = System.currentTimeMillis(),
    val publishedAtMillis: Long? = null,
    val publishedTimeIsApprox: Boolean = false,
    val isHidden: Boolean = false,
    val isBlacklistedSeller: Boolean = false,
    val isTopPrice: Boolean = false,
    val isViewed: Boolean = false,
    val replyStatus: ReplyStatus = ReplyStatus.NOT_REPLIED,
    val lastReplyText: String? = null,
    val lastRepliedAtMillis: Long? = null
)

data class BlacklistedSeller(
    val canonicalKey: String,
    val originalUrl: String,
    val note: String = "",
    val sellerRating: Double? = null,
    val sellerReviewsCount: Int? = null,
    val isEnabled: Boolean = true,
    val isDeleted: Boolean = false,
    val addedAtMillis: Long = System.currentTimeMillis()
)

data class MessageTemplate(
    val id: Long = 0L,
    val title: String,
    val body: String,
    val isEnabled: Boolean = true,
    val isDeleted: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis()
)

enum class WhiteWordsMatchMode {
    ANY,
    ALL
}

enum class StopWordPreset {
    RESELLERS_AND_SHOPS,
    DEFECTS_AND_REPAIRS,
    EXCHANGE_AND_ACCESSORIES
}

enum class TemplateOrderMode {
    RANDOM_NO_REPEAT,
    SEQUENTIAL
}

enum class ResponseMode {
    ONE_CLICK_CLIPBOARD,
    EMBEDDED_WEBVIEW,
    ACCESSIBILITY_ASSISTANT
}

enum class NightBehavior {
    FULL_PAUSE,
    SILENT_COLLECT
}

enum class ProxyType {
    NONE,
    HTTP,
    SOCKS5
}

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    ASH
}

enum class ForegroundServiceMode {
    SPECIAL_USE_UNLIMITED,
    DATA_SYNC_6H
}

enum class ScrapeEngineMode {
    AUTO_HYBRID,
    WEBVIEW_ONLY,
    HTTP_ONLY
}

enum class TimeDisplayMode {
    SMART,
    TIME_ONLY,
    DATE_AND_TIME
}

enum class SwipeActionMode {
    REVEAL_CONFIRM,
    INSTANT_SWIPE,
    MENU_ONLY
}

enum class ReminderSoundSource {
    BUILTIN_1,
    BUILTIN_2,
    BUILTIN_3,
    BUILTIN_4,
    BUILTIN_5,
    SYSTEM_DEFAULT,
    CUSTOM_URI
}

enum class FeedFilterMode {
    ALL,
    UNREPLIED_ONLY
}

data class FilterConfig(
    val requiredModelWords: List<String> = emptyList(),
    val stopWords: List<String> = emptyList(),
    val pausedStopWords: Set<String> = emptySet(),
    val trashedStopWords: List<String> = emptyList(),
    val stopWordsMasterEnabled: Boolean = true,
    val blacklistMasterEnabled: Boolean = true,
    val whiteWords: List<String> = emptyList(),
    val whiteWordsMatchMode: WhiteWordsMatchMode = WhiteWordsMatchMode.ANY,
    val minSellerRating: Double? = null,
    val minSellerReviews: Int = 0,
    val showSellersWithoutReviews: Boolean = true,
    val minAccountAgeMonths: Int = 0,
    val maxActiveListings: Int = 0,
    val privateSellersOnly: Boolean = false
) {
    fun activeStopWords(): List<String> {
        if (!stopWordsMasterEnabled) return emptyList()
        val pausedLower = pausedStopWords.map { it.lowercase(Locale.ROOT) }.toSet()
        return stopWords.filterNot { it.lowercase(Locale.ROOT) in pausedLower }
    }
}

data class AppSettings(
    val responseMode: ResponseMode = ResponseMode.ONE_CLICK_CLIPBOARD,
    val foregroundServiceMode: ForegroundServiceMode = ForegroundServiceMode.SPECIAL_USE_UNLIMITED,
    val scrapeEngineMode: ScrapeEngineMode = ScrapeEngineMode.AUTO_HYBRID,
    val maxFeedListings: Int = DEFAULT_FEED_LIMIT,
    val showBlacklistedInFeed: Boolean = false,
    val nightModeEnabled: Boolean = false,
    val nightStartHour: Int = 23,
    val nightStartMinute: Int = 0,
    val nightEndHour: Int = 8,
    val nightEndMinute: Int = 0,
    val nightBehavior: NightBehavior = NightBehavior.FULL_PAUSE,
    val checkIntervalMinSec: Int = 45,
    val checkIntervalMaxSec: Int = 90,
    val maxAutoMessagesPerHour: Int = 5,
    val proxyType: ProxyType = ProxyType.NONE,
    val proxyHost: String = "",
    val proxyPort: Int? = null,
    val proxyUsername: String = "",
    val proxyPassword: String = "",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val logFileUri: String? = null,
    val logFileDisplayName: String? = null,
    val templateOrderMode: TemplateOrderMode = TemplateOrderMode.RANDOM_NO_REPEAT,
    val templateVariablesEnabled: Boolean = false,
    val templateSynonymizerEnabled: Boolean = false,
    val lastUsedTemplateId: Long? = null,
    val lastSequentialTemplateIndex: Int? = null,
    val webViewAutoSendEnabled: Boolean = false,
    val assistAutoSendEnabled: Boolean = false,
    val preferredBrowserPackage: String = "",
    val notificationSoundEnabled: Boolean = true,
    val notificationVibrationEnabled: Boolean = true,
    val wakeScreenOnListing: Boolean = false,
    val swipeActionMode: SwipeActionMode = SwipeActionMode.REVEAL_CONFIRM,
    val reminderRepeatEnabled: Boolean = true,
    val reminderRepeatCount: Int = 3,
    val reminderRepeatIntervalMin: Int = 5,
    val reminderSoundSource: ReminderSoundSource = ReminderSoundSource.BUILTIN_1,
    val reminderCustomSoundUri: String = "",
    val reminderMaxDurationSec: Int = 2,
    val reminderRespectNightMode: Boolean = true,
    val reminderOnManualPauseEnabled: Boolean = true,
    val showListingReplyButton: Boolean = false,
    val fetchDetailsForTimeAndSeller: Boolean = false,
    val timeDisplayMode: TimeDisplayMode = TimeDisplayMode.SMART,
    val collapsedFeedGroupIds: Set<Long> = emptySet()
) {
    companion object {
        const val DEFAULT_FEED_LIMIT = 25
        val ALLOWED_FEED_LIMITS = listOf(15, 25, 50, 100)
    }
}

data class StopWordsMergeResult(
    val merged: List<String>,
    val addedCount: Int,
    val duplicateCount: Int
)

data class BlacklistBatchItem(
    val canonicalKey: String,
    val originalUrl: String
)

data class BlacklistImportResult(
    val newItems: List<BlacklistBatchItem>,
    val addedCount: Int,
    val duplicateCount: Int,
    val errorCount: Int
)

enum class ValidationError {
    SEARCH_NAME_BLANK,
    SEARCH_URL_BLANK,
    SEARCH_URL_INVALID_AVITO,
    NUMERIC_RULE_RANGE_INVALID,
    RATING_OUT_OF_RANGE,
    REVIEWS_NEGATIVE,
    ACCOUNT_AGE_NEGATIVE,
    MAX_LISTINGS_NEGATIVE,
    INTERVAL_TOO_SMALL,
    INTERVAL_RANGE_INVALID,
    MAX_MESSAGES_INVALID,
    PROXY_HOST_REQUIRED,
    PROXY_PORT_INVALID
}

data class ValidationResult(
    val errors: Set<ValidationError> = emptySet()
) {
    val isValid: Boolean get() = errors.isEmpty()
}
