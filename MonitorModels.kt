package com.avitohunter.app.domain.model

data class ParsedListingSummary(
    val avitoItemId: String,
    val title: String,
    val priceRub: Int,
    val listingUrl: String,
    val imageUrl: String? = null,
    val snippet: String = "",
    val sellerNameHint: String? = null,
    val sellerUrlHint: String? = null,
    val sellerRatingHint: Double? = null,
    val sellerReviewsCountHint: Int? = null,
    val isCompanyHint: Boolean? = null,
    val publishedAtMillisHint: Long? = null,
    val publishedTimeIsApproxHint: Boolean = false
)

data class ParsedListingDetails(
    val avitoItemId: String,
    val title: String,
    val priceRub: Int,
    val listingUrl: String,
    val imageUrl: String? = null,
    val description: String,
    val sellerName: String,
    val sellerUrl: String,
    val sellerRating: Double? = null,
    val sellerReviewsCount: Int? = null,
    val accountSinceText: String? = null,
    val accountAgeMonths: Int? = null,
    val activeListingsCount: Int? = null,
    val isCompanyOrShop: Boolean = false,
    val publishedAtMillis: Long? = null,
    val publishedTimeIsApprox: Boolean = false
)

enum class RejectReason {
    DUPLICATE_ITEM,
    PRICE_OUT_OF_RANGE,
    BLACKLISTED_SELLER,
    MISSING_REQUIRED_MODEL_WORD,
    STOP_WORD_MATCHED,
    WHITE_WORDS_NOT_MATCHED,
    NUMERIC_RULE_MISSING,
    NUMERIC_RULE_OUT_OF_RANGE,
    SELLER_IS_COMPANY,
    SELLER_NO_REVIEWS,
    SELLER_RATING_TOO_LOW,
    SELLER_REVIEWS_TOO_FEW,
    SELLER_ACCOUNT_TOO_NEW,
    SELLER_TOO_MANY_LISTINGS
}

sealed interface FilterDecision {
    data class Accepted(
        val batteryPercent: Int? = null,
        val matchedAttributeBadge: String? = null,
        val sellerCanonicalKey: String,
        val isBlacklistedSeller: Boolean = false
    ) : FilterDecision

    data class Rejected(
        val reason: RejectReason,
        val detail: String = ""
    ) : FilterDecision
}

enum class MonitorRunState {
    IDLE,
    ACTIVE,
    SILENT_NIGHT,
    PAUSED_NIGHT,
    PAUSED_CAPTCHA,
    PAUSED_MANUAL,
    PAUSED_TIMEOUT_6H
}

data class MonitorRuntimeSnapshot(
    val runState: MonitorRunState = MonitorRunState.IDLE,
    val activeTaskId: Long? = null,
    val activeTaskName: String? = null,
    val isScanningNow: Boolean = false,
    val lastCheckAtMillis: Long? = null,
    val nextCheckAtMillis: Long? = null,
    val sessionStartedAtMillis: Long? = null,
    val sessionFoundCount: Int = 0,
    val totalUnreadCount: Int = 0,
    val sessionFilteredOutCount: Int = 0,
    val nightFoundCount: Int = 0,
    val captchaCooldownUntilMillis: Long? = null,
    val lastCaptchaHitAtMillis: Long? = null,
    val captchaUrl: String? = null,
    val captchaReason: String? = null,
    val lastRejectReason: RejectReason? = null,
    val lastErrorMessage: String? = null
)

sealed interface ScrapeOutcome<out T> {
    data class Success<T>(val data: T) : ScrapeOutcome<T>
    data class CaptchaOrBlock(
        val httpCode: Int?,
        val reason: String,
        val blockedUrl: String
    ) : ScrapeOutcome<Nothing>
    data class NetworkError(val message: String) : ScrapeOutcome<Nothing>
}
