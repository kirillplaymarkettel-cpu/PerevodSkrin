package com.avitohunter.app.ui.webview

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AvitoWebSelectorsTest {

    @Test
    fun `escapes quotes newlines and script tags in injected js message`() {
        val trickyMessage = "Привет! \"iPhone 15\"\nСтрока 2 </script> 'тест' \\"
        val script = AvitoWebSelectors.buildInsertMessageScript(trickyMessage)

        assertFalse(script.contains("</script>"))
        assertTrue(script.contains("\\\"iPhone 15\\\""))
        assertTrue(script.contains("\\nСтрока 2"))
        assertTrue(script.contains("\\u003C/script\\u003E"))
        assertTrue(script.contains("HTMLTextAreaElement.prototype"))
    }

    @Test
    fun `validates allowed avito domains strictly`() {
        assertTrue(AvitoWebSelectors.isAllowedAvitoUrl("https://www.avito.ru/krasnodar/telefony/123"))
        assertTrue(AvitoWebSelectors.isAllowedAvitoUrl("https://m.avito.ru/profile"))
        assertFalse(AvitoWebSelectors.isAllowedAvitoUrl("https://evilavito.ru/profile"))
        assertFalse(AvitoWebSelectors.isAllowedAvitoUrl("javascript:alert(1)"))
        assertFalse(AvitoWebSelectors.isAllowedAvitoUrl(""))
    }
}
