package com.avitohunter.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.avitohunter.app.di.AppContainer
import com.avitohunter.app.domain.model.AppSettings
import com.avitohunter.app.domain.model.ThemeMode
import com.avitohunter.app.ui.navigation.AvitoHunterNavHost
import com.avitohunter.app.ui.theme.AvitoHunterTheme
import com.avitohunter.app.ui.viewmodel.AvitoBrowserViewModel
import com.avitohunter.app.ui.viewmodel.AvitoWebViewViewModel
import com.avitohunter.app.ui.viewmodel.FiltersBlacklistViewModel
import com.avitohunter.app.ui.viewmodel.MonitorViewModel
import com.avitohunter.app.ui.viewmodel.SettingsViewModel
import com.avitohunter.app.ui.viewmodel.TemplatesViewModel
import com.avitohunter.app.ui.viewmodel.TrashViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class MainActivity : AppCompatActivity() {

    private val _pendingReplyListingId = MutableStateFlow<Long?>(null)

    override fun onStart() {
        super.onStart()
        runCatching { (application as AvitoHunterApp).container.pauseReminderScheduler.resetOnAppOpened() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        extractNotificationIntent(intent)

        val container = (application as AvitoHunterApp).container
        val viewModelFactory = AppViewModelFactory(container)

        setContent {
            val settings by container.repository.appSettingsFlow
                .collectAsStateWithLifecycle(initialValue = AppSettings())
            val pendingReplyId by _pendingReplyListingId.asStateFlow()
                .collectAsStateWithLifecycle()

            val systemDark = isSystemInDarkTheme()
            val isDarkChrome = when (settings.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK, ThemeMode.ASH -> true
            }

            LaunchedEffect(isDarkChrome) {
                val barStyle = if (isDarkChrome) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle
                )
            }

            AvitoHunterTheme(themeMode = settings.themeMode) {
                AvitoHunterNavHost(
                    viewModelFactory = viewModelFactory,
                    pendingReplyListingId = pendingReplyId,
                    onPendingReplyConsumed = { _pendingReplyListingId.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractNotificationIntent(intent)
    }

    private fun extractNotificationIntent(intent: Intent?) {
        val listingId = intent?.getLongExtra(EXTRA_REPLY_LISTING_ID, -1L) ?: -1L
        if (listingId > 0L) {
            _pendingReplyListingId.value = listingId
            intent?.removeExtra(EXTRA_REPLY_LISTING_ID)
        }
    }

    companion object {
        const val EXTRA_REPLY_LISTING_ID = "extra_reply_listing_id"
    }
}

class AppViewModelFactory(
    private val container: AppContainer
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return when {
            modelClass.isAssignableFrom(MonitorViewModel::class.java) ->
                MonitorViewModel(
                    container.repository,
                    container.txtLogWriter,
                    container.scraperRepository
                ) as T

            modelClass.isAssignableFrom(FiltersBlacklistViewModel::class.java) ->
                FiltersBlacklistViewModel(container.repository, container.txtFileManager) as T

            modelClass.isAssignableFrom(TemplatesViewModel::class.java) ->
                TemplatesViewModel(container.repository, container.templateEngine) as T

            modelClass.isAssignableFrom(SettingsViewModel::class.java) ->
                SettingsViewModel(
                    container.repository,
                    container.txtFileManager,
                    container.txtLogWriter,
                    container.notificationHelper,
                    container.backupManager
                ) as T

            modelClass.isAssignableFrom(AvitoWebViewViewModel::class.java) ->
                AvitoWebViewViewModel(container.repository, container.notificationHelper) as T

            modelClass.isAssignableFrom(TrashViewModel::class.java) ->
                TrashViewModel(container.repository) as T

            modelClass.isAssignableFrom(AvitoBrowserViewModel::class.java) ->
                AvitoBrowserViewModel(container.repository) as T

            else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
