package com.avitohunter.app.domain.logic

import com.avitohunter.app.domain.model.RateLimitDecision
import com.avitohunter.app.domain.model.ReplyHistoryRecord
import com.avitohunter.app.domain.model.ReplyStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ReplyRateLimiterTest {

    private val baseNow = 1_800_000_000_000L

    private fun record(
        id: Long,
        sellerKey: String,
        status: ReplyStatus,
        ageMinutes: Long
    ) = ReplyHistoryRecord(
        id = id,
        listingId = id,
        avitoItemId = "item_$id",
        sellerCanonicalKey = sellerKey,
        status = status,
        usedText = "Привет",
        repliedAtMillis = baseNow - ageMinutes * 60_000L
    )

    @Test
    fun `allows reply and produces human delay within 4 to 11 seconds when under limits`() {
        val limiter = ReplyRateLimiter(clockMillis = { baseNow }, random = Random(99))
        val history = listOf(
            record(1, "avito.ru/user/seller1", ReplyStatus.SENT, ageMinutes = 10),
            record(2, "avito.ru/user/seller2", ReplyStatus.SENT, ageMinutes = 30),
            record(3, "avito.ru/user/seller3", ReplyStatus.SENT, ageMinutes = 75)
        )

        val decision = limiter.evaluate(
            sellerUrlOrCanonicalKey = "https://www.avito.ru/user/newSeller/profile?src=item",
            recentHistory = history,
            maxSentPerHour = 5
        )

        assertTrue(decision is RateLimitDecision.Allowed)
        val allowed = decision as RateLimitDecision.Allowed
        assertEquals(2, allowed.sentInLastHour)
        assertEquals(5, allowed.hourlyLimit)
        assertTrue(allowed.humanDelayMillis in 4_000L..11_000L)
    }

    @Test
    fun `blocks when hourly sliding window limit is reached and calculates exact unlock time`() {
        val limiter = ReplyRateLimiter(clockMillis = { baseNow }, random = Random(1))
        val history = listOf(
            record(1, "avito.ru/user/s1", ReplyStatus.SENT, ageMinutes = 50),
            record(2, "avito.ru/user/s2", ReplyStatus.SENT, ageMinutes = 40),
            record(3, "avito.ru/user/s3", ReplyStatus.SENT, ageMinutes = 30),
            record(4, "avito.ru/user/s4", ReplyStatus.SENT, ageMinutes = 20),
            record(5, "avito.ru/user/s5", ReplyStatus.SENT, ageMinutes = 5)
        )

        val decision = limiter.evaluate(
            sellerUrlOrCanonicalKey = "avito.ru/user/fresh_seller",
            recentHistory = history,
            maxSentPerHour = 5
        )

        assertTrue(decision is RateLimitDecision.HourlyLimitExceeded)
        val exceeded = decision as RateLimitDecision.HourlyLimitExceeded
        assertEquals(5, exceeded.sentInLastHour)
        assertEquals(5, exceeded.hourlyLimit)
        assertEquals(baseNow + 10L * 60_000L, exceeded.nextAvailableAtMillis)
    }

    @Test
    fun `chat opened status does not consume hourly sent quota`() {
        val limiter = ReplyRateLimiter(clockMillis = { baseNow }, random = Random(1))
        val history = (1L..5L).map { idx ->
            record(idx, "avito.ru/user/s$idx", ReplyStatus.CHAT_OPENED, ageMinutes = idx * 5)
        }

        val decision = limiter.evaluate(
            sellerUrlOrCanonicalKey = "avito.ru/user/another_seller",
            recentHistory = history,
            maxSentPerHour = 5
        )

        assertTrue(decision is RateLimitDecision.Allowed)
        assertEquals(0, (decision as RateLimitDecision.Allowed).sentInLastHour)
    }

    @Test
    fun `blocks duplicate contact to same seller within 24 hours regardless of url format`() {
        val limiter = ReplyRateLimiter(clockMillis = { baseNow }, random = Random(1))
        val history = listOf(
            record(1, "avito.ru/user/abc777", ReplyStatus.SENT, ageMinutes = 60 * 12)
        )

        val decision = limiter.evaluate(
            sellerUrlOrCanonicalKey = "http://m.avito.ru/user/ABC777/profile/all?id=123",
            recentHistory = history,
            maxSentPerHour = 5
        )

        assertTrue(decision is RateLimitDecision.SellerCooldownActive)
        val cooldown = decision as RateLimitDecision.SellerCooldownActive
        assertEquals("avito.ru/user/abc777", cooldown.sellerCanonicalKey)
        assertEquals(ReplyStatus.SENT, cooldown.lastStatus)
        assertEquals(baseNow + 12L * 60L * 60_000L, cooldown.cooldownEndsAtMillis)
    }

    @Test
    fun `allows contacting same seller again once 24 hours have passed`() {
        val limiter = ReplyRateLimiter(clockMillis = { baseNow }, random = Random(1))
        val history = listOf(
            record(1, "avito.ru/user/abc777", ReplyStatus.SENT, ageMinutes = 60 * 24 + 1)
        )

        val decision = limiter.evaluate(
            sellerUrlOrCanonicalKey = "https://www.avito.ru/user/abc777/profile",
            recentHistory = history,
            maxSentPerHour = 5
        )

        assertTrue(decision is RateLimitDecision.Allowed)
    }
}
