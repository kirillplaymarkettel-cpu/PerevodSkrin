package com.avitohunter.app.domain.logic

import java.util.Locale

object BatteryHealthParser {

    private const val FORBIDDEN_UNIT_SUFFIX =
        "(?!\\s*(?:гб|gb|тб|tb|мб|mb|мач|mah|вт|w\\b|в\\b|v\\b|руб|₽|тыс|р\\.|р\\b|к\\b|k\\b|час|ч\\b|дн|день|дня|дней|мес|год|лет|г\\.|раз|шт))"

    private const val OPTIONAL_MODIFIERS =
        "(?:(?:родн(?:ой|ая|ое)|оригинал(?:ьн(?:ый|ая))?|нов(?:ый|ая)|около|примерно|показывает|составляет|осталось|остаток|состояние|емкость|держит|health|capacity|is|at)\\s*){0,2}"

    private val EXPLICIT_BATTERY_BEFORE_REGEX = Regex(
        pattern = "(?:^|[^\\p{L}\\d])" +
            "(?:(?:состояние|емкость|остаток|здоровье)\\s+)?" +
            "(?:акб|аккум(?:улятор(?:а|е)?)?|батаре(?:я|и|йка|йки)|battery)" +
            "\\s*[:\\-–—=,]?\\s*" +
            OPTIONAL_MODIFIERS +
            "[:\\-–—=,~≈]?\\s*" +
            "(?<!\\d)(100|[1-9]\\d)(?!\\d)" +
            FORBIDDEN_UNIT_SUFFIX,
        option = RegexOption.IGNORE_CASE
    )

    private val CAPACITY_WITH_PERCENT_REGEX = Regex(
        pattern = "(?:^|[^\\p{L}\\d])" +
            "емкост[ьи]" +
            "\\s*[:\\-–—=,]?\\s*" +
            OPTIONAL_MODIFIERS +
            "[:\\-–—=,~≈]?\\s*" +
            "(?<!\\d)(100|[1-9]\\d)(?!\\d)" +
            "\\s*(?:%|проц(?:ент(?:а|ов)?)?)",
        option = RegexOption.IGNORE_CASE
    )

    private val PERCENT_BEFORE_BATTERY_REGEX = Regex(
        pattern = "(?<!\\d)(100|[1-9]\\d)(?!\\d)" +
            "\\s*(?:%|проц(?:ент(?:а|ов)?)?)" +
            "\\s*[-–—:,]?\\s*" +
            "(?:(?:состояние|емкость|остаток)\\s+)?" +
            "(?:акб|аккум(?:улятор(?:а)?)?|батаре(?:я|и|йка)|емкост[ьи]|battery)" +
            "(?=$|[^\\p{L}\\d])",
        option = RegexOption.IGNORE_CASE
    )

    private val WEAR_CONTEXT_REGEX = Regex(
        pattern = "(?:^|[^\\p{L}\\d])износ(?:а)?\\s*(?:акб|аккум(?:улятор(?:а)?)?|батаре(?:и|я))?\\s*[:\\-–—=]?\\s*(100|[1-9]\\d)",
        option = RegexOption.IGNORE_CASE
    )

    fun extractPercent(text: String): Int? {
        if (text.isBlank()) return null

        val normalized = normalizeText(text)
        val sanitized = WEAR_CONTEXT_REGEX.replace(normalized, " ")

        val match = EXPLICIT_BATTERY_BEFORE_REGEX.find(sanitized)
            ?: CAPACITY_WITH_PERCENT_REGEX.find(sanitized)
            ?: PERCENT_BEFORE_BATTERY_REGEX.find(sanitized)
            ?: return null

        val value = match.groupValues[1].toIntOrNull() ?: return null
        return value.takeIf { it in 10..100 }
    }

    private fun normalizeText(raw: String): String =
        raw.lowercase(Locale.ROOT)
            .replace('ё', 'е')
            .replace('\u00A0', ' ')
}
