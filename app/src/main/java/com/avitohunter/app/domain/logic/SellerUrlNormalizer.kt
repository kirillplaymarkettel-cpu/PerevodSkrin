package com.avitohunter.app.domain.logic

import com.avitohunter.app.domain.model.BlacklistBatchItem
import com.avitohunter.app.domain.model.BlacklistImportResult
import java.util.Locale

object SellerUrlNormalizer {

    private val AVITO_HOSTS = setOf(
        "avito.ru",
        "www.avito.ru",
        "m.avito.ru",
        "mobile.avito.ru"
    )

    private val AVITO_PROFILE_PREFIXES = setOf(
        "user",
        "brands",
        "shops"
    )

    private val RESERVED_SECOND_SEGMENTS = setOf(
        "profile",
        "all",
        "items",
        "active",
        "closed"
    )

    private val VALID_ID_REGEX = Regex("^[a-zA-Z0-9._-]+$")
    private val VALID_GENERIC_HOST_REGEX = Regex("^[a-z0-9.-]+\\.[a-z]{2,}$")
    private val GENERIC_PROFILE_MARKERS = setOf(
        "user", "users", "usr", "seller", "sellers", "shop", "shops", "store", "stores",
        "str", "brands", "profile", "list", "member", "u"
    )

    /**
     * Нормализует ссылку на профиль продавца:
     * - Для avito.ru: строго avito.ru/(user|brands|shops)/<id>
     * - Для сторонних площадок (OLX, eBay, Юла и др.): <clean_host>/<profile_path>
     */
    fun normalize(rawInput: String): String? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return null

        val withoutScheme = when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed.substring(8)
            trimmed.startsWith("http://", ignoreCase = true) -> trimmed.substring(7)
            trimmed.contains("://") -> return null
            else -> trimmed
        }

        val withoutFragment = withoutScheme.substringBefore('#')
        val withoutQuery = withoutFragment.substringBefore('?')

        val slashIndex = withoutQuery.indexOf('/')
        if (slashIndex <= 0) return null

        val rawHost = withoutQuery.substring(0, slashIndex).lowercase(Locale.ROOT)
        val rawPath = withoutQuery.substring(slashIndex + 1)
        val segments = rawPath.split('/').filter { it.isNotEmpty() }

        // 1. Строгая канонизация для Авито
        if (rawHost in AVITO_HOSTS) {
            if (segments.size < 2) return null
            val prefix = segments[0].lowercase(Locale.ROOT)
            if (prefix !in AVITO_PROFILE_PREFIXES) return null

            val sellerIdentifier = segments[1].lowercase(Locale.ROOT)
            if (sellerIdentifier in RESERVED_SECOND_SEGMENTS) return null
            if (!VALID_ID_REGEX.matches(sellerIdentifier)) return null

            return "avito.ru/$prefix/$sellerIdentifier"
        }

        // Защита от подмены домена Авито (fakeavito.ru, avito.ru.evil.com)
        if (rawHost.contains("avito")) return null

        // 2. Универсальная канонизация для сторонних площадок (OLX, eBay, Юла и др.)
        if (!VALID_GENERIC_HOST_REGEX.matches(rawHost)) return null
        if (segments.size < 2) return null

        val cleanHost = rawHost.removePrefix("www.").removePrefix("m.").removePrefix("mobile.")
        val firstSeg = segments[0].lowercase(Locale.ROOT)
        val secondSeg = segments[1].lowercase(Locale.ROOT)

        // Принимаем пути профилей (например ebay.com/usr/name, olx.ua/list/user/abc, site.com/seller/123)
        val hasProfileMarker = firstSeg in GENERIC_PROFILE_MARKERS || secondSeg in GENERIC_PROFILE_MARKERS
        if (!hasProfileMarker) return null

        val cleanSegments = segments.take(3).map { it.lowercase(Locale.ROOT) }
        if (cleanSegments.any { !VALID_ID_REGEX.matches(it) }) return null

        return "$cleanHost/${cleanSegments.joinToString("/")}"
    }

    fun toFullUrl(canonicalKey: String): String {
        val cleaned = canonicalKey.trim().removePrefix("https://").removePrefix("http://")
        return "https://$cleaned"
    }

    fun parseAndMergeBatch(
        rawText: String,
        existingCanonicalKeys: Set<String>
    ): BlacklistImportResult {
        val seenKeys = existingCanonicalKeys
            .map { it.trim().lowercase(Locale.ROOT) }
            .toMutableSet()

        val newItems = mutableListOf<BlacklistBatchItem>()
        var duplicateCount = 0
        var errorCount = 0

        rawText.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@forEach

            val canonicalKey = normalize(trimmed)
            if (canonicalKey == null) {
                errorCount++
            } else if (!seenKeys.add(canonicalKey)) {
                duplicateCount++
            } else {
                newItems.add(
                    BlacklistBatchItem(
                        canonicalKey = canonicalKey,
                        originalUrl = toFullUrl(canonicalKey)
                    )
                )
            }
        }

        return BlacklistImportResult(
            newItems = newItems,
            addedCount = newItems.size,
            duplicateCount = duplicateCount,
            errorCount = errorCount
        )
    }
}
