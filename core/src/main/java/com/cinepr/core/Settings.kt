package com.cinepr.core

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("cinepr_settings")

data class AppSettings(
    val theme: String = "flamboyan",
    val language: String = "es-MX",
    /** Resolución vertical preferida; 0 = la más alta. */
    val quality: Int = 1080,
    /** Tamaño máximo de una fuente en GB; 0 = sin límite. */
    val maxSizeGb: Int = 0,
    /** "torbox" o "realdebrid". */
    val preferredDebrid: String = "realdebrid",
    val cacheHours: Int = 24,
    val cacheMb: Int = 100,
    val animations: Boolean = true,
    val checkUpdates: Boolean = true,
)

class SettingsStore(private val context: Context) {
    val flow: Flow<AppSettings> = context.dataStore.data.map(::read)

    suspend fun current(): AppSettings = flow.first()

    suspend fun update(change: (AppSettings) -> AppSettings) {
        context.dataStore.edit { p ->
            val s = change(read(p))
            p[THEME] = s.theme
            p[LANGUAGE] = s.language
            p[QUALITY] = s.quality
            p[MAX_SIZE] = s.maxSizeGb
            p[DEBRID] = s.preferredDebrid
            p[CACHE_HOURS] = s.cacheHours
            p[CACHE_MB] = s.cacheMb
            p[ANIMATIONS] = s.animations
            p[CHECK_UPDATES] = s.checkUpdates
        }
    }

    private fun read(p: Preferences): AppSettings {
        val d = AppSettings()
        return AppSettings(
            theme = p[THEME] ?: d.theme,
            language = p[LANGUAGE] ?: d.language,
            quality = p[QUALITY] ?: d.quality,
            maxSizeGb = p[MAX_SIZE] ?: d.maxSizeGb,
            preferredDebrid = p[DEBRID] ?: d.preferredDebrid,
            cacheHours = p[CACHE_HOURS] ?: d.cacheHours,
            cacheMb = p[CACHE_MB] ?: d.cacheMb,
            animations = p[ANIMATIONS] ?: d.animations,
            checkUpdates = p[CHECK_UPDATES] ?: d.checkUpdates,
        )
    }

    private companion object {
        val THEME = stringPreferencesKey("theme")
        val LANGUAGE = stringPreferencesKey("language")
        val QUALITY = intPreferencesKey("quality")
        val MAX_SIZE = intPreferencesKey("max_size_gb")
        val DEBRID = stringPreferencesKey("preferred_debrid")
        val CACHE_HOURS = intPreferencesKey("cache_hours")
        val CACHE_MB = intPreferencesKey("cache_mb")
        val ANIMATIONS = booleanPreferencesKey("animations")
        val CHECK_UPDATES = booleanPreferencesKey("check_updates")
    }
}
