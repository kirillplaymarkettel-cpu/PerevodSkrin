package com.avitohunter.app.domain.logic

import com.avitohunter.app.domain.model.MessageTemplate
import com.avitohunter.app.domain.model.PreparedReply
import com.avitohunter.app.domain.model.TemplateOrderMode
import kotlin.random.Random

class MessageTemplateEngine(
    private val random: Random = Random.Default
) {

    private val modelVarRegex = Regex("\\{модель\\}", RegexOption.IGNORE_CASE)
    private val priceVarRegex = Regex("\\{цена\\}", RegexOption.IGNORE_CASE)
    private val synonymGroupRegex = Regex("\\{([^{}|]+\\|[^{}]+)\\}")

    fun generateMessage(
        templates: List<MessageTemplate>,
        orderMode: TemplateOrderMode,
        modelTitle: String,
        priceRub: Int?,
        enableVariables: Boolean,
        enableSynonymizer: Boolean,
        lastUsedTemplateId: Long? = null,
        lastSequentialIndex: Int? = null,
        excludeTemplateId: Long? = null
    ): PreparedReply? {
        val active = templates.filter { it.isEnabled && it.body.isNotBlank() }
        if (active.isEmpty()) return null

        val (selectedTemplate, selectedIndex) = pickTemplate(
            active = active,
            orderMode = orderMode,
            lastUsedTemplateId = lastUsedTemplateId,
            lastSequentialIndex = lastSequentialIndex,
            excludeTemplateId = excludeTemplateId
        )

        val rendered = renderText(
            rawBody = selectedTemplate.body,
            modelTitle = modelTitle,
            priceRub = priceRub,
            enableVariables = enableVariables,
            enableSynonymizer = enableSynonymizer
        )

        return PreparedReply(
            templateId = selectedTemplate.id,
            templateTitle = selectedTemplate.title,
            renderedText = rendered,
            sequentialIndex = selectedIndex
        )
    }

    fun renderText(
        rawBody: String,
        modelTitle: String,
        priceRub: Int?,
        enableVariables: Boolean,
        enableSynonymizer: Boolean
    ): String {
        var result = rawBody

        if (enableVariables) {
            val formattedPrice = priceRub?.let { formatRubPrice(it) }.orEmpty()
            result = modelVarRegex.replace(result) { modelTitle }
            result = priceVarRegex.replace(result) { formattedPrice }
        }

        if (enableSynonymizer) {
            result = expandSynonyms(result)
        }

        return result.trim()
    }

    fun expandSynonyms(text: String): String {
        return synonymGroupRegex.replace(text) { match ->
            val variants = match.groupValues[1]
                .split('|')
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            if (variants.isEmpty()) {
                ""
            } else {
                variants[random.nextInt(variants.size)]
            }
        }
    }

    private fun pickTemplate(
        active: List<MessageTemplate>,
        orderMode: TemplateOrderMode,
        lastUsedTemplateId: Long?,
        lastSequentialIndex: Int?,
        excludeTemplateId: Long?
    ): Pair<MessageTemplate, Int> {
        if (active.size == 1) {
            return active.first() to 0
        }

        return when (orderMode) {
            TemplateOrderMode.RANDOM_NO_REPEAT -> {
                val forbiddenIds = buildSet {
                    lastUsedTemplateId?.let { add(it) }
                    excludeTemplateId?.let { add(it) }
                }
                val indexedCandidates = active.mapIndexedNotNull { index, template ->
                    if (template.id in forbiddenIds) null else (template to index)
                }
                val fallbackCandidates = if (excludeTemplateId != null) {
                    active.mapIndexedNotNull { index, template ->
                        if (template.id == excludeTemplateId) null else (template to index)
                    }
                } else {
                    emptyList()
                }
                val pool = when {
                    indexedCandidates.isNotEmpty() -> indexedCandidates
                    fallbackCandidates.isNotEmpty() -> fallbackCandidates
                    else -> active.mapIndexed { index, template -> template to index }
                }
                pool[random.nextInt(pool.size)]
            }

            TemplateOrderMode.SEQUENTIAL -> {
                val anchorId = excludeTemplateId ?: lastUsedTemplateId
                val anchorIndex = when {
                    anchorId != null -> active.indexOfFirst { it.id == anchorId }
                    else -> -1
                }
                val nextIndex = when {
                    anchorIndex != -1 -> (anchorIndex + 1) % active.size
                    lastSequentialIndex != null && lastSequentialIndex >= 0 ->
                        (lastSequentialIndex + 1) % active.size
                    else -> 0
                }
                active[nextIndex] to nextIndex
            }
        }
    }

    companion object {
        fun formatRubPrice(priceRub: Int): String {
            val isNegative = priceRub < 0
            val digits = kotlin.math.abs(priceRub).toString()
            val grouped = buildString {
                if (isNegative) append('-')
                digits.forEachIndexed { index, ch ->
                    val fromEnd = digits.length - index
                    if (index > 0 && fromEnd % 3 == 0) {
                        append(' ')
                    }
                    append(ch)
                }
            }
            return "$grouped ₽"
        }
    }
}
