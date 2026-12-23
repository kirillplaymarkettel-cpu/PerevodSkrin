package com.avitohunter.app.domain.logic

import com.avitohunter.app.domain.model.AppSettings
import java.time.LocalTime

object NightScheduleEvaluator {

    fun isNightTime(
        enabled: Boolean,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int,
        now: LocalTime = LocalTime.now()
    ): Boolean {
        if (!enabled) return false

        val startTotal = toMinutesOfDay(startHour, startMinute)
        val endTotal = toMinutesOfDay(endHour, endMinute)
        val nowTotal = toMinutesOfDay(now.hour, now.minute)

        if (startTotal == endTotal) return false

        return if (startTotal < endTotal) {
            nowTotal in startTotal until endTotal
        } else {
            nowTotal >= startTotal || nowTotal < endTotal
        }
    }

    fun isNightTime(
        settings: AppSettings,
        now: LocalTime = LocalTime.now()
    ): Boolean = isNightTime(
        enabled = settings.nightModeEnabled,
        startHour = settings.nightStartHour,
        startMinute = settings.nightStartMinute,
        endHour = settings.nightEndHour,
        endMinute = settings.nightEndMinute,
        now = now
    )

    private fun toMinutesOfDay(hour: Int, minute: Int): Int {
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        return safeHour * 60 + safeMinute
    }
}
