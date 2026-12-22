package com.avitohunter.app.domain.logic

import com.avitohunter.app.domain.model.NumericRangeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NumericAttributeParserTest {

    @Test
    fun `extracts battery values across glued spaced hyphen colon and reverse formats`() {
        val samples = listOf(
            "Продам iPhone 15 Pro, АКБ85, идеал" to 85,
            "Продам iPhone 15 Pro, АКБ 86, чек" to 86,
            "АКБ-87%, родная батарея" to 87,
            "АКБ - 88%, не вскрывался" to 88,
            "АКБ: 89%" to 89,
            "90% АКБ, полный комплект" to 90
        )

        samples.forEach { (text, expected) ->
            assertEquals("Failed for: $text", expected, NumericAttributeParser.extractValue(text, "АКБ"))
        }
    }

    @Test
    fun `extracts arbitrary keywords like RAM PSU and year`() {
        assertEquals(32, NumericAttributeParser.extractValue("Игровой ПК, ОЗУ 32 ГБ, RTX 3060", "ОЗУ"))
        assertEquals(16, NumericAttributeParser.extractValue("Ноутбук ОЗУ-16, SSD 512", "ОЗУ"))
        assertEquals(750, NumericAttributeParser.extractValue("БП750 Вт Gold", "БП"))
        assertEquals(750, NumericAttributeParser.extractValue("Установлен 750 Вт БП, тихий", "БП"))
        assertEquals(2023, NumericAttributeParser.extractValue("Выпуск год: 2023, состояние отличное", "год"))
        assertNull(NumericAttributeParser.extractValue("Беспроводная мышка Logitech G502 X", "ОЗУ"))
    }

    @Test
    fun `checks min and max range boundaries accurately`() {
        val rule = NumericRangeRule(keyword = "АКБ", minValue = 80, maxValue = 90)
        assertFalse(NumericAttributeParser.isValueWithinRule(79, rule))
        assertTrue(NumericAttributeParser.isValueWithinRule(80, rule))
        assertTrue(NumericAttributeParser.isValueWithinRule(85, rule))
        assertTrue(NumericAttributeParser.isValueWithinRule(90, rule))
        assertFalse(NumericAttributeParser.isValueWithinRule(91, rule))
    }
}
