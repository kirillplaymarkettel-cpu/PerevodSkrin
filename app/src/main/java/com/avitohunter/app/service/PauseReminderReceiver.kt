package com.avitohunter.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.avitohunter.app.AvitoHunterApp
import com.avitohunter.app.domain.logic.NightScheduleEvaluator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PauseReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_TRIGGER_REMINDER) return
        val stepIndex = intent.getIntExtra(EXTRA_STEP_INDEX, 0)
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                val app = context.applicationContext as? AvitoHunterApp ?: return@launch
                val settings = app.container.repository.getAppSettings()
                if (!settings.reminderRepeatEnabled && stepIndex > 0) return@launch
                val isNightNow = NightScheduleEvaluator.isNightTime(settings)
                app.container.reminderSoundManager.playReminder(settings, isNightNow)
                app.container.pauseReminderScheduler.scheduleNextAlarmStep(stepIndex + 1, settings)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_TRIGGER_REMINDER = "com.avitohunter.app.action.TRIGGER_PAUSE_REMINDER"
        const val EXTRA_STEP_INDEX = "extra_step_index"
    }
}
