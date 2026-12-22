package com.avitohunter.app.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.avitohunter.app.R
import com.avitohunter.app.domain.model.AppSettings
import com.avitohunter.app.domain.model.ReminderSoundSource

class ReminderSoundManager(private val context: Context) {

    private val handler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null
    private var stopRunnable: Runnable? = null
    private var focusRequest: AudioFocusRequest? = null

    fun playReminder(settings: AppSettings, isNightNow: Boolean) {
        playOnceWithCap(settings = settings, isNightNow = isNightNow, vibrateMs = if (isNightNow) 250L else 500L)
    }

    fun playListingAlert(settings: AppSettings, isNightNow: Boolean) {
        playOnceWithCap(settings = settings, isNightNow = isNightNow, vibrateMs = 280L)
    }

    private fun playOnceWithCap(settings: AppSettings, isNightNow: Boolean, vibrateMs: Long) {
        stop()
        val silentByNight = settings.reminderRespectNightMode && isNightNow

        if (settings.notificationVibrationEnabled) {
            triggerVibration(durationMs = vibrateMs)
        }
        if (silentByNight || !settings.notificationSoundEnabled) return

        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audioManager != null) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).build()
            focusRequest = req
            runCatching { audioManager.requestAudioFocus(req) }
        }
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        // Строго единоразовое воспроизведение (без зацикливания)
        val player = MediaPlayer().apply {
            setAudioAttributes(attrs)
            isLooping = false
        }

        val prepared = runCatching {
            when (settings.reminderSoundSource) {
                ReminderSoundSource.BUILTIN_1 -> setRawData(player, R.raw.reminder_synth_1)
                ReminderSoundSource.BUILTIN_2 -> setRawData(player, R.raw.reminder_synth_2)
                ReminderSoundSource.BUILTIN_3 -> setRawData(player, R.raw.reminder_synth_3)
                ReminderSoundSource.BUILTIN_4 -> setRawData(player, R.raw.reminder_synth_4)
                ReminderSoundSource.BUILTIN_5 -> setRawData(player, R.raw.reminder_synth_5)
                ReminderSoundSource.CUSTOM_URI -> {
                    val uri = settings.reminderCustomSoundUri.takeIf { it.isNotBlank() }?.let(Uri::parse)
                    if (uri != null) {
                        player.setDataSource(context, uri)
                    } else {
                        val fallback = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                        player.setDataSource(context, fallback)
                    }
                }
                ReminderSoundSource.SYSTEM_DEFAULT -> {
                    val fallback = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    player.setDataSource(context, fallback)
                }
            }
            player.setOnCompletionListener { stop() }
            player.prepare()
            player.start()
            true
        }.getOrDefault(false)

        if (!prepared) {
            runCatching { player.release() }
            return
        }
        mediaPlayer = player

        // Лимит длительности мелодии: 1, 2, 3, 5, 10, 15, 30 сек (0 = до конца трека)
        val capSec = settings.reminderMaxDurationSec
        if (capSec > 0) {
            val runnable = Runnable { stop() }
            stopRunnable = runnable
            handler.postDelayed(runnable, capSec * 1_000L)
        }
    }

    fun stop() {
        stopRunnable?.let { handler.removeCallbacks(it) }
        stopRunnable = null
        mediaPlayer?.let { mp ->
            runCatching {
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        mediaPlayer = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            focusRequest?.let { req -> runCatching { audioManager?.abandonAudioFocusRequest(req) } }
            focusRequest = null
        }
    }

    private fun setRawData(mp: MediaPlayer, resId: Int) {
        context.resources.openRawResourceFd(resId)?.use { afd ->
            mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
        }
    }

    private fun triggerVibration(durationMs: Long) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val vib = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                @Suppress("DEPRECATION")
                vib?.vibrate(durationMs)
            }
        }
    }
}
