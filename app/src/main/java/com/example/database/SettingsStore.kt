package com.example.database

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.models.AppSettings
import com.example.models.DnsPreset
import com.example.models.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.jicSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "jic_settings"
)

class SettingsStore(private val context: Context) {

    val settingsFlow: Flow<AppSettings> = context.jicSettingsDataStore.data.map { prefs ->
        val themeStr = prefs[KEY_THEME_MODE] ?: ThemeMode.DARK.name
        val themeMode = runCatching { ThemeMode.valueOf(themeStr) }.getOrDefault(ThemeMode.DARK)
        val dnsStr = prefs[KEY_DNS_PRESET] ?: DnsPreset.CLOUDFLARE.name
        val dnsPreset = runCatching { DnsPreset.valueOf(dnsStr) }.getOrDefault(DnsPreset.CLOUDFLARE)
        AppSettings(
            apiBaseUrl = prefs[KEY_API_BASE_URL] ?: BuildConfig.DEFAULT_API_BASE_URL,
            wsBaseUrl = prefs[KEY_WS_BASE_URL] ?: BuildConfig.DEFAULT_WS_BASE_URL,
            stunHost = prefs[KEY_STUN_HOST] ?: BuildConfig.DEFAULT_STUN_HOST,
            stunPort = prefs[KEY_STUN_PORT] ?: BuildConfig.DEFAULT_STUN_PORT,
            themeMode = themeMode,
            notificationsEnabled = prefs[KEY_NOTIFICATIONS] ?: true,
            autoReconnect = prefs[KEY_AUTO_RECONNECT] ?: true,
            connectionTimeoutSeconds = prefs[KEY_TIMEOUT_SEC] ?: 30,
            maxDataLimitMb = prefs[KEY_MAX_DATA_MB] ?: 0L,
            maxDurationMinutes = prefs[KEY_MAX_DURATION_MIN] ?: 0,
            allowTrustedAutoApprove = prefs[KEY_TRUSTED_AUTO] ?: false,
            onboardingCompleted = prefs[KEY_ONBOARDING_DONE] ?: false,
            dnsPreset = dnsPreset,
            lowLatencyMode = prefs[KEY_LOW_LATENCY] ?: true
        )
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.jicSettingsDataStore.edit { prefs ->
            val currentTheme = runCatching {
                ThemeMode.valueOf(prefs[KEY_THEME_MODE] ?: ThemeMode.DARK.name)
            }.getOrDefault(ThemeMode.DARK)
            val currentDns = runCatching {
                DnsPreset.valueOf(prefs[KEY_DNS_PRESET] ?: DnsPreset.CLOUDFLARE.name)
            }.getOrDefault(DnsPreset.CLOUDFLARE)
            val current = AppSettings(
                apiBaseUrl = prefs[KEY_API_BASE_URL] ?: BuildConfig.DEFAULT_API_BASE_URL,
                wsBaseUrl = prefs[KEY_WS_BASE_URL] ?: BuildConfig.DEFAULT_WS_BASE_URL,
                stunHost = prefs[KEY_STUN_HOST] ?: BuildConfig.DEFAULT_STUN_HOST,
                stunPort = prefs[KEY_STUN_PORT] ?: BuildConfig.DEFAULT_STUN_PORT,
                themeMode = currentTheme,
                notificationsEnabled = prefs[KEY_NOTIFICATIONS] ?: true,
                autoReconnect = prefs[KEY_AUTO_RECONNECT] ?: true,
                connectionTimeoutSeconds = prefs[KEY_TIMEOUT_SEC] ?: 30,
                maxDataLimitMb = prefs[KEY_MAX_DATA_MB] ?: 0L,
                maxDurationMinutes = prefs[KEY_MAX_DURATION_MIN] ?: 0,
                allowTrustedAutoApprove = prefs[KEY_TRUSTED_AUTO] ?: false,
                onboardingCompleted = prefs[KEY_ONBOARDING_DONE] ?: false,
                dnsPreset = currentDns,
                lowLatencyMode = prefs[KEY_LOW_LATENCY] ?: true
            )
            val updated = transform(current)
            prefs[KEY_API_BASE_URL] = updated.apiBaseUrl.trim()
            prefs[KEY_WS_BASE_URL] = updated.wsBaseUrl.trim()
            prefs[KEY_STUN_HOST] = updated.stunHost.trim()
            prefs[KEY_STUN_PORT] = updated.stunPort
            prefs[KEY_THEME_MODE] = updated.themeMode.name
            prefs[KEY_NOTIFICATIONS] = updated.notificationsEnabled
            prefs[KEY_AUTO_RECONNECT] = updated.autoReconnect
            prefs[KEY_TIMEOUT_SEC] = updated.connectionTimeoutSeconds
            prefs[KEY_MAX_DATA_MB] = updated.maxDataLimitMb
            prefs[KEY_MAX_DURATION_MIN] = updated.maxDurationMinutes
            prefs[KEY_TRUSTED_AUTO] = updated.allowTrustedAutoApprove
            prefs[KEY_ONBOARDING_DONE] = updated.onboardingCompleted
            prefs[KEY_DNS_PRESET] = updated.dnsPreset.name
            prefs[KEY_LOW_LATENCY] = updated.lowLatencyMode
        }
    }

    companion object {
        private val KEY_API_BASE_URL = stringPreferencesKey("api_base_url")
        private val KEY_WS_BASE_URL = stringPreferencesKey("ws_base_url")
        private val KEY_STUN_HOST = stringPreferencesKey("stun_host")
        private val KEY_STUN_PORT = intPreferencesKey("stun_port")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        private val KEY_AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        private val KEY_TIMEOUT_SEC = intPreferencesKey("connection_timeout_sec")
        private val KEY_MAX_DATA_MB = longPreferencesKey("max_data_limit_mb")
        private val KEY_MAX_DURATION_MIN = intPreferencesKey("max_duration_min")
        private val KEY_TRUSTED_AUTO = booleanPreferencesKey("trusted_auto_approve")
        private val KEY_ONBOARDING_DONE = booleanPreferencesKey("onboarding_completed")
        private val KEY_DNS_PRESET = stringPreferencesKey("dns_preset")
        private val KEY_LOW_LATENCY = booleanPreferencesKey("low_latency_mode")
    }
}
