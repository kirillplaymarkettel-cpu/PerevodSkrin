package com.avitohunter.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.avitohunter.app.MainActivity
import com.avitohunter.app.R
import com.avitohunter.app.domain.logic.MessageTemplateEngine
import com.avitohunter.app.domain.model.FoundListing
import com.avitohunter.app.domain.model.MonitorRunState
import com.avitohunter.app.domain.model.MonitorRuntimeSnapshot
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class MonitorNotificationHelper(private val context: Context) {

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)

    fun ensureChannelsCreated() {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val statusChannel = NotificationChannel(
            CHANNEL_STATUS,
            context.getString(R.string.notif_channel_status_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notif_channel_status_desc)
            setShowBadge(false)
        }

        val listingsChannel = NotificationChannel(
            CHANNEL_LISTINGS,
            context.getString(R.string.notif_channel_listings_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notif_channel_listings_desc)
            enableVibration(true)
        }

        val listingsNoVibeChannel = NotificationChannel(
            CHANNEL_LISTINGS_NO_VIBE,
            context.getString(R.string.notif_channel_listings_novibe_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notif_channel_listings_desc)
            enableVibration(false)
            vibrationPattern = longArrayOf(0L)
        }

        val listingsNoSoundChannel = NotificationChannel(
            CHANNEL_LISTINGS_NO_SOUND,
            context.getString(R.string.notif_channel_listings_nosound_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notif_channel_listings_desc)
            setSound(null, null)
            enableVibration(true)
        }

        val listingsSilentChannel = NotificationChannel(
            CHANNEL_LISTINGS_SILENT,
            context.getString(R.string.notif_channel_listings_silent_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notif_channel_listings_desc)
            setSound(null, null)
            enableVibration(false)
            vibrationPattern = longArrayOf(0L)
        }

        val alertsChannel = NotificationChannel(
            CHANNEL_ALERTS,
            context.getString(R.string.notif_channel_alerts_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notif_channel_alerts_desc)
            enableVibration(true)
        }

        manager.createNotificationChannels(
            listOf(
                statusChannel,
                listingsChannel,
                listingsNoVibeChannel,
                listingsNoSoundChannel,
                listingsSilentChannel,
                alertsChannel
            )
        )
    }

    private fun resolveListingsChannelId(soundEnabled: Boolean, vibrate: Boolean): String = when {
        soundEnabled && vibrate -> CHANNEL_LISTINGS
        soundEnabled && !vibrate -> CHANNEL_LISTINGS_NO_VIBE
        !soundEnabled && vibrate -> CHANNEL_LISTINGS_NO_SOUND
        else -> CHANNEL_LISTINGS_SILENT
    }

    fun buildStatusNotification(snapshot: MonitorRuntimeSnapshot): Notification {
        val statusText = when (snapshot.runState) {
            MonitorRunState.ACTIVE -> context.getString(R.string.monitor_state_active)
            MonitorRunState.SILENT_NIGHT -> context.getString(R.string.monitor_state_silent_night)
            MonitorRunState.PAUSED_NIGHT -> context.getString(R.string.monitor_state_paused_night)
            MonitorRunState.PAUSED_CAPTCHA -> context.getString(R.string.monitor_state_paused_captcha)
            MonitorRunState.PAUSED_TIMEOUT_6H -> context.getString(R.string.monitor_state_paused_timeout)
            MonitorRunState.PAUSED_MANUAL, MonitorRunState.IDLE ->
                context.getString(R.string.monitor_state_paused)
        }

        val lastCheck = snapshot.lastCheckAtMillis?.let { millis ->
            Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(timeFormatter)
        } ?: "—"

        val contentText = context.getString(
            R.string.notif_status_content,
            lastCheck,
            snapshot.sessionFoundCount
        )

        val openAppIntent = PendingIntent.getActivity(
            context,
            REQ_OPEN_APP,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val isRunning = snapshot.runState == MonitorRunState.ACTIVE ||
            snapshot.runState == MonitorRunState.SILENT_NIGHT

        val pauseActionIntent = Intent(context, MonitorForegroundService::class.java).apply {
            action = MonitorForegroundService.ACTION_PAUSE
        }
        val pausePendingIntent = PendingIntent.getService(
            context,
            REQ_TOGGLE_PAUSE,
            pauseActionIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setContentTitle("${context.getString(R.string.app_name)}: $statusText")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)

        if (isRunning) {
            builder.addAction(0, context.getString(R.string.action_pause), pausePendingIntent)
        } else {
            builder.addAction(0, context.getString(R.string.action_open_app), openAppIntent)
        }

        return builder.build()
    }

    fun notifyNewListing(
        listing: FoundListing,
        soundEnabled: Boolean = true,
        vibrate: Boolean = true,
        wakeScreen: Boolean = false
    ) {
        if (!canPostNotifications()) return

        val priceFormatted = MessageTemplateEngine.formatRubPrice(listing.priceRub)
        val attrPart = listing.matchedAttributeBadge?.takeIf { it.isNotBlank() }?.let { "$it • " }.orEmpty()
        val topPrefix = if (listing.isTopPrice) "★ " else ""

        val openListingIntent = PendingIntent.getActivity(
            context,
            (listing.id.toInt() and 0x7FFF) + 1000,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_REPLY_LISTING_ID, listing.id)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        if (wakeScreen) wakeScreenBriefly()
        val channelId = resolveListingsChannelId(soundEnabled = soundEnabled, vibrate = vibrate)
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("$topPrefix${listing.title} — $priceFormatted")
            .setContentText("$attrPart${listing.sellerName}")
            .setAutoCancel(true)
            .setPriority(if (soundEnabled || vibrate) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openListingIntent)
            .addAction(0, context.getString(R.string.action_open_and_write), openListingIntent)
        if (!soundEnabled) builder.setSound(null)
        if (!vibrate) builder.setVibrate(longArrayOf(0L))
        if (!soundEnabled && !vibrate) builder.setSilent(true)
        val notification = builder.build()

        NotificationManagerCompat.from(context).notify(
            LISTING_NOTIF_BASE_ID + (listing.id.toInt() and 0x0FFF),
            notification
        )
    }

    fun notifyListingsBatch(
        listings: List<FoundListing>,
        soundEnabled: Boolean = true,
        vibrate: Boolean = true,
        wakeScreen: Boolean = false
    ) {
        if (listings.isEmpty() || !canPostNotifications()) return
        if (listings.size == 1) {
            notifyNewListing(listings.first(), soundEnabled = soundEnabled, vibrate = vibrate, wakeScreen = wakeScreen)
            return
        }
        if (wakeScreen) wakeScreenBriefly()

        val openAppIntent = PendingIntent.getActivity(
            context,
            REQ_BATCH_OPEN,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val previewLines = listings.take(4).joinToString("\n") { item ->
            "${item.title} — ${MessageTemplateEngine.formatRubPrice(item.priceRub)}"
        }

        val channelId = resolveListingsChannelId(soundEnabled = soundEnabled, vibrate = vibrate)
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(context.getString(R.string.notif_listings_batch_title, listings.size))
            .setContentText(context.getString(R.string.notif_listings_batch_body, listings.size))
            .setStyle(NotificationCompat.BigTextStyle().bigText(previewLines))
            .setAutoCancel(true)
            .setPriority(if (soundEnabled || vibrate) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openAppIntent)
        if (!soundEnabled) builder.setSound(null)
        if (!vibrate) builder.setVibrate(longArrayOf(0L))
        if (!soundEnabled && !vibrate) builder.setSilent(true)

        NotificationManagerCompat.from(context).notify(BATCH_LISTINGS_NOTIF_ID, builder.build())
    }

    fun notifyCaptchaPaused() {
        if (!canPostNotifications()) return

        val openAppIntent = PendingIntent.getActivity(
            context,
            REQ_CAPTCHA_OPEN,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(context.getString(R.string.notif_captcha_title))
            .setContentText(context.getString(R.string.notif_captcha_body))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.notif_captcha_body)))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openAppIntent)
            .build()

        NotificationManagerCompat.from(context).notify(CAPTCHA_NOTIF_ID, notification)
    }

    fun notifyNightSummary(
        foundCount: Int,
        soundEnabled: Boolean = true,
        vibrate: Boolean = true
    ) {
        if (foundCount <= 0 || !canPostNotifications()) return

        val openAppIntent = PendingIntent.getActivity(
            context,
            REQ_NIGHT_SUMMARY,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val channelId = resolveListingsChannelId(soundEnabled = soundEnabled, vibrate = vibrate)
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(context.getString(R.string.notif_night_summary_title))
            .setContentText(context.getString(R.string.notif_night_summary_body, foundCount))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
        if (!soundEnabled && !vibrate) builder.setSilent(true)

        NotificationManagerCompat.from(context).notify(NIGHT_SUMMARY_NOTIF_ID, builder.build())
    }

    fun notifySessionExtendReminder() {
        if (!canPostNotifications()) return
        val openAppIntent = PendingIntent.getActivity(
            context,
            REQ_EXTEND_55H,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(context.getString(R.string.notif_extend_55h_title))
            .setContentText(context.getString(R.string.notif_extend_55h_body))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.notif_extend_55h_body)))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .build()
        NotificationManagerCompat.from(context).notify(EXTEND_55H_NOTIF_ID, notification)
    }

    fun notifyTimeoutStopped() {
        if (!canPostNotifications()) return
        val openAppIntent = PendingIntent.getActivity(
            context,
            REQ_TIMEOUT_6H,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(context.getString(R.string.notif_timeout_6h_title))
            .setContentText(context.getString(R.string.notif_timeout_6h_body))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .build()
        NotificationManagerCompat.from(context).notify(TIMEOUT_6H_NOTIF_ID, notification)
    }

    fun notifyAutoReplySent(listingTitle: String) {
        if (!canPostNotifications()) return
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle(context.getString(R.string.notif_autoreply_title))
            .setContentText(context.getString(R.string.notif_autoreply_body, listingTitle))
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(AUTO_REPLY_NOTIF_ID, notification)
    }

    @Suppress("DEPRECATION")
    private fun wakeScreenBriefly() {
        runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            if (!pm.isInteractive) {
                val wl = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "AvitoHunter:NewListingWake"
                )
                wl.acquire(3_000L)
            }
        }
    }

    fun openListingsChannelSettings(
        context: Context,
        soundEnabled: Boolean = true,
        vibrate: Boolean = true
    ) {
        val channelId = resolveListingsChannelId(soundEnabled = soundEnabled, vibrate = vibrate)
        val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    private fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    companion object {
        const val FOREGROUND_NOTIFICATION_ID = 1001
        private const val CAPTCHA_NOTIF_ID = 1002
        private const val NIGHT_SUMMARY_NOTIF_ID = 1003
        private const val AUTO_REPLY_NOTIF_ID = 1004
        private const val EXTEND_55H_NOTIF_ID = 1005
        private const val TIMEOUT_6H_NOTIF_ID = 1006
        private const val BATCH_LISTINGS_NOTIF_ID = 1007
        private const val LISTING_NOTIF_BASE_ID = 2000

        private const val CHANNEL_STATUS = "avitohunter_status"
        private const val CHANNEL_LISTINGS = "avitohunter_listings"
        private const val CHANNEL_LISTINGS_NO_VIBE = "avitohunter_listings_novibe"
        private const val CHANNEL_LISTINGS_NO_SOUND = "avitohunter_listings_nosound"
        private const val CHANNEL_LISTINGS_SILENT = "avitohunter_listings_silent"
        private const val CHANNEL_ALERTS = "avitohunter_alerts"

        private const val REQ_OPEN_APP = 101
        private const val REQ_TOGGLE_PAUSE = 102
        private const val REQ_CAPTCHA_OPEN = 103
        private const val REQ_NIGHT_SUMMARY = 104
        private const val REQ_EXTEND_55H = 105
        private const val REQ_TIMEOUT_6H = 106
        private const val REQ_BATCH_OPEN = 107
    }
}
