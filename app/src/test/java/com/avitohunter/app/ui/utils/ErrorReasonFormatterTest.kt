package com.avitohunter.app.ui.utils

import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorReasonFormatterTest {

    @Test
    fun `appends human readable hints for common HTTP and network errors`() {
        assertTrue(ErrorReasonFormatter.format("HTTP 429").contains("автопауза"))
        assertTrue(ErrorReasonFormatter.format("WebView HTTP 439").contains("антибот"))
        assertTrue(ErrorReasonFormatter.format("HTTP 403").contains("блокировка"))
        assertTrue(ErrorReasonFormatter.format("SocketTimeoutException").contains("не ответил"))
    }
}
