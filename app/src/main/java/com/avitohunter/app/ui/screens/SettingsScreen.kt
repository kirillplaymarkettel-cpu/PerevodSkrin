package com.avitohunter.app.ui.screens

import android.app.TimePickerDialog
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.avitohunter.app.R
import com.avitohunter.app.domain.model.AppSettings
import com.avitohunter.app.domain.model.ForegroundServiceMode
import com.avitohunter.app.domain.model.NightBehavior
import com.avitohunter.app.domain.model.ProxyType
import com.avitohunter.app.domain.model.ResponseMode
import com.avitohunter.app.domain.model.ScrapeEngineMode
import com.avitohunter.app.domain.model.ReminderSoundSource
import com.avitohunter.app.domain.model.SwipeActionMode
import com.avitohunter.app.domain.model.ThemeMode
import com.avitohunter.app.domain.model.ValidationError
import com.avitohunter.app.ui.components.AccordionSectionCard
import com.avitohunter.app.ui.theme.LocalAvitoColors
import com.avitohunter.app.ui.utils.BrowserPickerHelper
import com.avitohunter.app.ui.viewmodel.SettingsViewModel
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenAvitoLoginWebView: () -> Unit,
    onOpenTrash: () -> Unit
) {
    val context = LocalContext.current
    val ext = LocalAvitoColors.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings = uiState.settings
    val errors = uiState.validationErrors

    var intervalMinText by rememberSaveable { mutableStateOf(settings.checkIntervalMinSec.toString()) }
    var intervalMaxText by rememberSaveable { mutableStateOf(settings.checkIntervalMaxSec.toString()) }
    var maxMsgHourText by rememberSaveable { mutableStateOf(settings.maxAutoMessagesPerHour.toString()) }
    var proxyType by rememberSaveable { mutableStateOf(settings.proxyType) }
    var proxyHost by rememberSaveable { mutableStateOf(settings.proxyHost) }
    var proxyPortText by rememberSaveable { mutableStateOf(settings.proxyPort?.toString().orEmpty()) }
    var proxyUser by rememberSaveable { mutableStateOf(settings.proxyUsername) }
    var proxyPass by rememberSaveable { mutableStateOf(settings.proxyPassword) }

    LaunchedEffect(settings.proxyType, settings.checkIntervalMinSec, settings.checkIntervalMaxSec) {
        if (intervalMinText.isBlank()) intervalMinText = settings.checkIntervalMinSec.toString()
        if (intervalMaxText.isBlank()) intervalMaxText = settings.checkIntervalMaxSec.toString()
        if (maxMsgHourText.isBlank()) maxMsgHourText = settings.maxAutoMessagesPerHour.toString()
        proxyType = settings.proxyType
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { uiText ->
            Toast.makeText(context, uiText.resolve(context), Toast.LENGTH_SHORT).show()
        }
    }

    val createLogFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri -> if (uri != null) viewModel.onCustomLogFileSelected(context, uri) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_screen_title),
                            fontWeight = FontWeight.Bold
                        )
                        AnimatedVisibility(visible = uiState.autoSavedBadgeVisible) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ext.liveGreenContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(Icons.Default.Check, null, tint = ext.liveGreen, modifier = Modifier.size(13.dp))
                                    Text(
                                        text = stringResource(R.string.common_autosaved),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ext.liveGreen,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                },
                actions = {}
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Гибридный режим отклика (кнопки WebView и Ассистента видны ТОЛЬКО при выборе этих режимов)
            item(key = "section_response_mode") {
                AccordionSectionCard(
                    title = stringResource(R.string.settings_response_title),
                    subtitle = stringResource(R.string.settings_response_subtitle),
                    infoText = stringResource(R.string.settings_response_help),
                    icon = Icons.Default.Send,
                    iconTint = MaterialTheme.colorScheme.primary,
                    initiallyExpanded = true
                ) {
                    ResponseModeOptionRow(
                        selected = settings.responseMode == ResponseMode.ONE_CLICK_CLIPBOARD,
                        title = stringResource(R.string.response_mode_one_click),
                        description = stringResource(R.string.settings_response_one_click_desc),
                        onClick = { viewModel.setResponseMode(ResponseMode.ONE_CLICK_CLIPBOARD) }
                    )

                    ResponseModeOptionRow(
                        selected = settings.responseMode == ResponseMode.EMBEDDED_WEBVIEW,
                        title = stringResource(R.string.response_mode_webview),
                        description = stringResource(R.string.settings_response_webview_desc),
                        onClick = { viewModel.setResponseMode(ResponseMode.EMBEDDED_WEBVIEW) }
                    )

                    AnimatedVisibility(visible = settings.responseMode == ResponseMode.EMBEDDED_WEBVIEW) {
                        FilledTonalButton(
                            onClick = onOpenAvitoLoginWebView,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(text = stringResource(R.string.settings_webview_login_btn))
                        }
                    }

                    ResponseModeOptionRow(
                        selected = settings.responseMode == ResponseMode.ACCESSIBILITY_ASSISTANT,
                        title = stringResource(R.string.response_mode_assist),
                        description = stringResource(R.string.settings_response_assist_desc),
                        onClick = { viewModel.setResponseMode(ResponseMode.ACCESSIBILITY_ASSISTANT) }
                    )

                    AnimatedVisibility(visible = settings.responseMode == ResponseMode.ACCESSIBILITY_ASSISTANT) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_assist_autosend_toggle),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = stringResource(R.string.settings_assist_autosend_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = settings.assistAutoSendEnabled,
                                onCheckedChange = { viewModel.setAssistAutoSendEnabled(it) }
                            )
                        }
                    }
                }
            }

            // Карточка настройки Ассистента показывается ТОЛЬКО когда выбран Режим 3
            if (settings.responseMode == ResponseMode.ACCESSIBILITY_ASSISTANT) {
                item(key = "section_assist_card") {
                    AccessibilityAssistantSettingsCard()
                }
            }

            // 2. Мониторинг, движок сбора и FIFO-лимит ленты
            item(key = "section_engine_fgs") {
                AccordionSectionCard(
                    title = stringResource(R.string.settings_engine_title),
                    subtitle = stringResource(
                        R.string.settings_engine_subtitle,
                        settings.maxFeedListings
                    ),
                    infoText = stringResource(R.string.settings_engine_info),
                    icon = Icons.Default.Speed,
                    iconTint = MaterialTheme.colorScheme.primary
                ) {
                    Text(
                        text = stringResource(R.string.settings_fgs_mode_label),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = settings.foregroundServiceMode == ForegroundServiceMode.SPECIAL_USE_UNLIMITED,
                            onClick = { viewModel.setForegroundServiceMode(ForegroundServiceMode.SPECIAL_USE_UNLIMITED) },
                            label = { Text(stringResource(R.string.settings_fgs_special_use)) }
                        )
                        FilterChip(
                            selected = settings.foregroundServiceMode == ForegroundServiceMode.DATA_SYNC_6H,
                            onClick = { viewModel.setForegroundServiceMode(ForegroundServiceMode.DATA_SYNC_6H) },
                            label = { Text(stringResource(R.string.settings_fgs_data_sync)) }
                        )
                    }

                    Text(
                        text = stringResource(R.string.settings_scrape_engine_label),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = settings.scrapeEngineMode == ScrapeEngineMode.AUTO_HYBRID,
                            onClick = { viewModel.setScrapeEngineMode(ScrapeEngineMode.AUTO_HYBRID) },
                            label = { Text(stringResource(R.string.settings_scrape_auto)) }
                        )
                        FilterChip(
                            selected = settings.scrapeEngineMode == ScrapeEngineMode.WEBVIEW_ONLY,
                            onClick = { viewModel.setScrapeEngineMode(ScrapeEngineMode.WEBVIEW_ONLY) },
                            label = { Text(stringResource(R.string.settings_scrape_webview)) }
                        )
                        FilterChip(
                            selected = settings.scrapeEngineMode == ScrapeEngineMode.HTTP_ONLY,
                            onClick = { viewModel.setScrapeEngineMode(ScrapeEngineMode.HTTP_ONLY) },
                            label = { Text(stringResource(R.string.settings_scrape_http)) }
                        )
                    }

                    Text(
                        text = stringResource(R.string.settings_feed_limit_label),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AppSettings.ALLOWED_FEED_LIMITS.forEach { limit ->
                            FilterChip(
                                selected = settings.maxFeedListings == limit,
                                onClick = { viewModel.setMaxFeedListings(limit) },
                                label = { Text(stringResource(R.string.settings_feed_limit_chip, limit)) }
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.settings_feed_limit_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 2.5 Выбор браузера (Встроенный мини-браузер или Chrome / Firefox / др.)
            item(key = "section_browser_picker") {
                val installedBrowsers = remember(context) {
                    BrowserPickerHelper.getInstalledBrowsers(context)
                }
                val currentBrowserLabel = if (settings.preferredBrowserPackage.isBlank()) {
                    stringResource(R.string.settings_browser_builtin)
                } else {
                    installedBrowsers.firstOrNull { it.packageName == settings.preferredBrowserPackage }?.label
                        ?: settings.preferredBrowserPackage
                }

                AccordionSectionCard(
                    title = stringResource(R.string.settings_browser_title),
                    subtitle = currentBrowserLabel,
                    infoText = stringResource(R.string.settings_browser_info),
                    icon = Icons.Default.Public,
                    iconTint = MaterialTheme.colorScheme.primary
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = settings.preferredBrowserPackage.isBlank(),
                            onClick = { viewModel.setPreferredBrowserPackage("") },
                            label = { Text(stringResource(R.string.settings_browser_builtin)) }
                        )
                        installedBrowsers.forEach { browser ->
                            FilterChip(
                                selected = settings.preferredBrowserPackage == browser.packageName,
                                onClick = { viewModel.setPreferredBrowserPackage(browser.packageName) },
                                label = { Text(browser.label) }
                            )
                        }
                    }
                }
            }

            // 2.6 Уведомления, мелодия, вибрация и пробуждение экрана
            item(key = "section_notif_sound") {
                AccordionSectionCard(
                    title = stringResource(R.string.settings_notif_title),
                    subtitle = stringResource(R.string.settings_notif_subtitle),
                    infoText = stringResource(R.string.settings_notif_info),
                    icon = Icons.Default.NotificationsActive,
                    iconTint = MaterialTheme.colorScheme.primary
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { viewModel.openNotificationSoundSettings(context) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = stringResource(R.string.settings_notif_pick_sound_btn),
                                maxLines = 2
                            )
                        }
                        Switch(
                            checked = settings.notificationSoundEnabled,
                            onCheckedChange = { viewModel.setNotificationSoundEnabled(it) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.settings_notif_vibration_toggle),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = settings.notificationVibrationEnabled,
                            onCheckedChange = { viewModel.setNotificationVibrationEnabled(it) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_notif_wake_screen_toggle),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = stringResource(R.string.settings_notif_wake_screen_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = settings.wakeScreenOnListing,
                            onCheckedChange = { viewModel.setWakeScreenOnListing(it) }
                        )
                    }
                }
            }

            // 3. Ночной режим (Расписание)
            item(key = "section_night_mode") {
                val startTimeFormatted = formatTime(settings.nightStartHour, settings.nightStartMinute)
                val endTimeFormatted = formatTime(settings.nightEndHour, settings.nightEndMinute)

                AccordionSectionCard(
                    title = stringResource(R.string.settings_night_title),
                    subtitle = if (settings.nightModeEnabled) {
                        stringResource(R.string.settings_night_subtitle_on, startTimeFormatted, endTimeFormatted)
                    } else {
                        stringResource(R.string.settings_night_subtitle_off)
                    },
                    infoText = stringResource(R.string.settings_night_help),
                    icon = Icons.Default.Bedtime,
                    iconTint = ext.nightBlue
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.settings_night_toggle),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = settings.nightModeEnabled,
                            onCheckedChange = { viewModel.setNightModeEnabled(it) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                TimePickerDialog(
                                    context,
                                    { _, h, m -> viewModel.setNightStartTime(h, m) },
                                    settings.nightStartHour,
                                    settings.nightStartMinute,
                                    true
                                ).show()
                            },
                            enabled = settings.nightModeEnabled,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(text = stringResource(R.string.settings_night_from_btn, startTimeFormatted))
                        }

                        OutlinedButton(
                            onClick = {
                                TimePickerDialog(
                                    context,
                                    { _, h, m -> viewModel.setNightEndTime(h, m) },
                                    settings.nightEndHour,
                                    settings.nightEndMinute,
                                    true
                                ).show()
                            },
                            enabled = settings.nightModeEnabled,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(text = stringResource(R.string.settings_night_to_btn, endTimeFormatted))
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = settings.nightBehavior == NightBehavior.FULL_PAUSE,
                            enabled = settings.nightModeEnabled,
                            onClick = { viewModel.setNightBehavior(NightBehavior.FULL_PAUSE) },
                            label = { Text(stringResource(R.string.settings_night_behavior_pause)) }
                        )
                        FilterChip(
                            selected = settings.nightBehavior == NightBehavior.SILENT_COLLECT,
                            enabled = settings.nightModeEnabled,
                            onClick = { viewModel.setNightBehavior(NightBehavior.SILENT_COLLECT) },
                            label = { Text(stringResource(R.string.settings_night_behavior_silent)) }
                        )
                    }
                }
            }

            // 4. Антибан и прокси (автосохранение)
            item(key = "section_antiban") {
                val intervalError = ValidationError.INTERVAL_TOO_SMALL in errors ||
                    ValidationError.INTERVAL_RANGE_INVALID in errors
                val msgLimitError = ValidationError.MAX_MESSAGES_INVALID in errors
                val proxyHostError = ValidationError.PROXY_HOST_REQUIRED in errors
                val proxyPortError = ValidationError.PROXY_PORT_INVALID in errors

                fun triggerAntiBanSave() {
                    viewModel.scheduleAntiBanAndProxyAutoSave(
                        minIntervalSec = intervalMinText.toIntOrNull() ?: 0,
                        maxIntervalSec = intervalMaxText.toIntOrNull() ?: 0,
                        maxMessagesPerHour = maxMsgHourText.toIntOrNull() ?: 0,
                        proxyType = proxyType,
                        proxyHost = proxyHost,
                        proxyPort = proxyPortText.toIntOrNull(),
                        proxyUsername = proxyUser,
                        proxyPassword = proxyPass
                    )
                }

                AccordionSectionCard(
                    title = stringResource(R.string.settings_antiban_title),
                    subtitle = stringResource(
                        R.string.settings_antiban_subtitle,
                        settings.checkIntervalMinSec,
                        settings.checkIntervalMaxSec,
                        settings.maxAutoMessagesPerHour
                    ),
                    infoText = stringResource(R.string.settings_antiban_help),
                    icon = Icons.Default.Security,
                    iconTint = MaterialTheme.colorScheme.primary
                ) {
                    Text(
                        text = stringResource(R.string.settings_interval_label),
                        style = MaterialTheme.typography.labelLarge
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                        shape = RoundedCornerShape(14.dp),
                            value = intervalMinText,
                            onValueChange = {
                                intervalMinText = it.filter(Char::isDigit).take(4)
                                triggerAntiBanSave()
                            },
                            label = { Text(stringResource(R.string.settings_interval_min)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            isError = intervalError,
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                        shape = RoundedCornerShape(14.dp),
                            value = intervalMaxText,
                            onValueChange = {
                                intervalMaxText = it.filter(Char::isDigit).take(4)
                                triggerAntiBanSave()
                            },
                            label = { Text(stringResource(R.string.settings_interval_max)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            isError = intervalError,
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (intervalError) {
                        Text(
                            text = stringResource(R.string.settings_err_interval),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    OutlinedTextField(
                        shape = RoundedCornerShape(14.dp),
                        value = maxMsgHourText,
                        onValueChange = {
                            maxMsgHourText = it.filter(Char::isDigit).take(2)
                            triggerAntiBanSave()
                        },
                        label = { Text(stringResource(R.string.settings_max_msg_hour)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = msgLimitError,
                        supportingText = if (msgLimitError) {
                            { Text(stringResource(R.string.settings_err_msg_limit)) }
                        } else null,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = stringResource(R.string.settings_proxy_label),
                        style = MaterialTheme.typography.labelLarge
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = proxyType == ProxyType.NONE,
                            onClick = { proxyType = ProxyType.NONE; triggerAntiBanSave() },
                            label = { Text(stringResource(R.string.settings_proxy_none)) }
                        )
                        FilterChip(
                            selected = proxyType == ProxyType.HTTP,
                            onClick = { proxyType = ProxyType.HTTP; triggerAntiBanSave() },
                            label = { Text(stringResource(R.string.settings_proxy_http)) }
                        )
                        FilterChip(
                            selected = proxyType == ProxyType.SOCKS5,
                            onClick = { proxyType = ProxyType.SOCKS5; triggerAntiBanSave() },
                            label = { Text(stringResource(R.string.settings_proxy_socks5)) }
                        )
                    }

                    if (proxyType != ProxyType.NONE) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                        shape = RoundedCornerShape(14.dp),
                                value = proxyHost,
                                onValueChange = { proxyHost = it; triggerAntiBanSave() },
                                label = { Text(stringResource(R.string.settings_proxy_host)) },
                                isError = proxyHostError,
                                singleLine = true,
                                modifier = Modifier.weight(2f)
                            )
                            OutlinedTextField(
                        shape = RoundedCornerShape(14.dp),
                                value = proxyPortText,
                                onValueChange = {
                                    proxyPortText = it.filter(Char::isDigit).take(5)
                                    triggerAntiBanSave()
                                },
                                label = { Text(stringResource(R.string.settings_proxy_port)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                isError = proxyPortError,
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                        shape = RoundedCornerShape(14.dp),
                                value = proxyUser,
                                onValueChange = { proxyUser = it; triggerAntiBanSave() },
                                label = { Text(stringResource(R.string.settings_proxy_user)) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                        shape = RoundedCornerShape(14.dp),
                                value = proxyPass,
                                onValueChange = { proxyPass = it; triggerAntiBanSave() },
                                label = { Text(stringResource(R.string.settings_proxy_pass)) },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // 5. Тема оформления (4 варианта: Системная / Светлая / Тёмная / Пепельная)
            item(key = "section_theme") {
                AccordionSectionCard(
                    title = stringResource(R.string.settings_theme_title),
                    subtitle = when (settings.themeMode) {
                        ThemeMode.SYSTEM -> stringResource(R.string.settings_theme_system)
                        ThemeMode.LIGHT -> stringResource(R.string.settings_theme_light)
                        ThemeMode.DARK -> stringResource(R.string.settings_theme_dark)
                        ThemeMode.ASH -> stringResource(R.string.settings_theme_ash)
                    },
                    icon = Icons.Default.Palette,
                    iconTint = MaterialTheme.colorScheme.primary
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = settings.themeMode == ThemeMode.LIGHT,
                                onClick = { viewModel.setThemeMode(ThemeMode.LIGHT) },
                                label = { Text(stringResource(R.string.settings_theme_light)) },
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = settings.themeMode == ThemeMode.ASH,
                                onClick = { viewModel.setThemeMode(ThemeMode.ASH) },
                                label = { Text(stringResource(R.string.settings_theme_ash)) },
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = settings.themeMode == ThemeMode.DARK,
                                onClick = { viewModel.setThemeMode(ThemeMode.DARK) },
                                label = { Text(stringResource(R.string.settings_theme_dark)) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = { viewModel.setThemeMode(ThemeMode.SYSTEM) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (settings.themeMode == ThemeMode.SYSTEM) {
                                        "✓ ${stringResource(R.string.settings_theme_system_small)}"
                                    } else {
                                        stringResource(R.string.settings_theme_system_small)
                                    },
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
            }

            // 6. Лог-файл находок (.txt, SAF)
            item(key = "section_log_file") {
                val currentFileName = settings.logFileDisplayName
                    ?: stringResource(R.string.settings_log_default_path)

                AccordionSectionCard(
                    title = stringResource(R.string.settings_log_title),
                    subtitle = currentFileName,
                    infoText = stringResource(R.string.settings_log_help),
                    icon = Icons.Default.Description,
                    iconTint = MaterialTheme.colorScheme.secondary
                ) {
                    Text(
                        text = stringResource(R.string.settings_log_current, currentFileName),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.openOrShareLogFile(context, share = false) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Description, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.settings_log_open_short_btn),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = { viewModel.openOrShareLogFile(context, share = true) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Share, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.settings_log_share_short_btn),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    FilledTonalButton(
                        onClick = { createLogFileLauncher.launch("avitohunter_found_listings.txt") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = stringResource(R.string.settings_log_pick_btn))
                    }

                    if (!settings.logFileUri.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = { viewModel.resetCustomLogFile() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(text = stringResource(R.string.settings_log_reset_btn))
                        }
                    }
                }
            }

            // 7. Полная резервная копия (JSON)
            item(key = "section_backup") {
                BackupSettingsCard(
                    pendingImportPreview = uiState.pendingBackupPreview,
                    isBusy = uiState.isBackupBusy,
                    onExportJsonSelected = { viewModel.exportBackupToUri(it) },
                    onImportJsonSelected = { viewModel.parseBackupFromUri(it) },
                    onConfirmImportMode = { viewModel.confirmBackupImport(it) },
                    onDismissImportDialog = { viewModel.dismissBackupImportDialog() }
                )
            }

            // 8. Тест и отладка (демо-объявления перенесены сюда, чтобы не мешать на главном экране)
            item(key = "section_debug_tools") {
                AccordionSectionCard(
                    title = stringResource(R.string.settings_debug_title),
                    subtitle = stringResource(R.string.settings_debug_subtitle),
                    icon = Icons.Default.BugReport,
                    iconTint = MaterialTheme.colorScheme.onSurfaceVariant
                ) {
                    OutlinedButton(
                        onClick = { viewModel.addDemoListings() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = stringResource(R.string.monitor_add_demo_btn))
                    }
                }
            }
            // 9. Единая Корзина (перенесена из верхней шапки в Настройки)
            item(key = "section_trash_settings") {
                AccordionSectionCard(
                    title = stringResource(R.string.trash_screen_title),
                    subtitle = stringResource(R.string.settings_trash_subtitle, uiState.trashCount),
                    icon = Icons.Default.DeleteOutline,
                    iconTint = MaterialTheme.colorScheme.error
                ) {
                    Text(
                        text = stringResource(R.string.settings_trash_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilledTonalButton(
                        onClick = onOpenTrash,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.DeleteOutline, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.settings_trash_open_btn, uiState.trashCount))
                    }
                }
            }

            // 9b. Жесты и свайпы (глобальный режим для поисков и ленты)
            item(key = "section_swipe_gestures") {
                AccordionSectionCard(
                    title = stringResource(R.string.settings_swipe_title),
                    subtitle = when (settings.swipeActionMode) {
                        SwipeActionMode.REVEAL_CONFIRM -> stringResource(R.string.settings_swipe_mode_reveal)
                        SwipeActionMode.INSTANT_SWIPE -> stringResource(R.string.settings_swipe_mode_instant)
                        SwipeActionMode.MENU_ONLY -> stringResource(R.string.settings_swipe_mode_menu)
                    },
                    icon = Icons.Default.Tune
                ) {
                    SwipeActionMode.entries.forEach { mode ->
                        val label = when (mode) {
                            SwipeActionMode.REVEAL_CONFIRM -> stringResource(R.string.settings_swipe_mode_reveal)
                            SwipeActionMode.INSTANT_SWIPE -> stringResource(R.string.settings_swipe_mode_instant)
                            SwipeActionMode.MENU_ONLY -> stringResource(R.string.settings_swipe_mode_menu)
                        }
                        ResponseModeOptionRow(
                            selected = settings.swipeActionMode == mode,
                            title = label,
                            description = "",
                            onClick = { viewModel.setSwipeActionMode(mode) }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.settings_show_reply_button),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = settings.showListingReplyButton,
                            onCheckedChange = { viewModel.setShowListingReplyButton(it) }
                        )
                    }
                }
            }

            // 9c. Напоминалка о паузе / стопе (5 синтезированных треков + цепочка повторов)
            item(key = "section_pause_reminder") {
                AccordionSectionCard(
                    title = stringResource(R.string.settings_reminder_title),
                    subtitle = if (settings.reminderMaxDurationSec <= 0) {
                        stringResource(
                            R.string.settings_reminder_subtitle_full,
                            settings.reminderRepeatIntervalMin,
                            settings.reminderRepeatCount
                        )
                    } else {
                        stringResource(
                            R.string.settings_reminder_subtitle,
                            settings.reminderMaxDurationSec,
                            settings.reminderRepeatIntervalMin,
                            settings.reminderRepeatCount
                        )
                    },
                    icon = Icons.Default.NotificationsActive
                ) {
                    val audioPickerLauncher = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.OpenDocument()
                    ) { uri ->
                        if (uri != null) {
                            runCatching {
                                context.contentResolver.takePersistableUriPermission(
                                    uri,
                                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                                )
                            }
                            viewModel.setReminderSoundSource(ReminderSoundSource.CUSTOM_URI, uri.toString())
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.settings_reminder_manual_pause_toggle),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = settings.reminderOnManualPauseEnabled,
                            onCheckedChange = { viewModel.setReminderOnManualPauseEnabled(it) }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.settings_reminder_repeat_toggle),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = settings.reminderRepeatEnabled,
                            onCheckedChange = { viewModel.setReminderRepeatEnabled(it) }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.settings_reminder_respect_night),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = settings.reminderRespectNightMode,
                            onCheckedChange = { viewModel.setReminderRespectNightMode(it) }
                        )
                    }
                    Text(
                        text = stringResource(R.string.settings_reminder_duration_label),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(1, 2, 3, 5, 10, 15, 30, 0).forEach { sec ->
                            val label = if (sec == 0) {
                                stringResource(R.string.settings_reminder_duration_full)
                            } else {
                                stringResource(R.string.settings_reminder_duration_sec, sec)
                            }
                            FilterChip(
                                selected = settings.reminderMaxDurationSec == sec,
                                onClick = { viewModel.setReminderMaxDurationSec(sec) },
                                label = { Text(label) }
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.settings_reminder_tracks_label),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            ReminderSoundSource.BUILTIN_1 to R.string.settings_reminder_track_1,
                            ReminderSoundSource.BUILTIN_2 to R.string.settings_reminder_track_2,
                            ReminderSoundSource.BUILTIN_3 to R.string.settings_reminder_track_3,
                            ReminderSoundSource.BUILTIN_4 to R.string.settings_reminder_track_4,
                            ReminderSoundSource.BUILTIN_5 to R.string.settings_reminder_track_5,
                            ReminderSoundSource.SYSTEM_DEFAULT to R.string.settings_reminder_track_system
                        ).forEach { (src, resId) ->
                            FilterChip(
                                selected = settings.reminderSoundSource == src,
                                onClick = { viewModel.setReminderSoundSource(src) },
                                label = { Text(stringResource(resId)) }
                            )
                        }
                        FilterChip(
                            selected = settings.reminderSoundSource == ReminderSoundSource.CUSTOM_URI,
                            onClick = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                            label = { Text(stringResource(R.string.settings_reminder_track_custom)) }
                        )
                    }
                    Text(
                        text = stringResource(R.string.settings_reminder_interval_label),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(3, 5, 10, 15).forEach { mins ->
                            FilterChip(
                                selected = settings.reminderRepeatIntervalMin == mins,
                                onClick = { viewModel.setReminderRepeatIntervalMin(mins) },
                                label = { Text(stringResource(R.string.settings_reminder_interval_min, mins)) }
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.settings_reminder_count_label),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(1, 2, 3, 5).forEach { cnt ->
                            FilterChip(
                                selected = settings.reminderRepeatCount == cnt,
                                onClick = { viewModel.setReminderRepeatCount(cnt) },
                                label = { Text(stringResource(R.string.settings_reminder_count_times, cnt)) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { viewModel.previewReminderSound(context) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.settings_reminder_preview_btn))
                        }
                        OutlinedButton(
                            onClick = { viewModel.stopReminderPreview(context) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.settings_reminder_stop_btn))
                        }
                    }
                }
            }

            // 10. Лог диагностики (для отладки парсера и отправки в поддержку)
            item(key = "section_diagnostic_log") {
                val diagLines = uiState.diagnosticLogLines
                AccordionSectionCard(
                    title = stringResource(R.string.settings_diag_title),
                    subtitle = stringResource(R.string.settings_diag_subtitle, diagLines.size),
                    infoText = stringResource(R.string.settings_diag_info),
                    icon = Icons.Default.Terminal,
                    iconTint = MaterialTheme.colorScheme.primary
                ) {
                    val previewText = if (diagLines.isEmpty()) {
                        stringResource(R.string.settings_diag_empty)
                    } else {
                        diagLines.takeLast(80).joinToString("\n")
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 80.dp, max = 240.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                    ) {
                        Text(
                            text = previewText,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { viewModel.copyDiagnosticLog(context) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = stringResource(R.string.settings_diag_copy_btn),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = { viewModel.shareDiagnosticLog(context) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Share, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = stringResource(R.string.settings_diag_share_btn),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (diagLines.isNotEmpty()) {
                        TextButton(
                            onClick = { viewModel.clearDiagnosticLog() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(R.string.settings_diag_clear_btn),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResponseModeOptionRow(
    selected: Boolean,
    title: String,
    description: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick
        )
        Spacer(Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun formatTime(hour: Int, minute: Int): String =
    String.format(Locale.ROOT, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))
