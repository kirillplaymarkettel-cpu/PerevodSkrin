package com.avitohunter.app.data.io

import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticLogStoreTest {

    @Test
    fun `records entries and clears cleanly`() {
        DiagnosticLogStore.clear()
        DiagnosticLogStore.log("TEST", "hello world")
        val lines = DiagnosticLogStore.logLinesFlow.value
        assertTrue(lines.any { it.contains("[TEST] hello world") })
        DiagnosticLogStore.clear()
        assertTrue(DiagnosticLogStore.logLinesFlow.value.isEmpty())
    }
}
