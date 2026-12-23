package com.avitohunter.app.domain.logic

import com.avitohunter.app.domain.model.StopWordPreset
import com.avitohunter.app.domain.model.StopWordsMergeResult
import java.util.Locale

object StopWordsManager {

    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val RAW_SPLIT_REGEX = Regex("[\\r\\n,;]+")

    private val PRESET_MAP: Map<StopWordPreset, List<String>> = mapOf(
        StopWordPreset.RESELLERS_AND_SHOPS to listOf(
            "скупка",
            "магазин",
            "гарантия магазина",
            "рассрочка",
            "кредит",
            "в наличии",
            "трейд-ин",
            "trade-in",
            "оптом",
            "выкуп",
            "салон",
            "шоурум",
            "ассортимент",
            "поступление",
            "витринный",
            "уценка"
        ),
        StopWordPreset.DEFECTS_AND_REPAIRS to listOf(
            "разбит",
            "битый",
            "на запчасти",
            "ремонт",
            "вскрывался",
            "менялся",
            "не работает",
            "трещина",
            "скол",
            "пятно",
            "полоса",
            "заблокирован",
            "icloud",
            "mdm",
            "r-sim",
            "восстановленный",
            "реф",
            "копия",
            "реплика",
            "подделка"
        ),
        StopWordPreset.EXCHANGE_AND_ACCESSORIES to listOf(
            "обмен",
            "бартер",
            "аренда",
            "чехол",
            "коробка от",
            "защитное стекло"
        )
    )

    fun getPresetWords(preset: StopWordPreset): List<String> =
        PRESET_MAP[preset].orEmpty()

    fun normalizeWord(raw: String): String =
        raw.trim().replace(MULTI_SPACE_REGEX, " ")

    fun parseRawWords(rawInput: String): List<String> {
        if (rawInput.isBlank()) return emptyList()
        return rawInput
            .split(RAW_SPLIT_REGEX)
            .map { normalizeWord(it) }
            .filter { it.isNotEmpty() }
    }

    fun mergeStopWords(
        existing: List<String>,
        incoming: List<String>
    ): StopWordsMergeResult {
        val result = mutableListOf<String>()
        val seenKeys = LinkedHashSet<String>()

        existing.forEach { rawWord ->
            val cleaned = normalizeWord(rawWord)
            if (cleaned.isNotEmpty()) {
                val key = cleaned.lowercase(Locale.ROOT)
                if (seenKeys.add(key)) {
                    result.add(cleaned)
                }
            }
        }

        var addedCount = 0
        var duplicateCount = 0

        incoming.forEach { rawWord ->
            val cleaned = normalizeWord(rawWord)
            if (cleaned.isEmpty()) return@forEach

            val key = cleaned.lowercase(Locale.ROOT)
            if (seenKeys.add(key)) {
                result.add(cleaned)
                addedCount++
            } else {
                duplicateCount++
            }
        }

        return StopWordsMergeResult(
            merged = result,
            addedCount = addedCount,
            duplicateCount = duplicateCount
        )
    }

    fun mergePreset(
        existing: List<String>,
        preset: StopWordPreset
    ): StopWordsMergeResult = mergeStopWords(existing, getPresetWords(preset))

    fun mergeRawInput(
        existing: List<String>,
        rawInput: String
    ): StopWordsMergeResult = mergeStopWords(existing, parseRawWords(rawInput))

    fun removeWord(existing: List<String>, targetWord: String): List<String> {
        val targetKey = normalizeWord(targetWord).lowercase(Locale.ROOT)
        return existing.filterNot { normalizeWord(it).lowercase(Locale.ROOT) == targetKey }
    }

    fun formatForExport(words: List<String>): String =
        words.joinToString(separator = "\n")
}
