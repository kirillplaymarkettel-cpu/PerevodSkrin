package com.avitohunter.app.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.avitohunter.app.AvitoHunterApp
import com.avitohunter.app.domain.logic.NightScheduleEvaluator
import com.avitohunter.app.domain.model.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class PauseReminderScheduler(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var chainJob: Job? = null

    fun computeDelayMs(stepIndex: Int, settings: AppSettings): Long = computeDelayMsFor(stepIndex, settings)

    fun onPauseOrStop(reason: String) {
        cancelScheduledAlarms()
        chainJob?.cancel()
        chainJob = scope.launch {
            val app = context.applicationContext as? AvitoHunterApp ?: return@launch
            val settings = runCatching { app.container.repository.getAppSettings() }.getOrNull() ?: return@launch
            val soundMgr = app.container.reminderSoundManager

            val isNightNow = NightScheduleEvaluator.isNightTime(settings)
            runCatching { soundMgr.playReminder(settings, isNightNow) }

            if (!settings.reminderRepeatEnabled) return@launch

            scheduleNextAlarmStep(stepIndex = 0, settings = settings)

            var step = 0
            while (true) {
                val latest = runCatching { app.container.repository.getAppSettings() }.getOrNull() ?: return@launch
                if (!latest.reminderRepeatEnabled) return@launch
                delay(computeDelayMs(step, latest))
                val afterDelay = runCatching { app.container.repository.getAppSettings() }.getOrNull() ?: return@launch
                if (!afterDelay.reminderRepeatEnabled) return@launch
                runCatching {
                    app.container.reminderSoundManager.playReminder(
                        afterDelay,
                        NightScheduleEvaluator.isNightTime(afterDelay)
                    )
                }
                step++
            }
        }
    }

    fun scheduleNextAlarmStep(stepIndex: Int, settings: AppSettings) {
        if (!settings.reminderRepeatEnabled) return
        val alarmManager = runCatching {
            context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        }.getOrNull() ?: return
        val delayMs = computeDelayMs(stepIndex, settings)
        val triggerAtMillis = System.currentTimeMillis() + delayMs
        val pendingIntent = buildAlarmPendingIntent(stepIndex, PendingIntent.FLAG_UPDATE_CURRENT) ?: return

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            } else {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            }
        }
    }

    fun resetOnAppOpened() {
        chainJob?.cancel()
        chainJob = null
        cancelScheduledAlarms()
        val app = context.applicationContext as? AvitoHunterApp ?: return
        runCatching { app.container.reminderSoundManager.stop() }
    }

    private fun cancelScheduledAlarms() {
        val alarmManager = runCatching {
            context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        }.getOrNull() ?: return
        for (idx in 0..24) {
            val pi = buildAlarmPendingIntent(idx, PendingIntent.FLAG_NO_CREATE) ?: continue
            runCatching {
                alarmManager.cancel(pi)
                pi.cancel()
            }
        }
    }

    private fun buildAlarmPendingIntent(stepIndex: Int, flags: Int): PendingIntent? {
        return runCatching {
            val intent = Intent(context, PauseReminderReceiver::class.java).apply {
                action = PauseReminderReceiver.ACTION_TRIGGER_REMINDER
                putExtra(PauseReminderReceiver.EXTRA_STEP_INDEX, stepIndex)
            }
            PendingIntent.getBroadcast(
                context,
                ALARM_REQUEST_BASE + stepIndex,
                intent,
                PendingIntent.FLAG_IMMUTABLE or flags
            )
        }.getOrNull()
    }

    companion object {
        private const val ALARM_REQUEST_BASE = 4100

        fun computeDelayMsFor(stepIndex: Int, settings: AppSettings): Long {
            val repeatCount = settings.reminderRepeatCount.coerceIn(1, 10)
            val intervalMs = settings.reminderRepeatIntervalMin.coerceIn(1, 60) * 60_000L
            return when {
                stepIndex < repeatCount -> intervalMs
                stepIndex == repeatCount -> 10L * 60_000L
                else -> 60L * 60_000L
            }
        }
    }
}
