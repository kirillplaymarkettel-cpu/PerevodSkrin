package com.avitohunter.app.service

import com.avitohunter.app.domain.model.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class PauseReminderSchedulerTest {

    @Test
    fun `computes repeat chain intervals 5m x3 then 10m then 60m`() {
        val settings = AppSettings(
            reminderRepeatCount = 3,
            reminderRepeatIntervalMin = 5
        )
        assertEquals(5L * 60_000L, PauseReminderScheduler.computeDelayMsFor(0, settings))
        assertEquals(5L * 60_000L, PauseReminderScheduler.computeDelayMsFor(2, settings))
        assertEquals(10L * 60_000L, PauseReminderScheduler.computeDelayMsFor(3, settings))
        assertEquals(60L * 60_000L, PauseReminderScheduler.computeDelayMsFor(4, settings))
    }
}
