package com.avitohunter.app.domain.logic

import com.avitohunter.app.domain.model.StopWordPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StopWordsManagerTest {

    @Test
    fun `merging preset appends to existing user words without overwriting or duplicating`() {
        val existing = listOf("МойФильтр", "Скупка", "  iCloud  ")

        val step1 = StopWordsManager.mergePreset(existing, StopWordPreset.RESELLERS_AND_SHOPS)
        val resellersSize = StopWordsManager.getPresetWords(StopWordPreset.RESELLERS_AND_SHOPS).size

        assertEquals(resellersSize - 1, step1.addedCount)
        assertEquals(1, step1.duplicateCount)
        assertEquals("МойФильтр", step1.merged.first())
        assertTrue(step1.merged.contains("Скупка"))

        val step2 = StopWordsManager.mergePreset(step1.merged, StopWordPreset.DEFECTS_AND_REPAIRS)
        val defectsSize = StopWordsManager.getPresetWords(StopWordPreset.DEFECTS_AND_REPAIRS).size

        assertEquals(defectsSize - 1, step2.addedCount)
        assertEquals(1, step2.duplicateCount)
        assertTrue(step2.merged.contains("МойФильтр"))
    }

    @Test
    fun `raw import parses newlines commas and semicolons and deduplicates case insensitively`() {
        val existing = listOf("обмен")
        val rawTxt = """
            Обмен, бартер;  защитное   стекло
            чехол
            ЧЕХОЛ
            
            аренда
        """.trimIndent()

        val result = StopWordsManager.mergeRawInput(existing, rawTxt)

        assertEquals(4, result.addedCount)
        assertEquals(2, result.duplicateCount)
        assertEquals(
            listOf("обмен", "бартер", "защитное стекло", "чехол", "аренда"),
            result.merged
        )
    }

    @Test
    fun `removing word works case insensitively`() {
        val words = listOf("Магазин", "Скупка", "Реф")
        val updated = StopWordsManager.removeWord(words, "скупка")

        assertEquals(listOf("Магазин", "Реф"), updated)
    }
}
