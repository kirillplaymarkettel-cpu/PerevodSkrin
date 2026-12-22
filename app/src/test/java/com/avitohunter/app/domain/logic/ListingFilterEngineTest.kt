package com.avitohunter.app.domain.logic

import com.avitohunter.app.domain.model.FilterConfig
import com.avitohunter.app.domain.model.FilterDecision
import com.avitohunter.app.domain.model.NumericRangeRule
import com.avitohunter.app.domain.model.ParsedListingDetails
import com.avitohunter.app.domain.model.RejectReason
import com.avitohunter.app.domain.model.WhiteWordsMatchMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.YearMonth

class ListingFilterEngineTest {

    private val engine = ListingFilterEngine()
    private val fixedNow = YearMonth.of(2026, 12)

    private fun sampleDetails(
        itemId: String = "3991234567",
        title: String = "iPhone 15 Pro 256 ГБ Титан",
        priceRub: Int = 78_000,
        description: String = "Личный телефон, чек и коробка. АКБ 89%, не вскрывался.",
        sellerUrl: String = "https://www.avito.ru/user/abc123def/profile?src=sharing",
        sellerRating: Double? = 4.9,
        sellerReviewsCount: Int? = 12,
        accountSinceText: String? = "На Авито с марта 2021",
        activeListingsCount: Int? = 3,
        isCompanyOrShop: Boolean = false
    ) = ParsedListingDetails(
        avitoItemId = itemId,
        title = title,
        priceRub = priceRub,
        listingUrl = "https://www.avito.ru/krasnodar/telefony/iphone_15_pro_$itemId",
        description = description,
        sellerName = "Алексей",
        sellerUrl = sellerUrl,
        sellerRating = sellerRating,
        sellerReviewsCount = sellerReviewsCount,
        accountSinceText = accountSinceText,
        activeListingsCount = activeListingsCount,
        isCompanyOrShop = isCompanyOrShop
    )

    @Test
    fun `accepts valid listing with per-task numeric rule and builds display badge`() {
        val config = FilterConfig(
            requiredModelWords = listOf("15 pro", "256"),
            stopWords = listOf("скупка", "ремонт", "копия"),
            whiteWords = listOf("коробка", "чек"),
            whiteWordsMatchMode = WhiteWordsMatchMode.ALL,
            minSellerRating = 4.5,
            minSellerReviews = 5,
            minAccountAgeMonths = 12,
            maxActiveListings = 10,
            privateSellersOnly = true
        )
        val rules = listOf(NumericRangeRule(keyword = "АКБ", minValue = 85, maxValue = 95))

        val decision = engine.evaluateFullListing(
            details = sampleDetails(),
            config = config,
            seenItemIds = emptySet(),
            activeBlacklistedKeys = emptySet(),
            taskNumericRules = rules,
            now = fixedNow
        )

        assertTrue(decision is FilterDecision.Accepted)
        val accepted = decision as FilterDecision.Accepted
        assertEquals(89, accepted.batteryPercent)
        assertEquals("АКБ 89%", accepted.matchedAttributeBadge)
        assertEquals("avito.ru/user/abc123def", accepted.sellerCanonicalKey)
    }

    @Test
    fun `respects master toggle and individual paused stop-words`() {
        val details = sampleDetails(description = "Отличный телефон, возможен обмен")
        val pausedConfig = FilterConfig(
            stopWords = listOf("обмен", "скупка"),
            pausedStopWords = setOf("обмен"),
            stopWordsMasterEnabled = true
        )
        assertTrue(
            engine.evaluateFullListing(details, pausedConfig, emptySet(), emptySet(), now = fixedNow)
                is FilterDecision.Accepted
        )

        val masterOffConfig = FilterConfig(
            stopWords = listOf("обмен"),
            stopWordsMasterEnabled = false
        )
        assertTrue(
            engine.evaluateFullListing(details, masterOffConfig, emptySet(), emptySet(), now = fixedNow)
                is FilterDecision.Accepted
        )
    }

    @Test
    fun `blacklist blocks when active and soft-passes when disabled or show-blacklisted enabled`() {
        val details = sampleDetails(sellerUrl = "http://m.avito.ru/user/ABC123DEF/profile")
        val bl = setOf("avito.ru/user/abc123def")

        val rejected = engine.evaluateFullListing(
            details = details,
            config = FilterConfig(blacklistMasterEnabled = true),
            seenItemIds = emptySet(),
            activeBlacklistedKeys = bl,
            allowBlacklistedSoftPass = false,
            now = fixedNow
        )
        assertEquals(RejectReason.BLACKLISTED_SELLER, (rejected as FilterDecision.Rejected).reason)

        val softPassed = engine.evaluateFullListing(
            details = details,
            config = FilterConfig(blacklistMasterEnabled = true),
            seenItemIds = emptySet(),
            activeBlacklistedKeys = bl,
            allowBlacklistedSoftPass = true,
            now = fixedNow
        )
        assertTrue(softPassed is FilterDecision.Accepted)
        assertTrue((softPassed as FilterDecision.Accepted).isBlacklistedSeller)
    }

    @Test
    fun `rejects out of range numeric rule and respects showWhenMissing`() {
        val ruleStrict = listOf(
            NumericRangeRule(keyword = "ОЗУ", minValue = 16, maxValue = 32, showWhenMissing = false)
        )
        val pc8gb = sampleDetails(title = "ПК игровой", description = "ОЗУ 8 ГБ, SSD 512")
        val pcNoRam = sampleDetails(title = "ПК игровой", description = "Хороший компьютер")

        val outOfRange = engine.evaluateFullListing(
            details = pc8gb,
            config = FilterConfig(),
            seenItemIds = emptySet(),
            activeBlacklistedKeys = emptySet(),
            taskNumericRules = ruleStrict,
            now = fixedNow
        )
        assertEquals(RejectReason.NUMERIC_RULE_OUT_OF_RANGE, (outOfRange as FilterDecision.Rejected).reason)

        val missing = engine.evaluateFullListing(
            details = pcNoRam,
            config = FilterConfig(),
            seenItemIds = emptySet(),
            activeBlacklistedKeys = emptySet(),
            taskNumericRules = ruleStrict,
            now = fixedNow
        )
        assertEquals(RejectReason.NUMERIC_RULE_MISSING, (missing as FilterDecision.Rejected).reason)
    }

    @Test
    fun `requiresFullDetailsFetch is false when no deep filters are configured`() {
        val lightConfig = FilterConfig(
            stopWords = listOf("разбит"),
            requiredModelWords = listOf("iphone")
        )
        assertEquals(false, engine.requiresFullDetailsFetch(lightConfig, emptyList()))

        val ratingConfig = lightConfig.copy(minSellerRating = 4.5)
        assertEquals(true, engine.requiresFullDetailsFetch(ratingConfig, emptyList()))

        val withNumericRule = listOf(NumericRangeRule(keyword = "АКБ", minValue = 85))
        assertEquals(true, engine.requiresFullDetailsFetch(lightConfig, withNumericRule))
    }
}
