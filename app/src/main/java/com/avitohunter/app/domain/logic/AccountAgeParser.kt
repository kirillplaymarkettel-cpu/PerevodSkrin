package com.avitohunter.app.domain.logic

import java.time.YearMonth
import java.util.Locale

object AccountAgeParser {

    private val MONTH_MAP: Map<String, Int> = mapOf(
        "январ" to 1,
        "феврал" to 2,
        "март" to 3,
        "апрел" to 4,
        "ма" to 5,
        "июн" to 6,
        "июл" to 7,
        "август" to 8,
        "сентябр" to 9,
        "октябр" to 10,
        "ноябр" to 11,
        "декабр" to 12
    )

    private val MONTH_AND_YEAR_REGEX = Regex(
        pattern = "(январ[ья]|феврал[ья]|март[а]?|апрел[ья]|ма[йя]|июн[ья]|июл[ья]|август[а]?|сентябр[ья]|октябр[ья]|ноябр[ья]|декабр[ья])\\s+(20\\d{2})",
        option = RegexOption.IGNORE_CASE
    )

    private val YEAR_ONLY_REGEX = Regex(
        pattern = "(?:с\\s+)?(20\\d{2})(?:\\s*г(?:ода|\\.)?)?",
        option = RegexOption.IGNORE_CASE
    )

    fun parseAgeMonths(
        rawText: String?,
        now: YearMonth = YearMonth.now()
    ): Int? {
        if (rawText.isNullOrBlank()) return null

        val normalized = rawText.lowercase(Locale.ROOT).replace('ё', 'е')

        val monthYearMatch = MONTH_AND_YEAR_REGEX.find(normalized)
        if (monthYearMatch != null) {
            val monthWord = monthYearMatch.groupValues[1]
            val year = monthYearMatch.groupValues[2].toIntOrNull() ?: return null
            val month = resolveMonth(monthWord) ?: return null
            return calculateMonthsDiff(YearMonth.of(year, month), now)
        }

        val yearMatch = YEAR_ONLY_REGEX.find(normalized)
        if (yearMatch != null) {
            val year = yearMatch.groupValues[1].toIntOrNull() ?: return null
            if (year !in 2007..now.year) return null
            return calculateMonthsDiff(YearMonth.of(year, 1), now)
        }

        return null
    }

    private fun resolveMonth(monthWord: String): Int? {
        if (monthWord == "май" || monthWord == "мая") return 5
        return MONTH_MAP.entries.firstOrNull { (stem, _) ->
            stem != "ма" && monthWord.startsWith(stem)
        }?.value
    }

    private fun calculateMonthsDiff(start: YearMonth, now: YearMonth): Int {
        val diff = (now.year - start.year) * 12 + (now.monthValue - start.monthValue)
        return diff.coerceAtLeast(0)
    }
}
