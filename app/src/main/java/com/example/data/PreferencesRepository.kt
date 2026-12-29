package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dellTechDataStore by preferencesDataStore(name = "delltech_preferences")

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

data class AppPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val desktopMode: Boolean = false,
    val fullScreenMode: Boolean = false,
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DESKTOP_MODE = booleanPreferencesKey("desktop_mode")
        val FULL_SCREEN_MODE = booleanPreferencesKey("full_screen_mode")
    }

    val preferences: Flow<AppPreferences> = context.dellTechDataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(androidx.datastore.preferences.core.emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val themeName = prefs[Keys.THEME_MODE]
            val themeMode = ThemeMode.entries.firstOrNull { it.name == themeName } ?: ThemeMode.SYSTEM
            AppPreferences(
                themeMode = themeMode,
                desktopMode = prefs[Keys.DESKTOP_MODE] ?: false,
                fullScreenMode = prefs[Keys.FULL_SCREEN_MODE] ?: false,
            )
        }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dellTechDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
        }
    }

    suspend fun setDesktopMode(enabled: Boolean) {
        context.dellTechDataStore.edit { prefs ->
            prefs[Keys.DESKTOP_MODE] = enabled
        }
    }

    suspend fun setFullScreenMode(enabled: Boolean) {
        context.dellTechDataStore.edit { prefs ->
            prefs[Keys.FULL_SCREEN_MODE] = enabled
        }
    }
}
