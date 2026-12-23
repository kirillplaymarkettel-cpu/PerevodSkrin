package com.avitohunter.app.domain.logic

import com.avitohunter.app.domain.model.RateLimitDecision
import com.avitohunter.app.domain.model.ReplyHistoryRecord
import com.avitohunter.app.domain.model.ReplyStatus
import java.util.Locale
import kotlin.random.Random

class ReplyRateLimiter(
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val random: Random = Random.Default
) {

    fun evaluate(
        sellerUrlOrCanonicalKey: String,
        recentHistory: List<ReplyHistoryRecord>,
        maxSentPerHour: Int
    ): RateLimitDecision {
        val now = clockMillis()
        val normalizedTargetKey = normalizeKey(sellerUrlOrCanonicalKey)

        if (normalizedTargetKey.isNotEmpty()) {
            val sellerCutoff = now - SELLER_COOLDOWN_MILLIS
            val latestToSameSeller = recentHistory
                .asSequence()
                .filter { record ->
                    record.status != ReplyStatus.NOT_REPLIED &&
                        record.repliedAtMillis > sellerCutoff &&
                        record.repliedAtMillis <= now &&
                        normalizeKey(record.sellerCanonicalKey) == normalizedTargetKey
                }
                .maxByOrNull { it.repliedAtMillis }

            if (latestToSameSeller != null) {
                return RateLimitDecision.SellerCooldownActive(
                    sellerCanonicalKey = normalizedTargetKey,
                    lastStatus = latestToSameSeller.status,
                    lastRepliedAtMillis = latestToSameSeller.repliedAtMillis,
                    cooldownEndsAtMillis = latestToSameSeller.repliedAtMillis + SELLER_COOLDOWN_MILLIS
                )
            }
        }

        val safeLimit = maxSentPerHour.coerceAtLeast(0)
        val hourCutoff = now - SLIDING_HOUR_MILLIS
        val sentInWindow = recentHistory
            .filter { record ->
                record.status == ReplyStatus.SENT &&
                    record.repliedAtMillis > hourCutoff &&
                    record.repliedAtMillis <= now
            }
            .sortedBy { it.repliedAtMillis }

        if (safeLimit == 0 || sentInWindow.size >= safeLimit) {
            val oldestRelevant = sentInWindow.firstOrNull()
            val nextAvailable = if (oldestRelevant != null) {
                oldestRelevant.repliedAtMillis + SLIDING_HOUR_MILLIS
            } else {
                now + SLIDING_HOUR_MILLIS
            }
            return RateLimitDecision.HourlyLimitExceeded(
                sentInLastHour = sentInWindow.size,
                hourlyLimit = safeLimit,
                nextAvailableAtMillis = nextAvailable
            )
        }

        return RateLimitDecision.Allowed(
            sentInLastHour = sentInWindow.size,
            hourlyLimit = safeLimit,
            humanDelayMillis = nextHumanDelayMillis()
        )
    }

    fun nextHumanDelayMillis(): Long =
        random.nextLong(MIN_HUMAN_DELAY_MILLIS, MAX_HUMAN_DELAY_MILLIS + 1L)

    private fun normalizeKey(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return SellerUrlNormalizer.normalize(trimmed)
            ?: trimmed.lowercase(Locale.ROOT)
    }

    companion object {
        const val SLIDING_HOUR_MILLIS: Long = 60L * 60L * 1000L
        const val SELLER_COOLDOWN_MILLIS: Long = 24L * 60L * 60L * 1000L
        const val MIN_HUMAN_DELAY_MILLIS: Long = 4_000L
        const val MAX_HUMAN_DELAY_MILLIS: Long = 11_000L
    }
}
