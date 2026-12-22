package com.avitohunter.app.domain.logic

import com.avitohunter.app.domain.model.MessageTemplate
import com.avitohunter.app.domain.model.TemplateOrderMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MessageTemplateEngineTest {

    private val sampleTemplates = listOf(
        MessageTemplate(id = 1L, title = "Быстрый", body = "Здравствуйте! Актуально?", isEnabled = true),
        MessageTemplate(id = 2L, title = "Выключен", body = "Не должен выбираться", isEnabled = false),
        MessageTemplate(id = 3L, title = "Пустой", body = "   ", isEnabled = true),
        MessageTemplate(id = 4L, title = "Деловой", body = "Добрый день, готов забрать сегодня.", isEnabled = true),
        MessageTemplate(id = 5L, title = "С вопросом", body = "Привет! Подскажите состояние АКБ.", isEnabled = true)
    )

    @Test
    fun `random mode never repeats same template twice in a row across 50 picks`() {
        val engine = MessageTemplateEngine(Random(12345))
        var lastId: Long? = null

        repeat(50) {
            val reply = engine.generateMessage(
                templates = sampleTemplates,
                orderMode = TemplateOrderMode.RANDOM_NO_REPEAT,
                modelTitle = "iPhone 15 Pro",
                priceRub = 82_000,
                enableVariables = false,
                enableSynonymizer = false,
                lastUsedTemplateId = lastId
            )

            assertNotNull(reply)
            assertNotEquals(2L, reply!!.templateId)
            assertNotEquals(3L, reply.templateId)
            if (lastId != null) {
                assertNotEquals("Repeated template id=$lastId", lastId, reply.templateId)
            }
            lastId = reply.templateId
        }
    }

    @Test
    fun `sequential mode cycles through only enabled non-blank templates`() {
        val engine = MessageTemplateEngine()

        val first = engine.generateMessage(
            templates = sampleTemplates,
            orderMode = TemplateOrderMode.SEQUENTIAL,
            modelTitle = "iPhone",
            priceRub = 50_000,
            enableVariables = false,
            enableSynonymizer = false,
            lastUsedTemplateId = null,
            lastSequentialIndex = null
        )!!
        val second = engine.generateMessage(
            templates = sampleTemplates,
            orderMode = TemplateOrderMode.SEQUENTIAL,
            modelTitle = "iPhone",
            priceRub = 50_000,
            enableVariables = false,
            enableSynonymizer = false,
            lastUsedTemplateId = first.templateId,
            lastSequentialIndex = first.sequentialIndex
        )!!
        val third = engine.generateMessage(
            templates = sampleTemplates,
            orderMode = TemplateOrderMode.SEQUENTIAL,
            modelTitle = "iPhone",
            priceRub = 50_000,
            enableVariables = false,
            enableSynonymizer = false,
            lastUsedTemplateId = second.templateId,
            lastSequentialIndex = second.sequentialIndex
        )!!
        val fourth = engine.generateMessage(
            templates = sampleTemplates,
            orderMode = TemplateOrderMode.SEQUENTIAL,
            modelTitle = "iPhone",
            priceRub = 50_000,
            enableVariables = false,
            enableSynonymizer = false,
            lastUsedTemplateId = third.templateId,
            lastSequentialIndex = third.sequentialIndex
        )!!

        assertEquals(listOf(1L, 4L, 5L, 1L), listOf(first.templateId, second.templateId, third.templateId, fourth.templateId))
    }

    @Test
    fun `substitutes model and price variables safely including dollar signs`() {
        val engine = MessageTemplateEngine()
        val template = listOf(
            MessageTemplate(
                id = 10L,
                title = "С переменными",
                body = "Здравствуйте! Интересует {Модель} за {ЦЕНА}. Готов подъехать.",
                isEnabled = true
            )
        )

        val disabled = engine.generateMessage(
            templates = template,
            orderMode = TemplateOrderMode.SEQUENTIAL,
            modelTitle = "iPhone 15 Pro ($900)",
            priceRub = 89_500,
            enableVariables = false,
            enableSynonymizer = false
        )!!
        assertEquals("Здравствуйте! Интересует {Модель} за {ЦЕНА}. Готов подъехать.", disabled.renderedText)

        val enabled = engine.generateMessage(
            templates = template,
            orderMode = TemplateOrderMode.SEQUENTIAL,
            modelTitle = "iPhone 15 Pro ($900)",
            priceRub = 89_500,
            enableVariables = true,
            enableSynonymizer = false
        )!!
        assertEquals(
            "Здравствуйте! Интересует iPhone 15 Pro ($900) за 89 500 ₽. Готов подъехать.",
            enabled.renderedText
        )
    }

    @Test
    fun `synonymizer expands multiple groups only when enabled and ignores variable placeholders`() {
        val engine = MessageTemplateEngine(Random(7))
        val raw = "{Здравствуйте|Добрый день|Привет}! {Актуально?|Ещё в продаже?} Цена {цена}."

        val disabled = engine.renderText(
            rawBody = raw,
            modelTitle = "iPhone 15",
            priceRub = 70_000,
            enableVariables = false,
            enableSynonymizer = false
        )
        assertEquals(raw, disabled)

        val onlySynonyms = engine.renderText(
            rawBody = raw,
            modelTitle = "iPhone 15",
            priceRub = 70_000,
            enableVariables = false,
            enableSynonymizer = true
        )
        assertTrue(onlySynonyms.endsWith("Цена {цена}."))
        assertTrue(
            onlySynonyms.startsWith("Здравствуйте!") ||
                onlySynonyms.startsWith("Добрый день!") ||
                onlySynonyms.startsWith("Привет!")
        )
        assertTrue(onlySynonyms.contains("Актуально?") || onlySynonyms.contains("Ещё в продаже?"))
    }

    @Test
    fun `returns null when no enabled non-blank templates exist`() {
        val engine = MessageTemplateEngine()
        val disabledOnly = listOf(
            MessageTemplate(id = 1L, title = "Off", body = "Текст", isEnabled = false),
            MessageTemplate(id = 2L, title = "Blank", body = "   ", isEnabled = true)
        )

        val result = engine.generateMessage(
            templates = disabledOnly,
            orderMode = TemplateOrderMode.RANDOM_NO_REPEAT,
            modelTitle = "iPhone",
            priceRub = 50_000,
            enableVariables = true,
            enableSynonymizer = true
        )
        assertNull(result)
    }
}
