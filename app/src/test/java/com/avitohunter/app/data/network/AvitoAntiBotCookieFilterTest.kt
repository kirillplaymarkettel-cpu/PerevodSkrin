package com.avitohunter.app.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AvitoAntiBotCookieFilterTest {

    @Test
    fun `keeps anti-bot clearance cookies and strips user auth session cookies`() {
        val rawHeaders = listOf(
            "ft=abc123; f=998877; sessid=SECRET_USER_SESSION; auth=1; _avisc=ok_token",
            "qrator_jsr=xyz789; access_token=NOPE; refresh_token=NOPE; v=1734700000"
        )

        val safe = AvitoAntiBotCookieFilter.extractSafePairs(rawHeaders)

        assertEquals("abc123", safe["ft"])
        assertEquals("998877", safe["f"])
        assertEquals("ok_token", safe["_avisc"])
        assertEquals("xyz789", safe["qrator_jsr"])
        assertEquals("1734700000", safe["v"])

        assertFalse(safe.containsKey("sessid"))
        assertFalse(safe.containsKey("auth"))
        assertFalse(safe.containsKey("access_token"))
        assertFalse(safe.containsKey("refresh_token"))
        assertTrue(safe.size == 5)
    }
}
