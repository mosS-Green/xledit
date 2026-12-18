package com.xledit.app.data.storage

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.xledit.app.domain.model.AppSettings
import com.xledit.app.domain.model.ThemePreference
import com.xledit.app.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "xledit_settings")

class SettingsStore(private val context: Context) : SettingsRepository {
    private object Keys {
        val THEME = stringPreferencesKey("theme")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val CSV_BOM = booleanPreferencesKey("csv_utf8_bom_default")
    }

    override fun observeSettings(): Flow<AppSettings> =
        context.settingsDataStore.data
            .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
            .map { prefs ->
                val themeName = prefs[Keys.THEME] ?: ThemePreference.SYSTEM.name
                val theme = runCatching { ThemePreference.valueOf(themeName) }
                    .getOrDefault(ThemePreference.SYSTEM)
                AppSettings(
                    theme = theme,
                    dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: true,
                    csvUtf8BomDefault = prefs[Keys.CSV_BOM] ?: true
                )
            }

    override suspend fun setTheme(theme: ThemePreference) {
        context.settingsDataStore.edit { it[Keys.THEME] = theme.name }
    }

    override suspend fun setDynamicColor(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    override suspend fun setCsvUtf8BomDefault(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.CSV_BOM] = enabled }
    }
}
