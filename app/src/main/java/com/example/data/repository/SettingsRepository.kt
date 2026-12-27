package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.common.BuiltInSearchEngines
import com.example.common.ExternalAppLaunchMode
import com.example.common.FullscreenOrientation
import com.example.common.GlobalUserAgentMode
import com.example.common.SearchEngine
import com.example.ui.theme.ThemeAccent
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "csci_settings")

data class BrowserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val themeAccent: ThemeAccent = ThemeAccent.JADE,
    val searchEngineId: String = "bing",
    val customSearchEngines: List<SearchEngine> = emptyList(),
    val customHomepage: String = "",
    val bottomAddressBar: Boolean = true,
    val forceDarkWeb: Boolean = false,
    val autoplayAllowed: Boolean = false,
    val fullscreenOrientation: FullscreenOrientation = FullscreenOrientation.LANDSCAPE,
    val externalAppLaunchMode: ExternalAppLaunchMode = ExternalAppLaunchMode.ASK,
    val mediaSnifferEnabled: Boolean = false,
    val archiveBookmarkBody: Boolean = false,
    val passwordVaultEnabled: Boolean = false,
    val downloadThreadCount: Int = 4,
    val downloadWifiOnly: Boolean = false,
    val appIconStyle: String = "jade",
    val floatingTranslateBall: Boolean = true,
    val pageZoomPercent: Int = 100,
    val edgeSwipeGestures: Boolean = false,
    val lowMemoryMode: Boolean = false,
    val blockThirdPartyCookies: Boolean = false,
    val clearCookiesOnIncognitoExit: Boolean = false,
    val httpsOnly: Boolean = false,
    val safeBrowsingEnabled: Boolean = true,
    val stripTrackingParamsOnShare: Boolean = true,
    val clearCacheOnExit: Boolean = false,
    val hapticFeedbackEnabled: Boolean = true,
    val globalUserAgentMode: GlobalUserAgentMode = GlobalUserAgentMode.DEFAULT,
    val customUserAgent: String = "",
    val deviceId: String = "",
    val readerTheme: String = "paper",
    val readerFontSizeSp: Int = 17,
    val hasCompletedOnboarding: Boolean = false
) {
    val activeSearchEngine: SearchEngine
        get() = BuiltInSearchEngines.findById(searchEngineId, customSearchEngines)
}

class SettingsRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val THEME_ACCENT = stringPreferencesKey("theme_accent")
        val SEARCH_ENGINE_ID = stringPreferencesKey("search_engine_id")
        val CUSTOM_ENGINES = stringPreferencesKey("custom_engines")
        val CUSTOM_HOMEPAGE = stringPreferencesKey("custom_homepage")
        val BOTTOM_ADDRESS_BAR = booleanPreferencesKey("bottom_address_bar")
        val FORCE_DARK_WEB = booleanPreferencesKey("force_dark_web")
        val AUTOPLAY_ALLOWED = booleanPreferencesKey("autoplay_allowed")
        val FULLSCREEN_ORIENTATION = stringPreferencesKey("fullscreen_orientation")
        val EXTERNAL_APP_LAUNCH_MODE = stringPreferencesKey("external_app_launch_mode")
        val MEDIA_SNIFFER_ENABLED = booleanPreferencesKey("media_sniffer_enabled")
        val ARCHIVE_BOOKMARK_BODY = booleanPreferencesKey("archive_bookmark_body")
        val PASSWORD_VAULT_ENABLED = booleanPreferencesKey("password_vault_enabled")
        val DOWNLOAD_THREAD_COUNT = intPreferencesKey("download_thread_count")
        val DOWNLOAD_WIFI_ONLY = booleanPreferencesKey("download_wifi_only")
        val APP_ICON_STYLE = stringPreferencesKey("app_icon_style")
        val FLOATING_TRANSLATE_BALL = booleanPreferencesKey("floating_translate_ball")
        val PAGE_ZOOM = intPreferencesKey("page_zoom")
        val EDGE_GESTURES = booleanPreferencesKey("edge_gestures")
        val LOW_MEMORY = booleanPreferencesKey("low_memory")
        val BLOCK_3P_COOKIES = booleanPreferencesKey("block_3p_cookies")
        val CLEAR_COOKIES_INCOGNITO = booleanPreferencesKey("clear_cookies_incognito")
        val HTTPS_ONLY = booleanPreferencesKey("https_only")
        val SAFE_BROWSING = booleanPreferencesKey("safe_browsing")
        val STRIP_TRACKING = booleanPreferencesKey("strip_tracking")
        val CLEAR_CACHE_EXIT = booleanPreferencesKey("clear_cache_exit")
        val HAPTIC_FEEDBACK = booleanPreferencesKey("haptic_feedback")
        val GLOBAL_UA_MODE = stringPreferencesKey("global_ua_mode")
        val CUSTOM_UA = stringPreferencesKey("custom_ua")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val READER_THEME = stringPreferencesKey("reader_theme")
        val READER_FONT_SIZE = intPreferencesKey("reader_font_size")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
    }

    val settings: Flow<BrowserSettings> = context.settingsDataStore.data.map { prefs ->
        val customEnginesRaw = prefs[Keys.CUSTOM_ENGINES]
        val customEngines = if (customEnginesRaw.isNullOrBlank()) {
            emptyList()
        } else {
            runCatching { json.decodeFromString<List<SearchEngine>>(customEnginesRaw) }.getOrDefault(emptyList())
        }
        BrowserSettings(
            themeMode = ThemeMode.fromId(prefs[Keys.THEME_MODE]),
            themeAccent = ThemeAccent.fromId(prefs[Keys.THEME_ACCENT]),
            searchEngineId = prefs[Keys.SEARCH_ENGINE_ID] ?: "bing",
            customSearchEngines = customEngines,
            customHomepage = prefs[Keys.CUSTOM_HOMEPAGE] ?: "",
            bottomAddressBar = prefs[Keys.BOTTOM_ADDRESS_BAR] ?: true,
            forceDarkWeb = prefs[Keys.FORCE_DARK_WEB] ?: false,
            autoplayAllowed = prefs[Keys.AUTOPLAY_ALLOWED] ?: false,
            fullscreenOrientation = FullscreenOrientation.fromId(prefs[Keys.FULLSCREEN_ORIENTATION]),
            externalAppLaunchMode = ExternalAppLaunchMode.fromId(prefs[Keys.EXTERNAL_APP_LAUNCH_MODE]),
            mediaSnifferEnabled = prefs[Keys.MEDIA_SNIFFER_ENABLED] ?: false,
            archiveBookmarkBody = prefs[Keys.ARCHIVE_BOOKMARK_BODY] ?: false,
            passwordVaultEnabled = prefs[Keys.PASSWORD_VAULT_ENABLED] ?: false,
            downloadThreadCount = (prefs[Keys.DOWNLOAD_THREAD_COUNT] ?: 4).coerceIn(1, 8),
            downloadWifiOnly = prefs[Keys.DOWNLOAD_WIFI_ONLY] ?: false,
            appIconStyle = prefs[Keys.APP_ICON_STYLE] ?: "jade",
            floatingTranslateBall = prefs[Keys.FLOATING_TRANSLATE_BALL] ?: true,
            pageZoomPercent = (prefs[Keys.PAGE_ZOOM] ?: 100).coerceIn(50, 200),
            edgeSwipeGestures = prefs[Keys.EDGE_GESTURES] ?: false,
            lowMemoryMode = prefs[Keys.LOW_MEMORY] ?: false,
            blockThirdPartyCookies = prefs[Keys.BLOCK_3P_COOKIES] ?: false,
            clearCookiesOnIncognitoExit = prefs[Keys.CLEAR_COOKIES_INCOGNITO] ?: false,
            httpsOnly = prefs[Keys.HTTPS_ONLY] ?: false,
            safeBrowsingEnabled = prefs[Keys.SAFE_BROWSING] ?: true,
            stripTrackingParamsOnShare = prefs[Keys.STRIP_TRACKING] ?: true,
            clearCacheOnExit = prefs[Keys.CLEAR_CACHE_EXIT] ?: false,
            hapticFeedbackEnabled = prefs[Keys.HAPTIC_FEEDBACK] ?: true,
            globalUserAgentMode = GlobalUserAgentMode.fromId(prefs[Keys.GLOBAL_UA_MODE]),
            customUserAgent = prefs[Keys.CUSTOM_UA] ?: "",
            deviceId = prefs[Keys.DEVICE_ID] ?: "",
            readerTheme = prefs[Keys.READER_THEME] ?: "paper",
            readerFontSizeSp = (prefs[Keys.READER_FONT_SIZE] ?: 17).coerceIn(12, 28),
            hasCompletedOnboarding = prefs[Keys.ONBOARDING_DONE] ?: false
        )
    }

    suspend fun ensureDeviceId(): String {
        var resolved = ""
        context.settingsDataStore.edit { prefs ->
            val current = prefs[Keys.DEVICE_ID]
            if (current.isNullOrBlank()) {
                val created = UUID.randomUUID().toString()
                prefs[Keys.DEVICE_ID] = created
                resolved = created
            } else {
                resolved = current
            }
        }
        return resolved
    }

    suspend fun update(transform: (BrowserSettings) -> BrowserSettings) {
        context.settingsDataStore.edit { prefs ->
            val current = BrowserSettings(
                themeMode = ThemeMode.fromId(prefs[Keys.THEME_MODE]),
                themeAccent = ThemeAccent.fromId(prefs[Keys.THEME_ACCENT]),
                searchEngineId = prefs[Keys.SEARCH_ENGINE_ID] ?: "bing",
                customSearchEngines = prefs[Keys.CUSTOM_ENGINES]?.let {
                    runCatching { json.decodeFromString<List<SearchEngine>>(it) }.getOrDefault(emptyList())
                } ?: emptyList(),
                customHomepage = prefs[Keys.CUSTOM_HOMEPAGE] ?: "",
                bottomAddressBar = prefs[Keys.BOTTOM_ADDRESS_BAR] ?: true,
                forceDarkWeb = prefs[Keys.FORCE_DARK_WEB] ?: false,
                autoplayAllowed = prefs[Keys.AUTOPLAY_ALLOWED] ?: false,
                fullscreenOrientation = FullscreenOrientation.fromId(prefs[Keys.FULLSCREEN_ORIENTATION]),
                pageZoomPercent = (prefs[Keys.PAGE_ZOOM] ?: 100).coerceIn(50, 200),
                edgeSwipeGestures = prefs[Keys.EDGE_GESTURES] ?: false,
                lowMemoryMode = prefs[Keys.LOW_MEMORY] ?: false,
                blockThirdPartyCookies = prefs[Keys.BLOCK_3P_COOKIES] ?: false,
                clearCookiesOnIncognitoExit = prefs[Keys.CLEAR_COOKIES_INCOGNITO] ?: false,
                httpsOnly = prefs[Keys.HTTPS_ONLY] ?: false,
                safeBrowsingEnabled = prefs[Keys.SAFE_BROWSING] ?: true,
                stripTrackingParamsOnShare = prefs[Keys.STRIP_TRACKING] ?: true,
                clearCacheOnExit = prefs[Keys.CLEAR_CACHE_EXIT] ?: false,
                hapticFeedbackEnabled = prefs[Keys.HAPTIC_FEEDBACK] ?: true,
                globalUserAgentMode = GlobalUserAgentMode.fromId(prefs[Keys.GLOBAL_UA_MODE]),
                customUserAgent = prefs[Keys.CUSTOM_UA] ?: "",
                deviceId = prefs[Keys.DEVICE_ID] ?: "",
                readerTheme = prefs[Keys.READER_THEME] ?: "paper",
                readerFontSizeSp = (prefs[Keys.READER_FONT_SIZE] ?: 17).coerceIn(12, 28),
                hasCompletedOnboarding = prefs[Keys.ONBOARDING_DONE] ?: false
            )
            val next = transform(current)
            prefs[Keys.THEME_MODE] = next.themeMode.id
            prefs[Keys.THEME_ACCENT] = next.themeAccent.id
            prefs[Keys.SEARCH_ENGINE_ID] = next.searchEngineId
            prefs[Keys.CUSTOM_ENGINES] = json.encodeToString(next.customSearchEngines)
            prefs[Keys.CUSTOM_HOMEPAGE] = next.customHomepage
            prefs[Keys.BOTTOM_ADDRESS_BAR] = next.bottomAddressBar
            prefs[Keys.FORCE_DARK_WEB] = next.forceDarkWeb
            prefs[Keys.AUTOPLAY_ALLOWED] = next.autoplayAllowed
            prefs[Keys.FULLSCREEN_ORIENTATION] = next.fullscreenOrientation.id
            prefs[Keys.EXTERNAL_APP_LAUNCH_MODE] = next.externalAppLaunchMode.id
            prefs[Keys.MEDIA_SNIFFER_ENABLED] = next.mediaSnifferEnabled
            prefs[Keys.ARCHIVE_BOOKMARK_BODY] = next.archiveBookmarkBody
            prefs[Keys.PASSWORD_VAULT_ENABLED] = next.passwordVaultEnabled
            prefs[Keys.DOWNLOAD_THREAD_COUNT] = next.downloadThreadCount.coerceIn(1, 8)
            prefs[Keys.DOWNLOAD_WIFI_ONLY] = next.downloadWifiOnly
            prefs[Keys.APP_ICON_STYLE] = next.appIconStyle
            prefs[Keys.FLOATING_TRANSLATE_BALL] = next.floatingTranslateBall
            prefs[Keys.PAGE_ZOOM] = next.pageZoomPercent.coerceIn(50, 200)
            prefs[Keys.EDGE_GESTURES] = next.edgeSwipeGestures
            prefs[Keys.LOW_MEMORY] = next.lowMemoryMode
            prefs[Keys.BLOCK_3P_COOKIES] = next.blockThirdPartyCookies
            prefs[Keys.CLEAR_COOKIES_INCOGNITO] = next.clearCookiesOnIncognitoExit
            prefs[Keys.HTTPS_ONLY] = next.httpsOnly
            prefs[Keys.SAFE_BROWSING] = next.safeBrowsingEnabled
            prefs[Keys.STRIP_TRACKING] = next.stripTrackingParamsOnShare
            prefs[Keys.CLEAR_CACHE_EXIT] = next.clearCacheOnExit
            prefs[Keys.HAPTIC_FEEDBACK] = next.hapticFeedbackEnabled
            prefs[Keys.GLOBAL_UA_MODE] = next.globalUserAgentMode.id
            prefs[Keys.CUSTOM_UA] = next.customUserAgent
            prefs[Keys.READER_THEME] = next.readerTheme
            prefs[Keys.READER_FONT_SIZE] = next.readerFontSizeSp.coerceIn(12, 28)
            prefs[Keys.ONBOARDING_DONE] = next.hasCompletedOnboarding
        }
    }
}
