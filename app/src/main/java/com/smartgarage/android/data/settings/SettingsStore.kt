package com.smartgarage.android.data.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.smartgarage.android.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

val Context.dataStore by preferencesDataStore(name = "smartgarage_settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val backendUrl: String,
    val themeMode: ThemeMode,
)

/** Per-device preferences. Backend URL defaults to the build-time value. */
class SettingsStore(private val context: Context) {

    private object Keys {
        val BACKEND_URL = stringPreferencesKey("backend_url")
        val THEME = stringPreferencesKey("theme_mode")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            backendUrl = prefs[Keys.BACKEND_URL]?.takeIf { it.isNotBlank() } ?: BuildConfig.BACKEND_BASE_URL,
            themeMode = prefs[Keys.THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
        )
    }

    suspend fun currentBackendUrl(): String = readString(Keys.BACKEND_URL) ?: BuildConfig.BACKEND_BASE_URL

    suspend fun setBackendUrl(url: String) {
        context.dataStore.edit { it[Keys.BACKEND_URL] = url.trim() }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME] = mode.name }
    }

    private suspend fun readString(key: Preferences.Key<String>): String? =
        context.dataStore.data.first()[key]
}
