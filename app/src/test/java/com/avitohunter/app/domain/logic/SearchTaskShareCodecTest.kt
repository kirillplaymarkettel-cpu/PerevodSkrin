package com.avitohunter.app.domain.logic

import com.avitohunter.app.domain.model.NumericRangeRule
import com.avitohunter.app.domain.model.SearchTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SearchTaskShareCodecTest {

    @Test
    fun `round-trip encodes and decodes search task with target price and numeric rules`() {
        val task = SearchTask(
            name = "iPhone 15 Pro",
            url = "https://www.avito.ru/krasnodar/telefony?q=iphone+15+pro",
            targetPriceRub = 75_000,
            numericRules = listOf(NumericRangeRule(keyword = "АКБ", minValue = 85, maxValue = 100))
        )

        val sharedText = SearchTaskShareCodec.encodeToShareText(task)
        val decoded = SearchTaskShareCodec.decodeFromText(sharedText)

        assertNotNull(decoded)
        assertEquals("iPhone 15 Pro", decoded!!.name)
        assertEquals("https://www.avito.ru/krasnodar/telefony?q=iphone+15+pro", decoded.url)
        assertEquals(75_000, decoded.targetPriceRub)
        assertEquals(1, decoded.numericRules.size)
        assertEquals("АКБ", decoded.numericRules.first().keyword)
        assertEquals(85, decoded.numericRules.first().minValue)
    }

    @Test
    fun `falls back to plain url and rejects garbage text`() {
        val plain = SearchTaskShareCodec.decodeFromText("https://www.olx.ua/elektronika/telefony/")
        assertNotNull(plain)
        assertEquals("https://www.olx.ua/elektronika/telefony/", plain!!.url)

        assertNull(SearchTaskShareCodec.decodeFromText("просто какой-то текст без ссылки"))
    }
}
