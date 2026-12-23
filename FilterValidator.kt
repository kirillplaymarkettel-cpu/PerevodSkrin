package com.avitohunter.app.domain.logic

import com.avitohunter.app.domain.model.AppSettings
import com.avitohunter.app.domain.model.FilterConfig
import com.avitohunter.app.domain.model.NumericRangeRule
import com.avitohunter.app.domain.model.ProxyType
import com.avitohunter.app.domain.model.ValidationError
import com.avitohunter.app.domain.model.ValidationResult
import java.util.Locale

object FilterValidator {

    const val MIN_CHECK_INTERVAL_SEC = 10
    const val MIN_MESSAGES_PER_HOUR = 1
    const val MAX_MESSAGES_PER_HOUR = 60

    private val VALID_HOST_REGEX = Regex("^[a-z0-9.-]+\\.[a-z]{2,}$")

    /**
     * Нормализует и проверяет любую корректную http/https ссылку для мониторинга
     * (Avito, OLX, eBay, Юла, Авто.ру и любые другие сайты объявлений).
     */
    fun normalizeAndValidateSearchUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.any { it == '\n' || it == '\r' || it == '\t' || it == ' ' }) return null

        val scheme: String
        val withoutScheme: String
        when {
            trimmed.startsWith("https://", ignoreCase = true) -> {
                scheme = "https"
                withoutScheme = trimmed.substring(8)
            }
            trimmed.startsWith("http://", ignoreCase = true) -> {
                scheme = "http"
                withoutScheme = trimmed.substring(7)
            }
            trimmed.contains("://") -> return null
            else -> {
                scheme = "https"
                withoutScheme = trimmed
            }
        }

        val hostEndIndex = withoutScheme.indexOfAny(charArrayOf('/', '?', '#'))
        val rawHostWithPort = if (hostEndIndex == -1) {
            withoutScheme
        } else {
            withoutScheme.substring(0, hostEndIndex)
        }.lowercase(Locale.ROOT)

        val rawHost = rawHostWithPort.substringBefore(':')
        if (rawHost.isEmpty() || !VALID_HOST_REGEX.matches(rawHost)) return null

        val remainder = if (hostEndIndex == -1) "" else withoutScheme.substring(hostEndIndex)
        val pathPart = remainder.substringBefore('?').substringBefore('#').trim('/')
        val queryPart = remainder.substringAfter('?', "").substringBefore('#').trim()

        // Для чистого домена avito.ru без пути/параметров просим выбрать раздел поиска
        val isAvitoRoot = (rawHost == "avito.ru" || rawHost.endsWith(".avito.ru")) &&
            pathPart.isEmpty() && queryPart.isEmpty()
        if (isAvitoRoot) return null

        return "$scheme://$rawHostWithPort$remainder"
    }

    /**
     * Преобразует ввод в адресной строке встроенного браузера в готовый URL
     * (если введён не домен, а фраза — открывает поиск Google).
     */
    fun resolveBrowserAddressInput(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return "https://www.google.com/"

        if (trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true)
        ) {
            return trimmed
        }

        val hasNoSpaces = !trimmed.any { it.isWhitespace() }
        val hostCandidate = trimmed.substringBefore('/').substringBefore('?').lowercase(Locale.ROOT)
        if (hasNoSpaces && VALID_HOST_REGEX.matches(hostCandidate)) {
            return "https://$trimmed"
        }

        val encodedQuery = java.net.URLEncoder.encode(trimmed, "UTF-8")
        return "https://www.google.com/search?q=$encodedQuery"
    }

    /**
     * Для ссылок Авито автоматически добавляет сортировку «По дате» (s=104),
     * если параметр сортировки s= ещё не задан в URL.
     */
    fun ensureAvitoSortByDate(url: String): String {
        if (!isAvitoHost(url)) return url
        val baseAndQuery = url.substringBefore('#')
        val fragment = if ('#' in url) "#" + url.substringAfter('#') else ""
        val query = baseAndQuery.substringAfter('?', "")
        val hasSortParam = query.split('&').any { param ->
            param.substringBefore('=').equals("s", ignoreCase = true)
        }
        if (hasSortParam) return url
        val separator = if ('?' in baseAndQuery) {
            if (baseAndQuery.endsWith("?") || baseAndQuery.endsWith("&")) "" else "&"
        } else {
            "?"
        }
        return "$baseAndQuery${separator}s=104$fragment"
    }

    fun isAvitoHost(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        val withoutScheme = lower.removePrefix("https://").removePrefix("http://")
        val host = withoutScheme.substringBefore('/').substringBefore('?').substringBefore(':')
        return host == "avito.ru" || host.endsWith(".avito.ru")
    }

    fun validateNumericRule(rule: NumericRangeRule): Boolean {
        if (rule.keyword.isBlank()) return false
        if (rule.minValue == null && rule.maxValue == null) return false
        if (rule.minValue != null && rule.minValue < 0) return false
        if (rule.maxValue != null && rule.maxValue < 0) return false
        if (rule.minValue != null && rule.maxValue != null && rule.minValue > rule.maxValue) {
            return false
        }
        return true
    }

    fun validateSearchTask(
        name: String,
        url: String,
        numericRules: List<NumericRangeRule> = emptyList()
    ): ValidationResult {
        val errors = LinkedHashSet<ValidationError>()
        if (name.isBlank()) {
            errors.add(ValidationError.SEARCH_NAME_BLANK)
        }
        if (url.isBlank()) {
            errors.add(ValidationError.SEARCH_URL_BLANK)
        } else if (normalizeAndValidateSearchUrl(url) == null) {
            errors.add(ValidationError.SEARCH_URL_INVALID_AVITO)
        }
        if (numericRules.any { !validateNumericRule(it) }) {
            errors.add(ValidationError.NUMERIC_RULE_RANGE_INVALID)
        }
        return ValidationResult(errors)
    }

    fun validateFilters(config: FilterConfig): ValidationResult {
        val errors = LinkedHashSet<ValidationError>()

        if (config.minSellerRating != null &&
            (config.minSellerRating < 1.0 || config.minSellerRating > 5.0)
        ) {
            errors.add(ValidationError.RATING_OUT_OF_RANGE)
        }
        if (config.minSellerReviews < 0) {
            errors.add(ValidationError.REVIEWS_NEGATIVE)
        }
        if (config.minAccountAgeMonths < 0) {
            errors.add(ValidationError.ACCOUNT_AGE_NEGATIVE)
        }
        if (config.maxActiveListings < 0) {
            errors.add(ValidationError.MAX_LISTINGS_NEGATIVE)
        }

        return ValidationResult(errors)
    }

    fun validateSettings(settings: AppSettings): ValidationResult {
        val errors = LinkedHashSet<ValidationError>()

        if (settings.checkIntervalMinSec < MIN_CHECK_INTERVAL_SEC ||
            settings.checkIntervalMaxSec < MIN_CHECK_INTERVAL_SEC
        ) {
            errors.add(ValidationError.INTERVAL_TOO_SMALL)
        }
        if (settings.checkIntervalMinSec > settings.checkIntervalMaxSec) {
            errors.add(ValidationError.INTERVAL_RANGE_INVALID)
        }
        if (settings.maxAutoMessagesPerHour !in MIN_MESSAGES_PER_HOUR..MAX_MESSAGES_PER_HOUR) {
            errors.add(ValidationError.MAX_MESSAGES_INVALID)
        }

        if (settings.proxyType != ProxyType.NONE) {
            if (settings.proxyHost.isBlank()) {
                errors.add(ValidationError.PROXY_HOST_REQUIRED)
            }
            val port = settings.proxyPort
            if (port == null || port !in 1..65535) {
                errors.add(ValidationError.PROXY_PORT_INVALID)
            }
        }

        return ValidationResult(errors)
    }

    fun parseCommaSeparatedWords(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<String>()
        raw.split(',', '\n', '\r')
            .map { StopWordsManager.normalizeWord(it) }
            .filter { it.isNotEmpty() }
            .forEach { word ->
                if (seen.add(word.lowercase(Locale.ROOT))) {
                    result.add(word)
                }
            }
        return result
    }
}
