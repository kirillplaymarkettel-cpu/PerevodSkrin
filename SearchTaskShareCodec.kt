package com.avitohunter.app.domain.logic

import com.avitohunter.app.domain.model.NumericRangeRule
import com.avitohunter.app.domain.model.SearchTask
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class SharedSearchTaskPayload(
    val v: Int = 1,
    val name: String,
    val url: String,
    val targetPriceRub: Int? = null,
    val minPriceRub: Int? = null,
    val maxPriceRub: Int? = null,
    val numericRules: List<NumericRangeRule> = emptyList()
)

object SearchTaskShareCodec {

    private const val PREFIX = "QUICKLOT_TASK_V1:"
    private const val LEGACY_PREFIX = "AVITOHUNTER_TASK_V1:"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    fun encodeToShareText(task: SearchTask): String {
        val payload = SharedSearchTaskPayload(
            v = 1,
            name = task.name.trim(),
            url = task.url.trim(),
            targetPriceRub = task.targetPriceRub,
            minPriceRub = task.minPriceRub,
            maxPriceRub = task.maxPriceRub,
            numericRules = task.numericRules
        )
        val rawJson = json.encodeToString(payload)
        val encoded = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(rawJson.toByteArray(Charsets.UTF_8))

        return buildString {
            appendLine("🔍 Поиск QuickLot: ${task.name.trim()}")
            appendLine(task.url.trim())
            task.targetPriceRub?.let { price ->
                appendLine("Топ-цена до: ${MessageTemplateEngine.formatRubPrice(price)}")
            }
            if (task.numericRules.isNotEmpty()) {
                val rulesLine = task.numericRules.joinToString(", ") { r ->
                    val range = when {
                        r.minValue != null && r.maxValue != null -> "${r.minValue}–${r.maxValue}"
                        r.minValue != null -> "≥${r.minValue}"
                        r.maxValue != null -> "≤${r.maxValue}"
                        else -> ""
                    }
                    "${r.keyword} $range".trim()
                }
                appendLine("Диапазоны: $rulesLine")
            }
            append(PREFIX)
            append(encoded)
        }
    }

    fun decodeFromText(rawText: String): SharedSearchTaskPayload? {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return null

        val activePrefix = when {
            trimmed.contains(PREFIX) -> PREFIX
            trimmed.contains(LEGACY_PREFIX) -> LEGACY_PREFIX
            else -> null
        }
        val markerIndex = activePrefix?.let { trimmed.indexOf(it) } ?: -1
        if (activePrefix != null && markerIndex >= 0) {
            val token = trimmed.substring(markerIndex + activePrefix.length)
                .trim()
                .lineSequence()
                .firstOrNull()
                ?.trim()
                .orEmpty()
            if (token.isNotEmpty()) {
                val decoded = runCatching {
                    val bytes = java.util.Base64.getUrlDecoder().decode(token)
                    json.decodeFromString<SharedSearchTaskPayload>(String(bytes, Charsets.UTF_8))
                }.getOrNull()
                if (decoded != null &&
                    decoded.name.isNotBlank() &&
                    FilterValidator.normalizeAndValidateSearchUrl(decoded.url) != null
                ) {
                    return decoded.copy(
                        url = FilterValidator.normalizeAndValidateSearchUrl(decoded.url)!!,
                        numericRules = decoded.numericRules.filter { FilterValidator.validateNumericRule(it) }
                    )
                }
            }
        }

        // Фолбэк: если в буфере просто обычная ссылка на поиск
        val directUrl = FilterValidator.normalizeAndValidateSearchUrl(trimmed)
        if (directUrl != null) {
            return SharedSearchTaskPayload(
                name = "",
                url = directUrl
            )
        }
        return null
    }
}
