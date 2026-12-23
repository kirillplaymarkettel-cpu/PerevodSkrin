package com.avitohunter.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.avitohunter.app.domain.model.AppSettings
import com.avitohunter.app.domain.model.FilterConfig
import com.avitohunter.app.domain.model.ForegroundServiceMode
import com.avitohunter.app.domain.model.NightBehavior
import com.avitohunter.app.domain.model.ReminderSoundSource
import com.avitohunter.app.domain.model.SwipeActionMode
import com.avitohunter.app.domain.model.TimeDisplayMode
import com.avitohunter.app.domain.model.ProxyType
import com.avitohunter.app.domain.model.ResponseMode
import com.avitohunter.app.domain.model.ScrapeEngineMode
import com.avitohunter.app.domain.model.TemplateOrderMode
import com.avitohunter.app.domain.model.ThemeMode
import com.avitohunter.app.domain.model.WhiteWordsMatchMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException

private val Context.avitoHunterDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "avitohunter_prefs"
)

class SettingsDataStore(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    val filterConfigFlow: Flow<FilterConfig> = context.avitoHunterDataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs -> prefs.toFilterConfig() }

    val appSettingsFlow: Flow<AppSettings> = context.avitoHunterDataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs -> prefs.toAppSettings() }

    suspend fun getFilterConfig(): FilterConfig = filterConfigFlow.first()
    suspend fun getAppSettings(): AppSettings = appSettingsFlow.first()

    suspend fun saveFilterConfig(config: FilterConfig) {
        context.avitoHunterDataStore.edit { prefs -> writeFilters(prefs, config) }
    }

    suspend fun updateFilterConfig(transform: (FilterConfig) -> FilterConfig) {
        context.avitoHunterDataStore.edit { prefs ->
            writeFilters(prefs, transform(prefs.toFilterConfig()))
        }
    }

    suspend fun saveAppSettings(settings: AppSettings) {
        context.avitoHunterDataStore.edit { prefs -> writeSettings(prefs, settings) }
    }

    suspend fun updateAppSettings(transform: (AppSettings) -> AppSettings) {
        context.avitoHunterDataStore.edit { prefs ->
            writeSettings(prefs, transform(prefs.toAppSettings()))
        }
    }

    private fun writeFilters(prefs: MutablePreferences, c: FilterConfig) {
        prefs[Keys.REQUIRED_MODEL_WORDS] = encodeList(c.requiredModelWords)
        prefs[Keys.STOP_WORDS] = encodeList(c.stopWords)
        prefs[Keys.PAUSED_STOP_WORDS] = encodeList(c.pausedStopWords.toList())
        prefs[Keys.TRASHED_STOP_WORDS] = encodeList(c.trashedStopWords)
        prefs[Keys.STOP_WORDS_MASTER] = c.stopWordsMasterEnabled
        prefs[Keys.BLACKLIST_MASTER] = c.blacklistMasterEnabled
        prefs[Keys.WHITE_WORDS] = encodeList(c.whiteWords)
        prefs[Keys.WHITE_WORDS_MODE] = c.whiteWordsMatchMode.name
        prefs.putNullableDouble(Keys.MIN_SELLER_RATING, c.minSellerRating)
        prefs[Keys.MIN_SELLER_REVIEWS] = c.minSellerReviews
        prefs[Keys.SHOW_WITHOUT_REVIEWS] = c.showSellersWithoutReviews
        prefs[Keys.MIN_ACCOUNT_AGE_MONTHS] = c.minAccountAgeMonths
        prefs[Keys.MAX_ACTIVE_LISTINGS] = c.maxActiveListings
        prefs[Keys.PRIVATE_SELLERS_ONLY] = c.privateSellersOnly
    }

    private fun writeSettings(prefs: MutablePreferences, s: AppSettings) {
        prefs[Keys.RESPONSE_MODE] = s.responseMode.name
        prefs[Keys.FGS_MODE] = s.foregroundServiceMode.name
        prefs[Keys.SCRAPE_ENGINE_MODE] = s.scrapeEngineMode.name
        prefs[Keys.MAX_FEED_LISTINGS] = s.maxFeedListings
        prefs[Keys.SHOW_BLACKLISTED_IN_FEED] = s.showBlacklistedInFeed
        prefs[Keys.NIGHT_MODE_ENABLED] = s.nightModeEnabled
        prefs[Keys.NIGHT_START_HOUR] = s.nightStartHour
        prefs[Keys.NIGHT_START_MINUTE] = s.nightStartMinute
        prefs[Keys.NIGHT_END_HOUR] = s.nightEndHour
        prefs[Keys.NIGHT_END_MINUTE] = s.nightEndMinute
        prefs[Keys.NIGHT_BEHAVIOR] = s.nightBehavior.name
        prefs[Keys.CHECK_INTERVAL_MIN] = s.checkIntervalMinSec
        prefs[Keys.CHECK_INTERVAL_MAX] = s.checkIntervalMaxSec
        prefs[Keys.MAX_MESSAGES_PER_HOUR] = s.maxAutoMessagesPerHour
        prefs[Keys.PROXY_TYPE] = s.proxyType.name
        prefs[Keys.PROXY_HOST] = s.proxyHost
        prefs.putNullableInt(Keys.PROXY_PORT, s.proxyPort)
        prefs[Keys.PROXY_USER] = s.proxyUsername
        prefs[Keys.PROXY_PASS] = s.proxyPassword
        prefs[Keys.THEME_MODE] = s.themeMode.name
        prefs.putNullableString(Keys.LOG_FILE_URI, s.logFileUri)
        prefs.putNullableString(Keys.LOG_FILE_NAME, s.logFileDisplayName)
        prefs[Keys.TEMPLATE_ORDER_MODE] = s.templateOrderMode.name
        prefs[Keys.TEMPLATE_VARS_ENABLED] = s.templateVariablesEnabled
        prefs[Keys.TEMPLATE_SYN_ENABLED] = s.templateSynonymizerEnabled
        prefs.putNullableLong(Keys.LAST_USED_TEMPLATE_ID, s.lastUsedTemplateId)
        prefs.putNullableInt(Keys.LAST_SEQ_TEMPLATE_INDEX, s.lastSequentialTemplateIndex)
        prefs[Keys.WEBVIEW_AUTO_SEND] = s.webViewAutoSendEnabled
        prefs[Keys.ASSIST_AUTO_SEND] = s.assistAutoSendEnabled
        prefs[Keys.PREFERRED_BROWSER_PKG] = s.preferredBrowserPackage
        prefs[Keys.NOTIF_SOUND] = s.notificationSoundEnabled
        prefs[Keys.NOTIF_VIBRATION] = s.notificationVibrationEnabled
        prefs[Keys.WAKE_SCREEN_ON_LISTING] = s.wakeScreenOnListing
        prefs[Keys.SWIPE_ACTION_MODE] = s.swipeActionMode.name
        prefs[Keys.REMINDER_REPEAT_ENABLED] = s.reminderRepeatEnabled
        prefs[Keys.REMINDER_REPEAT_COUNT] = s.reminderRepeatCount
        prefs[Keys.REMINDER_REPEAT_INTERVAL_MIN] = s.reminderRepeatIntervalMin
        prefs[Keys.REMINDER_SOUND_SOURCE] = s.reminderSoundSource.name
        prefs[Keys.REMINDER_CUSTOM_SOUND_URI] = s.reminderCustomSoundUri
        prefs[Keys.REMINDER_MAX_DURATION_SEC] = s.reminderMaxDurationSec
        prefs[Keys.REMINDER_RESPECT_NIGHT_MODE] = s.reminderRespectNightMode
        prefs[Keys.REMINDER_ON_MANUAL_PAUSE] = s.reminderOnManualPauseEnabled
        prefs[Keys.SHOW_LISTING_REPLY_BUTTON] = s.showListingReplyButton
        prefs[Keys.FETCH_DETAILS_FOR_TIME_SELLER] = s.fetchDetailsForTimeAndSeller
        prefs[Keys.TIME_DISPLAY_MODE] = s.timeDisplayMode.name
        prefs[Keys.COLLAPSED_FEED_GROUPS] = s.collapsedFeedGroupIds.map { it.toString() }.toSet()
    }

    private fun Preferences.toFilterConfig() = FilterConfig(
        requiredModelWords = decodeList(this[Keys.REQUIRED_MODEL_WORDS]),
        stopWords = decodeList(this[Keys.STOP_WORDS]),
        pausedStopWords = decodeList(this[Keys.PAUSED_STOP_WORDS]).toSet(),
        trashedStopWords = decodeList(this[Keys.TRASHED_STOP_WORDS]),
        stopWordsMasterEnabled = this[Keys.STOP_WORDS_MASTER] ?: true,
        blacklistMasterEnabled = this[Keys.BLACKLIST_MASTER] ?: true,
        whiteWords = decodeList(this[Keys.WHITE_WORDS]),
        whiteWordsMatchMode = safeEnum(this[Keys.WHITE_WORDS_MODE], WhiteWordsMatchMode.ANY),
        minSellerRating = this[Keys.MIN_SELLER_RATING],
        minSellerReviews = this[Keys.MIN_SELLER_REVIEWS] ?: 0,
        showSellersWithoutReviews = this[Keys.SHOW_WITHOUT_REVIEWS] ?: true,
        minAccountAgeMonths = this[Keys.MIN_ACCOUNT_AGE_MONTHS] ?: 0,
        maxActiveListings = this[Keys.MAX_ACTIVE_LISTINGS] ?: 0,
        privateSellersOnly = this[Keys.PRIVATE_SELLERS_ONLY] ?: false
    )

    private fun Preferences.toAppSettings() = AppSettings(
        responseMode = safeEnum(this[Keys.RESPONSE_MODE], ResponseMode.ONE_CLICK_CLIPBOARD),
        foregroundServiceMode = safeEnum(
            this[Keys.FGS_MODE],
            ForegroundServiceMode.SPECIAL_USE_UNLIMITED
        ),
        scrapeEngineMode = safeEnum(this[Keys.SCRAPE_ENGINE_MODE], ScrapeEngineMode.AUTO_HYBRID),
        maxFeedListings = this[Keys.MAX_FEED_LISTINGS] ?: AppSettings.DEFAULT_FEED_LIMIT,
        showBlacklistedInFeed = this[Keys.SHOW_BLACKLISTED_IN_FEED] ?: false,
        nightModeEnabled = this[Keys.NIGHT_MODE_ENABLED] ?: false,
        nightStartHour = this[Keys.NIGHT_START_HOUR] ?: 23,
        nightStartMinute = this[Keys.NIGHT_START_MINUTE] ?: 0,
        nightEndHour = this[Keys.NIGHT_END_HOUR] ?: 8,
        nightEndMinute = this[Keys.NIGHT_END_MINUTE] ?: 0,
        nightBehavior = safeEnum(this[Keys.NIGHT_BEHAVIOR], NightBehavior.FULL_PAUSE),
        checkIntervalMinSec = this[Keys.CHECK_INTERVAL_MIN] ?: 45,
        checkIntervalMaxSec = this[Keys.CHECK_INTERVAL_MAX] ?: 90,
        maxAutoMessagesPerHour = this[Keys.MAX_MESSAGES_PER_HOUR] ?: 5,
        proxyType = safeEnum(this[Keys.PROXY_TYPE], ProxyType.NONE),
        proxyHost = this[Keys.PROXY_HOST] ?: "",
        proxyPort = this[Keys.PROXY_PORT],
        proxyUsername = this[Keys.PROXY_USER] ?: "",
        proxyPassword = this[Keys.PROXY_PASS] ?: "",
        themeMode = safeEnum(this[Keys.THEME_MODE], ThemeMode.SYSTEM),
        logFileUri = this[Keys.LOG_FILE_URI],
        logFileDisplayName = this[Keys.LOG_FILE_NAME],
        templateOrderMode = safeEnum(this[Keys.TEMPLATE_ORDER_MODE], TemplateOrderMode.RANDOM_NO_REPEAT),
        templateVariablesEnabled = this[Keys.TEMPLATE_VARS_ENABLED] ?: false,
        templateSynonymizerEnabled = this[Keys.TEMPLATE_SYN_ENABLED] ?: false,
        lastUsedTemplateId = this[Keys.LAST_USED_TEMPLATE_ID],
        lastSequentialTemplateIndex = this[Keys.LAST_SEQ_TEMPLATE_INDEX],
        webViewAutoSendEnabled = this[Keys.WEBVIEW_AUTO_SEND] ?: false,
        assistAutoSendEnabled = this[Keys.ASSIST_AUTO_SEND] ?: false,
        preferredBrowserPackage = this[Keys.PREFERRED_BROWSER_PKG] ?: "",
        notificationSoundEnabled = this[Keys.NOTIF_SOUND] ?: true,
        notificationVibrationEnabled = this[Keys.NOTIF_VIBRATION] ?: true,
        wakeScreenOnListing = this[Keys.WAKE_SCREEN_ON_LISTING] ?: false,
        swipeActionMode = runCatching {
            SwipeActionMode.valueOf(this[Keys.SWIPE_ACTION_MODE] ?: SwipeActionMode.REVEAL_CONFIRM.name)
        }.getOrDefault(SwipeActionMode.REVEAL_CONFIRM),
        reminderRepeatEnabled = this[Keys.REMINDER_REPEAT_ENABLED] ?: true,
        reminderRepeatCount = (this[Keys.REMINDER_REPEAT_COUNT] ?: 3).coerceIn(1, 10),
        reminderRepeatIntervalMin = (this[Keys.REMINDER_REPEAT_INTERVAL_MIN] ?: 5).coerceIn(1, 60),
        reminderSoundSource = runCatching {
            ReminderSoundSource.valueOf(this[Keys.REMINDER_SOUND_SOURCE] ?: ReminderSoundSource.BUILTIN_1.name)
        }.getOrDefault(ReminderSoundSource.BUILTIN_1),
        reminderCustomSoundUri = this[Keys.REMINDER_CUSTOM_SOUND_URI] ?: "",
        reminderMaxDurationSec = (this[Keys.REMINDER_MAX_DURATION_SEC] ?: 2).coerceIn(0, 60),
        reminderRespectNightMode = this[Keys.REMINDER_RESPECT_NIGHT_MODE] ?: true,
        reminderOnManualPauseEnabled = this[Keys.REMINDER_ON_MANUAL_PAUSE] ?: true,
        showListingReplyButton = this[Keys.SHOW_LISTING_REPLY_BUTTON] ?: false,
        fetchDetailsForTimeAndSeller = this[Keys.FETCH_DETAILS_FOR_TIME_SELLER] ?: false,
        timeDisplayMode = safeEnum(this[Keys.TIME_DISPLAY_MODE], TimeDisplayMode.SMART),
        collapsedFeedGroupIds = this[Keys.COLLAPSED_FEED_GROUPS]?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
    )

    private fun encodeList(items: List<String>): String = json.encodeToString(items)

    private fun decodeList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    private fun MutablePreferences.putNullableInt(key: Preferences.Key<Int>, value: Int?) {
        if (value == null) remove(key) else this[key] = value
    }

    private fun MutablePreferences.putNullableDouble(key: Preferences.Key<Double>, value: Double?) {
        if (value == null) remove(key) else this[key] = value
    }

    private fun MutablePreferences.putNullableLong(key: Preferences.Key<Long>, value: Long?) {
        if (value == null) remove(key) else this[key] = value
    }

    private fun MutablePreferences.putNullableString(key: Preferences.Key<String>, value: String?) {
        if (value == null) remove(key) else this[key] = value
    }

    private inline fun <reified T : Enum<T>> safeEnum(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return enumValues<T>().firstOrNull { it.name == raw } ?: fallback
    }

    private object Keys {
        val REQUIRED_MODEL_WORDS = stringPreferencesKey("filter_required_model_words")
        val STOP_WORDS = stringPreferencesKey("filter_stop_words")
        val PAUSED_STOP_WORDS = stringPreferencesKey("filter_paused_stop_words")
        val TRASHED_STOP_WORDS = stringPreferencesKey("filter_trashed_stop_words")
        val STOP_WORDS_MASTER = booleanPreferencesKey("filter_stop_words_master")
        val BLACKLIST_MASTER = booleanPreferencesKey("filter_blacklist_master")
        val WHITE_WORDS = stringPreferencesKey("filter_white_words")
        val WHITE_WORDS_MODE = stringPreferencesKey("filter_white_words_mode")
        val MIN_SELLER_RATING = doublePreferencesKey("filter_min_seller_rating")
        val MIN_SELLER_REVIEWS = intPreferencesKey("filter_min_seller_reviews")
        val SHOW_WITHOUT_REVIEWS = booleanPreferencesKey("filter_show_without_reviews")
        val MIN_ACCOUNT_AGE_MONTHS = intPreferencesKey("filter_min_account_age_months")
        val MAX_ACTIVE_LISTINGS = intPreferencesKey("filter_max_active_listings")
        val PRIVATE_SELLERS_ONLY = booleanPreferencesKey("filter_private_sellers_only")

        val RESPONSE_MODE = stringPreferencesKey("settings_response_mode")
        val FGS_MODE = stringPreferencesKey("settings_fgs_mode")
        val SCRAPE_ENGINE_MODE = stringPreferencesKey("settings_scrape_engine_mode")
        val MAX_FEED_LISTINGS = intPreferencesKey("settings_max_feed_listings")
        val SHOW_BLACKLISTED_IN_FEED = booleanPreferencesKey("settings_show_blacklisted_feed")
        val NIGHT_MODE_ENABLED = booleanPreferencesKey("settings_night_enabled")
        val NIGHT_START_HOUR = intPreferencesKey("settings_night_start_hour")
        val NIGHT_START_MINUTE = intPreferencesKey("settings_night_start_minute")
        val NIGHT_END_HOUR = intPreferencesKey("settings_night_end_hour")
        val NIGHT_END_MINUTE = intPreferencesKey("settings_night_end_minute")
        val NIGHT_BEHAVIOR = stringPreferencesKey("settings_night_behavior")
        val CHECK_INTERVAL_MIN = intPreferencesKey("settings_interval_min")
        val CHECK_INTERVAL_MAX = intPreferencesKey("settings_interval_max")
        val MAX_MESSAGES_PER_HOUR = intPreferencesKey("settings_max_msg_hour")
        val PROXY_TYPE = stringPreferencesKey("settings_proxy_type")
        val PROXY_HOST = stringPreferencesKey("settings_proxy_host")
        val PROXY_PORT = intPreferencesKey("settings_proxy_port")
        val PROXY_USER = stringPreferencesKey("settings_proxy_user")
        val PROXY_PASS = stringPreferencesKey("settings_proxy_pass")
        val THEME_MODE = stringPreferencesKey("settings_theme_mode")
        val LOG_FILE_URI = stringPreferencesKey("settings_log_file_uri")
        val LOG_FILE_NAME = stringPreferencesKey("settings_log_file_name")
        val TEMPLATE_ORDER_MODE = stringPreferencesKey("settings_template_order")
        val TEMPLATE_VARS_ENABLED = booleanPreferencesKey("settings_template_vars")
        val TEMPLATE_SYN_ENABLED = booleanPreferencesKey("settings_template_syn")
        val LAST_USED_TEMPLATE_ID = longPreferencesKey("settings_last_template_id")
        val LAST_SEQ_TEMPLATE_INDEX = intPreferencesKey("settings_last_seq_index")
        val WEBVIEW_AUTO_SEND = booleanPreferencesKey("settings_webview_autosend")
        val ASSIST_AUTO_SEND = booleanPreferencesKey("settings_assist_autosend")
        val PREFERRED_BROWSER_PKG = stringPreferencesKey("settings_preferred_browser_pkg")
        val NOTIF_SOUND = booleanPreferencesKey("settings_notif_sound")
        val NOTIF_VIBRATION = booleanPreferencesKey("settings_notif_vibration")
        val WAKE_SCREEN_ON_LISTING = booleanPreferencesKey("settings_wake_screen_listing")
        val SWIPE_ACTION_MODE = stringPreferencesKey("settings_swipe_action_mode")
        val REMINDER_REPEAT_ENABLED = booleanPreferencesKey("settings_reminder_repeat_enabled")
        val REMINDER_REPEAT_COUNT = intPreferencesKey("settings_reminder_repeat_count")
        val REMINDER_REPEAT_INTERVAL_MIN = intPreferencesKey("settings_reminder_repeat_interval_min")
        val REMINDER_SOUND_SOURCE = stringPreferencesKey("settings_reminder_sound_source")
        val REMINDER_CUSTOM_SOUND_URI = stringPreferencesKey("settings_reminder_custom_sound_uri")
        val REMINDER_MAX_DURATION_SEC = intPreferencesKey("settings_reminder_max_duration_sec")
        val REMINDER_RESPECT_NIGHT_MODE = booleanPreferencesKey("settings_reminder_respect_night_mode")
        val REMINDER_ON_MANUAL_PAUSE = booleanPreferencesKey("settings_reminder_on_manual_pause")
        val SHOW_LISTING_REPLY_BUTTON = booleanPreferencesKey("settings_show_listing_reply_button")
        val FETCH_DETAILS_FOR_TIME_SELLER = booleanPreferencesKey("settings_fetch_details_for_time_seller")
        val TIME_DISPLAY_MODE = stringPreferencesKey("settings_time_display_mode")
        val COLLAPSED_FEED_GROUPS = stringSetPreferencesKey("settings_collapsed_feed_groups")
    }
}
