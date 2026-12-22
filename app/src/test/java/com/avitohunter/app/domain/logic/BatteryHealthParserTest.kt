package com.avitohunter.app.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryHealthParserTest {

    @Test
    fun `case 01 - extracts AKB with percent sign`() {
        assertEquals(87, BatteryHealthParser.extractPercent("Продам iPhone 15 Pro, АКБ 87%, полный комплект"))
    }

    @Test
    fun `case 02 - extracts akkumulyator with colon and no percent`() {
        assertEquals(91, BatteryHealthParser.extractPercent("Состояние отличное, аккумулятор: 91"))
    }

    @Test
    fun `case 03 - extracts batareya with spaced percent`() {
        assertEquals(85, BatteryHealthParser.extractPercent("Батарея 85 %, носился в чехле"))
    }

    @Test
    fun `case 04 - extracts emkost with percent and yo letter`() {
        assertEquals(89, BatteryHealthParser.extractPercent("Ёмкость 89%, без сколов"))
        assertEquals(89, BatteryHealthParser.extractPercent("емкость 89%"))
    }

    @Test
    fun `case 05 - extracts sostoyanie akb without percent`() {
        assertEquals(92, BatteryHealthParser.extractPercent("Состояние АКБ 92, Face ID работает"))
    }

    @Test
    fun `case 06 - extracts percent before akb keyword`() {
        assertEquals(88, BatteryHealthParser.extractPercent("Телефон в идеале, 88% акб"))
    }

    @Test
    fun `case 07 - extracts english battery keyword`() {
        assertEquals(90, BatteryHealthParser.extractPercent("iPhone 14 Pro 256GB, battery 90%"))
        assertEquals(94, BatteryHealthParser.extractPercent("Battery health: 94%"))
    }

    @Test
    fun `case 08 - extracts akb with intermediate modifier word`() {
        assertEquals(84, BatteryHealthParser.extractPercent("АКБ родной, 84%, не вскрывался"))
        assertEquals(100, BatteryHealthParser.extractPercent("Аккумулятор новый 100%"))
    }

    @Test
    fun `case 09 - ignores storage gigabytes and price numbers`() {
        assertNull(
            BatteryHealthParser.extractPercent(
                "iPhone 15 Pro 256 Гб, память 128/256, цена 85000 руб, срочно"
            )
        )
    }

    @Test
    fun `case 10 - ignores standalone emkost with gigabytes`() {
        assertNull(BatteryHealthParser.extractPercent("Ёмкость 64 Гб, цвет чёрный"))
        assertNull(BatteryHealthParser.extractPercent("Емкость 256, в комплекте коробка"))
    }

    @Test
    fun `case 11 - ignores battery mAh capacity and duration days`() {
        assertNull(BatteryHealthParser.extractPercent("Батарея 5000 мАч, зарядка 67 Вт"))
        assertNull(BatteryHealthParser.extractPercent("АКБ держит 2 дня спокойно, 18 часов экрана"))
    }

    @Test
    fun `case 12 - ignores unrelated discounts and 100 percent original claims`() {
        assertNull(BatteryHealthParser.extractPercent("100% оригинал! Скидка 15% при покупке сегодня"))
    }

    @Test
    fun `case 13 - ignores battery wear percentage so wear is not mistaken for health`() {
        assertNull(BatteryHealthParser.extractPercent("Износ АКБ 12%, работает отлично"))
    }

    @Test
    fun `case 14 - returns null when battery not mentioned or blank`() {
        assertNull(BatteryHealthParser.extractPercent(""))
        assertNull(BatteryHealthParser.extractPercent("Продам телефон в хорошем состоянии, торг уместен"))
    }
}
