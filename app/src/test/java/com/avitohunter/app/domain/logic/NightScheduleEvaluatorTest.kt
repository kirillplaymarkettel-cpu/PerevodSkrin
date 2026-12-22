package com.avitohunter.app.domain.logic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class NightScheduleEvaluatorTest {

    @Test
    fun `midnight-crossing window 23-00 to 08-00 evaluates boundaries accurately`() {
        val check = { time: LocalTime ->
            NightScheduleEvaluator.isNightTime(
                enabled = true,
                startHour = 23,
                startMinute = 0,
                endHour = 8,
                endMinute = 0,
                now = time
            )
        }

        assertFalse(check(LocalTime.of(22, 59)))
        assertTrue(check(LocalTime.of(23, 0)))
        assertTrue(check(LocalTime.of(23, 45)))
        assertTrue(check(LocalTime.of(0, 0)))
        assertTrue(check(LocalTime.of(3, 30)))
        assertTrue(check(LocalTime.of(7, 59)))
        assertFalse(check(LocalTime.of(8, 0)))
        assertFalse(check(LocalTime.of(14, 15)))
    }

    @Test
    fun `same-day window 01-30 to 06-45 evaluates accurately`() {
        val check = { time: LocalTime ->
            NightScheduleEvaluator.isNightTime(
                enabled = true,
                startHour = 1,
                startMinute = 30,
                endHour = 6,
                endMinute = 45,
                now = time
            )
        }

        assertFalse(check(LocalTime.of(1, 29)))
        assertTrue(check(LocalTime.of(1, 30)))
        assertTrue(check(LocalTime.of(4, 0)))
        assertTrue(check(LocalTime.of(6, 44)))
        assertFalse(check(LocalTime.of(6, 45)))
        assertFalse(check(LocalTime.of(23, 30)))
    }

    @Test
    fun `returns false when disabled or start equals end`() {
        assertFalse(
            NightScheduleEvaluator.isNightTime(
                enabled = false,
                startHour = 23,
                startMinute = 0,
                endHour = 8,
                endMinute = 0,
                now = LocalTime.of(2, 0)
            )
        )
        assertFalse(
            NightScheduleEvaluator.isNightTime(
                enabled = true,
                startHour = 23,
                startMinute = 0,
                endHour = 23,
                endMinute = 0,
                now = LocalTime.of(23, 0)
            )
        )
    }
}
