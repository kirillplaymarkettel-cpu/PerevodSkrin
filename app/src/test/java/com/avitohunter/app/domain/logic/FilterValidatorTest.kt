package com.avitohunter.app.domain.logic

import com.avitohunter.app.domain.model.AppSettings
import com.avitohunter.app.domain.model.FilterConfig
import com.avitohunter.app.domain.model.NumericRangeRule
import com.avitohunter.app.domain.model.ProxyType
import com.avitohunter.app.domain.model.ValidationError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterValidatorTest {

    @Test
    fun `validates and normalizes avito search urls`() {
        val normalized = FilterValidator.normalizeAndValidateSearchUrl(
            "m.avito.ru/krasnodar/telefony?q=iphone+15+pro&s=104"
        )
        assertEquals("https://m.avito.ru/krasnodar/telefony?q=iphone+15+pro&s=104", normalized)

        assertNotNull(
            FilterValidator.normalizeAndValidateSearchUrl("https://www.avito.ru/all?q=iphone")
        )
        assertNull(FilterValidator.normalizeAndValidateSearchUrl("https://www.avito.ru"))
        assertEquals("https://www.olx.ua/elektronika/telefony/", FilterValidator.normalizeAndValidateSearchUrl("https://www.olx.ua/elektronika/telefony/"))
        assertEquals("https://www.ebay.com/sch/i.html?_nkw=iphone", FilterValidator.normalizeAndValidateSearchUrl("ebay.com/sch/i.html?_nkw=iphone"))
        assertEquals("https://www.google.com/search?q=iphone+15", FilterValidator.resolveBrowserAddressInput("iphone 15"))
        assertNull(FilterValidator.normalizeAndValidateSearchUrl("ftp://avito.ru/moskva"))
    }

    @Test
    fun `validates per-task numeric range rules`() {
        val badRule = NumericRangeRule(keyword = "АКБ", minValue = 95, maxValue = 80)
        val res = FilterValidator.validateSearchTask(
            name = "iPhone",
            url = "https://www.avito.ru/krasnodar/telefony?q=iphone",
            numericRules = listOf(badRule)
        )
        assertFalse(res.isValid)
        assertTrue(ValidationError.NUMERIC_RULE_RANGE_INVALID in res.errors)

        val goodRule = NumericRangeRule(keyword = "АКБ", minValue = 80, maxValue = 95)
        assertTrue(
            FilterValidator.validateSearchTask(
                name = "iPhone",
                url = "https://www.avito.ru/krasnodar/telefony?q=iphone",
                numericRules = listOf(goodRule)
            ).isValid
        )
    }

    @Test
    fun `detects invalid seller filter values`() {
        val invalidConfig = FilterConfig(
            minSellerRating = 5.5,
            minSellerReviews = -1,
            minAccountAgeMonths = -2,
            maxActiveListings = -5
        )

        val result = FilterValidator.validateFilters(invalidConfig)

        assertFalse(result.isValid)
        assertTrue(ValidationError.RATING_OUT_OF_RANGE in result.errors)
        assertTrue(ValidationError.REVIEWS_NEGATIVE in result.errors)
        assertTrue(ValidationError.ACCOUNT_AGE_NEGATIVE in result.errors)
        assertTrue(ValidationError.MAX_LISTINGS_NEGATIVE in result.errors)
    }

    @Test
    fun `validates anti-ban intervals and proxy settings`() {
        val invalidSettings = AppSettings(
            checkIntervalMinSec = 5,
            checkIntervalMaxSec = 4,
            maxAutoMessagesPerHour = 0,
            proxyType = ProxyType.SOCKS5,
            proxyHost = "",
            proxyPort = 70_000
        )

        val result = FilterValidator.validateSettings(invalidSettings)
        assertFalse(result.isValid)
        assertTrue(ValidationError.INTERVAL_TOO_SMALL in result.errors)
        assertTrue(ValidationError.INTERVAL_RANGE_INVALID in result.errors)
        assertTrue(ValidationError.MAX_MESSAGES_INVALID in result.errors)
        assertTrue(ValidationError.PROXY_HOST_REQUIRED in result.errors)
        assertTrue(ValidationError.PROXY_PORT_INVALID in result.errors)
    }

    @Test
    fun `ensureAvitoSortByDate appends s=104 when missing and preserves existing sort`() {
        assertEquals(
            "https://www.avito.ru/krasnodar/telefony?s=104",
            FilterValidator.ensureAvitoSortByDate("https://www.avito.ru/krasnodar/telefony")
        )
        assertEquals(
            "https://m.avito.ru/krasnodar/telefony?q=iphone&s=104",
            FilterValidator.ensureAvitoSortByDate("https://m.avito.ru/krasnodar/telefony?q=iphone")
        )
        assertEquals(
            "https://www.avito.ru/krasnodar/telefony?s=1",
            FilterValidator.ensureAvitoSortByDate("https://www.avito.ru/krasnodar/telefony?s=1")
        )
        assertEquals(
            "https://www.olx.ua/elektronika/",
            FilterValidator.ensureAvitoSortByDate("https://www.olx.ua/elektronika/")
        )
    }
}
