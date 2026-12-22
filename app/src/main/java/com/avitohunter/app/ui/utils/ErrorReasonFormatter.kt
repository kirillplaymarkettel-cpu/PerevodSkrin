package com.avitohunter.app.ui.utils

import java.util.Locale

object ErrorReasonFormatter {

    fun format(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        if (trimmed.contains("(") && trimmed.contains(")")) return trimmed

        val lower = trimmed.lowercase(Locale.ROOT)
        val hint = when {
            lower.contains("429") -> "слишком частые запросы — автопауза"
            lower.contains("439") -> "антибот Авито — капча или автопауза"
            lower.contains("403") -> "блокировка доступа / IP"
            Regex("\b5\d{2}\b").containsMatchIn(lower) -> "временный сбой сервера Авито"
            lower.contains("timeout") || lower.contains("timed out") -> "сервер не ответил вовремя"
            lower.contains("unknownhost") || lower.contains("connect") || lower.contains("network") ->
                "нет сети или сбой DNS"
            lower.contains("captcha") || lower.contains("firewall") || lower.contains("blocked") ->
                "требуется ввод капчи"
            else -> null
        }
        return if (hint != null) "$trimmed ($hint)" else trimmed
    }
}
