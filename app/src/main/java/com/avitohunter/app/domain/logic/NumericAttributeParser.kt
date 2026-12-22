package com.avitohunter.app.domain.logic

import com.avitohunter.app.domain.model.NumericRangeRule
import java.util.Locale

data class NumericRuleMatch(
    val rule: NumericRangeRule,
    val extractedValue: Int
) {
    fun toDisplayBadge(): String {
        val lower = rule.keyword.trim().lowercase(Locale.ROOT).replace('ё', 'е')
        val suffix = if (NumericAttributeParser.isBatteryKeyword(lower)) "%" else ""
        return "${rule.keyword.trim()} $extractedValue$suffix"
    }
}

object NumericAttributeParser {

    private val BATTERY_KEYWORDS = setOf(
        "акб", "батарея", "батарейка", "аккумулятор", "аккум", "емкость", "battery"
    )

    fun isBatteryKeyword(normalizedKeyword: String): Boolean =
        normalizedKeyword.trim().lowercase(Locale.ROOT).replace('ё', 'е') in BATTERY_KEYWORDS

    fun extractValue(text: String, keyword: String): Int? {
        if (text.isBlank() || keyword.isBlank()) return null

        val normalizedKeyword = keyword.trim().lowercase(Locale.ROOT).replace('ё', 'е')

        if (isBatteryKeyword(normalizedKeyword)) {
            BatteryHealthParser.extractPercent(text)?.let { return it }
            val gluedBatteryRegex = Regex(
                pattern = "(?:^|[^\\p{L}\\d])(?:акб|батаре(?:я|и)|аккум(?:улятор)?|battery)(100|[1-9]\\d)(?!\\d)(?!\\s*(?:гб|gb|мач|mah|вт|руб|₽))",
                option = RegexOption.IGNORE_CASE
            )
            val normalized = normalize(text)
            gluedBatteryRegex.find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { value ->
                if (value in 10..100) return value
            }
            return null
        }

        val normalizedText = normalize(text)
        val escaped = Regex.escape(normalizedKeyword)

        val forwardRegex = Regex(
            pattern = "(?:^|[^\\p{L}\\d])$escaped\\s*(?:[:\\-–—=,~≈]\\s*)?(?:(?:на|от|до|около|примерно)\\s+)?(\\d{1,6})(?!\\d)",
            option = RegexOption.IGNORE_CASE
        )
        forwardRegex.find(normalizedText)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }

        val reverseRegex = Regex(
            pattern = "(?<!\\d)(\\d{1,6})(?!\\d)\\s*(?:%|гб|gb|тб|tb|вт|w|квт|kw|мгц|mhz|ггц|ghz|мм|см|л)?\\s*(?:[-–—:,]\\s*)?$escaped(?=$|[^\\p{L}\\d])",
            option = RegexOption.IGNORE_CASE
        )
        reverseRegex.find(normalizedText)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }

        return null
    }

    fun isValueWithinRule(value: Int, rule: NumericRangeRule): Boolean {
        if (rule.minValue != null && value < rule.minValue) return false
        if (rule.maxValue != null && value > rule.maxValue) return false
        return true
    }

    private fun normalize(raw: String): String =
        raw.lowercase(Locale.ROOT)
            .replace('ё', 'е')
            .replace('\u00A0', ' ')
}
