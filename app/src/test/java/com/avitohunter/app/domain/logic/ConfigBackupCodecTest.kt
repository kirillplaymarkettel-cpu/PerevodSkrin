package com.avitohunter.app.domain.logic

import com.avitohunter.app.domain.model.AppConfigurationSnapshot
import com.avitohunter.app.domain.model.AppSettings
import com.avitohunter.app.domain.model.BackupImportMode
import com.avitohunter.app.domain.model.BackupParseError
import com.avitohunter.app.domain.model.BackupParseResult
import com.avitohunter.app.domain.model.BlacklistedSeller
import com.avitohunter.app.domain.model.FilterConfig
import com.avitohunter.app.domain.model.MessageTemplate
import com.avitohunter.app.domain.model.NumericRangeRule
import com.avitohunter.app.domain.model.SearchTask
import com.avitohunter.app.domain.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigBackupCodecTest {

    private fun baseSnapshot() = AppConfigurationSnapshot(
        searchTasks = listOf(
            SearchTask(
                id = 1,
                name = "iPhone 15 Pro",
                url = "https://www.avito.ru/krasnodar/telefony?q=iphone+15+pro",
                numericRules = listOf(NumericRangeRule(keyword = "АКБ", minValue = 80, maxValue = 90)),
                targetPriceRub = 75_000
            )
        ),
        filterConfig = FilterConfig(
            stopWords = listOf("скупка", "ремонт"),
            pausedStopWords = setOf("ремонт"),
            whiteWords = listOf("чек")
        ),
        blacklist = listOf(
            BlacklistedSeller(
                canonicalKey = "avito.ru/user/seller111",
                originalUrl = "https://avito.ru/user/seller111"
            )
        ),
        templates = listOf(
            MessageTemplate(id = 1, title = "Быстрый", body = "Здравствуйте! Актуально?")
        ),
        settings = AppSettings(
            nightModeEnabled = true,
            themeMode = ThemeMode.ASH,
            maxFeedListings = 25,
            proxyPassword = "secret_must_not_export"
        )
    )

    @Test
    fun `round-trip encode and decode v2 preserves numeric rules theme and excludes proxy password`() {
        val encoded = ConfigBackupCodec.encode(baseSnapshot(), appVersionName = "1.4.0")
        assertTrue(!encoded.contains("secret_must_not_export"))
        assertTrue(encoded.contains("\"schemaVersion\": 2"))

        val parsed = ConfigBackupCodec.decodeAndValidate(encoded)
        assertTrue(parsed is BackupParseResult.Valid)

        val preview = (parsed as BackupParseResult.Valid).preview
        assertEquals(1, preview.snapshot.searchTasks.size)
        assertEquals(1, preview.snapshot.searchTasks.first().numericRules.size)
        assertEquals(75_000, preview.snapshot.searchTasks.first().targetPriceRub)
        assertEquals(ThemeMode.ASH, preview.snapshot.settings.themeMode)
        assertEquals("", preview.snapshot.settings.proxyPassword)
    }

    @Test
    fun `remains backward compatible with legacy v1 backup schema`() {
        val legacyV1 = """
            {
              "schemaVersion": 1,
              "searchTasks": [
                { "name": "Старый поиск", "url": "https://www.avito.ru/krasnodar/telefony?q=iphone" }
              ],
              "filters": {
                "priceMin": 10000,
                "batteryMin": 85,
                "stopWords": ["скупка"]
              }
            }
        """.trimIndent()

        val parsed = ConfigBackupCodec.decodeAndValidate(legacyV1)
        assertTrue(parsed is BackupParseResult.Valid)
        val preview = (parsed as BackupParseResult.Valid).preview
        assertEquals(1, preview.snapshot.searchTasks.size)
        assertEquals(listOf("скупка"), preview.snapshot.filterConfig.stopWords)
    }

    @Test
    fun `rejects broken json and unsupported future schemaVersion`() {
        val broken = ConfigBackupCodec.decodeAndValidate("{invalid json")
        assertEquals(
            BackupParseError.INVALID_JSON_SYNTAX,
            (broken as BackupParseResult.Invalid).error
        )

        val futureVersion = ConfigBackupCodec.decodeAndValidate("""{"schemaVersion": 99}""")
        assertEquals(
            BackupParseError.UNSUPPORTED_SCHEMA_VERSION,
            (futureVersion as BackupParseResult.Invalid).error
        )
    }

    @Test
    fun `merge mode deduplicates tasks stop-words blacklist and templates`() {
        val current = baseSnapshot()
        val incoming = AppConfigurationSnapshot(
            searchTasks = listOf(
                SearchTask(name = "Дубль", url = "https://www.avito.ru/krasnodar/telefony?q=iphone+15+pro"),
                SearchTask(name = "Мышка", url = "https://www.avito.ru/krasnodar/tovary?q=g502")
            ),
            filterConfig = FilterConfig(stopWords = listOf("Скупка", "витринный")),
            blacklist = listOf(
                BlacklistedSeller("avito.ru/user/seller111", "https://avito.ru/user/seller111"),
                BlacklistedSeller("avito.ru/brands/shop999", "https://avito.ru/brands/shop999")
            ),
            templates = listOf(
                MessageTemplate(title = "быстрый", body = "здравствуйте! актуально?"),
                MessageTemplate(title = "Второй", body = "Добрый день, готов забрать сегодня.")
            ),
            settings = AppSettings(nightModeEnabled = false)
        )

        val (merged, report) = ConfigBackupCodec.applyImport(current, incoming, BackupImportMode.MERGE)
        assertEquals(2, merged.searchTasks.size)
        assertEquals(1, report.tasksAddedOrSet)
        assertEquals(listOf("скупка", "ремонт", "витринный"), merged.filterConfig.stopWords)
        assertEquals(2, merged.blacklist.size)
        assertEquals(2, merged.templates.size)
        assertTrue(merged.settings.nightModeEnabled)
    }
}
