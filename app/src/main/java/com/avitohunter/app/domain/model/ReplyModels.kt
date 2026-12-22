package com.avitohunter.app.domain.model

enum class ReplyStatus {
    NOT_REPLIED,
    CHAT_OPENED,
    SENT
}

data class ReplyHistoryRecord(
    val id: Long = 0L,
    val listingId: Long,
    val avitoItemId: String,
    val sellerCanonicalKey: String,
    val status: ReplyStatus,
    val usedText: String,
    val repliedAtMillis: Long
)

data class PreparedReply(
    val templateId: Long,
    val templateTitle: String,
    val renderedText: String,
    val sequentialIndex: Int
)

sealed interface RateLimitDecision {
    data class Allowed(
        val sentInLastHour: Int,
        val hourlyLimit: Int,
        val humanDelayMillis: Long
    ) : RateLimitDecision

    data class HourlyLimitExceeded(
        val sentInLastHour: Int,
        val hourlyLimit: Int,
        val nextAvailableAtMillis: Long
    ) : RateLimitDecision

    data class SellerCooldownActive(
        val sellerCanonicalKey: String,
        val lastStatus: ReplyStatus,
        val lastRepliedAtMillis: Long,
        val cooldownEndsAtMillis: Long
    ) : RateLimitDecision
}

enum class WebViewJsEventType {
    CHAT_BUTTON_CLICKED,
    ALREADY_IN_CHAT,
    TEXT_INSERTED,
    MESSAGE_SENT,
    AUTH_REQUIRED,
    SELECTOR_NOT_FOUND,
    SCRIPT_ERROR
}

data class WebViewJsEvent(
    val type: WebViewJsEventType,
    val detail: String = ""
)
