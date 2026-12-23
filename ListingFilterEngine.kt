package com.avitohunter.app.domain.logic

import com.avitohunter.app.domain.model.FilterConfig
import com.avitohunter.app.domain.model.FilterDecision
import com.avitohunter.app.domain.model.NumericRangeRule
import com.avitohunter.app.domain.model.ParsedListingDetails
import com.avitohunter.app.domain.model.ParsedListingSummary
import com.avitohunter.app.domain.model.RejectReason
import com.avitohunter.app.domain.model.WhiteWordsMatchMode
import java.time.YearMonth
import java.util.Locale

class ListingFilterEngine {

    /**
     * Определяет, требуется ли заходить внутрь страницы объявления для глубокой проверки
     * (белые слова по описанию, числовые диапазоны АКБ/пробега, фильтры профиля продавца).
     * Если ни один глубокий фильтр не задан — достаточно данных со страницы поиска (экономит 90% запросов).
     */
    fun requiresFullDetailsFetch(
        config: FilterConfig,
        taskNumericRules: List<NumericRangeRule>
    ): Boolean {
        return config.whiteWords.isNotEmpty() ||
            config.minSellerRating != null ||
            config.minSellerReviews > 0 ||
            !config.showSellersWithoutReviews ||
            config.minAccountAgeMonths > 0 ||
            config.maxActiveListings > 0 ||
            config.privateSellersOnly ||
            taskNumericRules.isNotEmpty()
    }

    fun preFilterSummary(
        summary: ParsedListingSummary,
        config: FilterConfig,
        seenItemIds: Set<String>,
        activeBlacklistedKeys: Set<String>,
        allowBlacklistedSoftPass: Boolean = false,
        taskMinPriceRub: Int? = null,
        taskMaxPriceRub: Int? = null,
        activeBlacklistedNamesLower: Set<String> = emptySet(),
        activeBlacklistedShopSignatures: Set<Pair<Double, Int>> = emptySet()
    ): FilterDecision {
        if (summary.avitoItemId in seenItemIds) {
            return FilterDecision.Rejected(RejectReason.DUPLICATE_ITEM, summary.avitoItemId)
        }

        if (summary.priceRub > 0) {
            if (taskMinPriceRub != null && summary.priceRub < taskMinPriceRub) {
                return FilterDecision.Rejected(RejectReason.PRICE_OUT_OF_RANGE, "< $taskMinPriceRub")
            }
            if (taskMaxPriceRub != null && summary.priceRub > taskMaxPriceRub) {
                return FilterDecision.Rejected(RejectReason.PRICE_OUT_OF_RANGE, "> $taskMaxPriceRub")
            }
        }

        val canonicalSellerKey = summary.sellerUrlHint?.let { SellerUrlNormalizer.normalize(it) }.orEmpty()
        val blMatchDetail = matchBlacklistDetail(
            canonicalKey = canonicalSellerKey,
            sellerName = summary.sellerNameHint,
            sellerRating = summary.sellerRatingHint,
            sellerReviewsCount = summary.sellerReviewsCountHint,
            activeBlacklistedKeys = activeBlacklistedKeys,
            activeBlacklistedNamesLower = activeBlacklistedNamesLower,
            activeBlacklistedShopSignatures = activeBlacklistedShopSignatures
        )
        val isBlacklisted = blMatchDetail != null
        if (isBlacklisted && config.blacklistMasterEnabled && !allowBlacklistedSoftPass) {
            return FilterDecision.Rejected(RejectReason.BLACKLISTED_SELLER, blMatchDetail)
        }

        val normalizedTitle = normalizeForSearch(summary.title)
        checkRequiredModelWords(normalizedTitle, config)?.let { return it }

        val combinedPreview = normalizeForSearch("${summary.title} ${summary.snippet}")
        checkStopWords(combinedPreview, config)?.let { return it }

        if (config.privateSellersOnly && summary.isCompanyHint == true) {
            return FilterDecision.Rejected(RejectReason.SELLER_IS_COMPANY)
        }

        return FilterDecision.Accepted(
            batteryPercent = null,
            matchedAttributeBadge = null,
            sellerCanonicalKey = canonicalSellerKey,
            isBlacklistedSeller = isBlacklisted
        )
    }

    fun evaluateFullListing(
        details: ParsedListingDetails,
        config: FilterConfig,
        seenItemIds: Set<String>,
        activeBlacklistedKeys: Set<String>,
        taskNumericRules: List<NumericRangeRule> = emptyList(),
        allowBlacklistedSoftPass: Boolean = false,
        now: YearMonth = YearMonth.now(),
        activeBlacklistedNamesLower: Set<String> = emptySet(),
        activeBlacklistedShopSignatures: Set<Pair<Double, Int>> = emptySet()
    ): FilterDecision {
        if (details.avitoItemId in seenItemIds) {
            return FilterDecision.Rejected(RejectReason.DUPLICATE_ITEM, details.avitoItemId)
        }

        val canonicalSellerKey = SellerUrlNormalizer.normalize(details.sellerUrl).orEmpty()
        val blMatchDetail = matchBlacklistDetail(
            canonicalKey = canonicalSellerKey,
            sellerName = details.sellerName,
            sellerRating = details.sellerRating,
            sellerReviewsCount = details.sellerReviewsCount,
            activeBlacklistedKeys = activeBlacklistedKeys,
            activeBlacklistedNamesLower = activeBlacklistedNamesLower,
            activeBlacklistedShopSignatures = activeBlacklistedShopSignatures
        )
        val isBlacklisted = blMatchDetail != null
        if (isBlacklisted && config.blacklistMasterEnabled && !allowBlacklistedSoftPass) {
            return FilterDecision.Rejected(RejectReason.BLACKLISTED_SELLER, blMatchDetail)
        }

        val normalizedTitle = normalizeForSearch(details.title)
        val combinedText = normalizeForSearch("${details.title}\n${details.description}")

        checkRequiredModelWords(normalizedTitle, config)?.let { return it }
        checkStopWords(combinedText, config)?.let { return it }
        checkWhiteWords(combinedText, config)?.let { return it }

        var detectedBattery: Int? = null
        val matchedBadges = mutableListOf<String>()
        val rawCombined = "${details.title}\n${details.description}"

        for (rule in taskNumericRules) {
            if (!rule.isEnabled || rule.keyword.isBlank()) continue
            val extracted = NumericAttributeParser.extractValue(rawCombined, rule.keyword)
            if (extracted == null) {
                if (!rule.showWhenMissing) {
                    return FilterDecision.Rejected(RejectReason.NUMERIC_RULE_MISSING, rule.keyword)
                }
            } else {
                if (!NumericAttributeParser.isValueWithinRule(extracted, rule)) {
                    return FilterDecision.Rejected(
                        RejectReason.NUMERIC_RULE_OUT_OF_RANGE,
                        "${rule.keyword}=$extracted"
                    )
                }
                val match = NumericRuleMatch(rule, extracted)
                matchedBadges.add(match.toDisplayBadge())
                if (NumericAttributeParser.isBatteryKeyword(rule.keyword)) {
                    detectedBattery = extracted
                }
            }
        }

        checkSellerProfile(details, config, now)?.let { return it }

        return FilterDecision.Accepted(
            batteryPercent = detectedBattery,
            matchedAttributeBadge = matchedBadges.takeIf { it.isNotEmpty() }?.joinToString(" • "),
            sellerCanonicalKey = canonicalSellerKey,
            isBlacklistedSeller = isBlacklisted
        )
    }

    private fun checkRequiredModelWords(
        normalizedTitle: String,
        config: FilterConfig
    ): FilterDecision.Rejected? {
        for (rawWord in config.requiredModelWords) {
            val needle = normalizeForSearch(rawWord)
            if (needle.isNotEmpty() && !normalizedTitle.contains(needle)) {
                return FilterDecision.Rejected(RejectReason.MISSING_REQUIRED_MODEL_WORD, rawWord)
            }
        }
        return null
    }

    private fun checkStopWords(
        combinedNormalizedText: String,
        config: FilterConfig
    ): FilterDecision.Rejected? {
        val activeStopWords = config.activeStopWords()
        for (rawStopWord in activeStopWords) {
            val needle = normalizeForSearch(rawStopWord)
            if (needle.isNotEmpty() && combinedNormalizedText.contains(needle)) {
                return FilterDecision.Rejected(RejectReason.STOP_WORD_MATCHED, rawStopWord)
            }
        }
        return null
    }

    private fun checkWhiteWords(
        combinedNormalizedText: String,
        config: FilterConfig
    ): FilterDecision.Rejected? {
        val activeWhiteWords = config.whiteWords
            .map { normalizeForSearch(it) }
            .filter { it.isNotEmpty() }

        if (activeWhiteWords.isEmpty()) return null

        val matched = when (config.whiteWordsMatchMode) {
            WhiteWordsMatchMode.ANY -> activeWhiteWords.any { combinedNormalizedText.contains(it) }
            WhiteWordsMatchMode.ALL -> activeWhiteWords.all { combinedNormalizedText.contains(it) }
        }

        return if (matched) {
            null
        } else {
            FilterDecision.Rejected(RejectReason.WHITE_WORDS_NOT_MATCHED)
        }
    }

    private fun checkSellerProfile(
        details: ParsedListingDetails,
        config: FilterConfig,
        now: YearMonth
    ): FilterDecision.Rejected? {
        if (config.privateSellersOnly && details.isCompanyOrShop) {
            return FilterDecision.Rejected(RejectReason.SELLER_IS_COMPANY)
        }

        val reviewsCount = details.sellerReviewsCount ?: 0
        val hasNoReviews = reviewsCount == 0 && details.sellerRating == null

        if (hasNoReviews) {
            if (!config.showSellersWithoutReviews) {
                return FilterDecision.Rejected(RejectReason.SELLER_NO_REVIEWS)
            }
        } else {
            if (config.minSellerReviews > 0 && reviewsCount < config.minSellerReviews) {
                return FilterDecision.Rejected(
                    RejectReason.SELLER_REVIEWS_TOO_FEW,
                    reviewsCount.toString()
                )
            }
            if (config.minSellerRating != null &&
                details.sellerRating != null &&
                details.sellerRating < config.minSellerRating
            ) {
                return FilterDecision.Rejected(
                    RejectReason.SELLER_RATING_TOO_LOW,
                    details.sellerRating.toString()
                )
            }
        }

        if (config.minAccountAgeMonths > 0) {
            val ageMonths = details.accountAgeMonths
                ?: AccountAgeParser.parseAgeMonths(details.accountSinceText, now)
            if (ageMonths != null && ageMonths < config.minAccountAgeMonths) {
                return FilterDecision.Rejected(
                    RejectReason.SELLER_ACCOUNT_TOO_NEW,
                    ageMonths.toString()
                )
            }
        }

        if (config.maxActiveListings > 0 &&
            details.activeListingsCount != null &&
            details.activeListingsCount > config.maxActiveListings
        ) {
            return FilterDecision.Rejected(
                RejectReason.SELLER_TOO_MANY_LISTINGS,
                details.activeListingsCount.toString()
            )
        }

        return null
    }

    private fun matchBlacklistDetail(
        canonicalKey: String,
        sellerName: String?,
        sellerRating: Double?,
        sellerReviewsCount: Int?,
        activeBlacklistedKeys: Set<String>,
        activeBlacklistedNamesLower: Set<String>,
        activeBlacklistedShopSignatures: Set<Pair<Double, Int>>
    ): String? {
        if (canonicalKey.isNotEmpty() && canonicalKey in activeBlacklistedKeys) {
            return canonicalKey
        }
        val lowerName = sellerName?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (lowerName.length >= 2 &&
            lowerName != "продавец" &&
            !lowerName.contains("avito.ru") &&
            !lowerName.contains("olx.") &&
            !lowerName.contains("ebay.") &&
            !lowerName.contains("youla.ru") &&
            lowerName in activeBlacklistedNamesLower
        ) {
            return "name:$lowerName"
        }
        if (sellerRating != null && (sellerReviewsCount ?: 0) >= 15) {
            val sig = sellerRating to sellerReviewsCount!!
            if (sig in activeBlacklistedShopSignatures) {
                return "shop:$sellerRating($sellerReviewsCount)"
            }
        }
        return null
    }

    companion object {
        fun normalizeForSearch(raw: String): String =
            raw.lowercase(Locale.ROOT)
                .replace('ё', 'е')
                .replace('\u00A0', ' ')
                .trim()
    }
}
