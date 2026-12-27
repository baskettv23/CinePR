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
    /** Al terminar un episodio, pone el siguiente. */
    val autoNext: Boolean = true,
    /** Si un enlace falla, prueba con otro resultado. */
    val autoFallback: Boolean = true,
    /** Subtítulos en el idioma de la app cuando el audio está en otro. */
    val autoSubtitles: Boolean = true,
    /** Pósters de BetterPosters, con género y nota. */
    val richPosters: Boolean = true,
    /** Notificación cuando se estrena algo de Mi lista. */
    val releaseAlerts: Boolean = false,
    /** Reproducir torrents con la propia conexión cuando no hay servicio debrid. */
    val localTorrents: Boolean = false,
    /** Fondo de la app con imágenes que van cambiando. */
    val posterBackground: Boolean = true,
    /** Marquesina al abrir la app, y su sonido. */
    val intro: Boolean = true,
    val introSound: Boolean = true,
    /** En Navidad, Reyes y Halloween, su propia entrada. */
    val seasonalIntro: Boolean = true,
    /** Telón y título antes de cada película. */
    val cinemaMode: Boolean = true,
    /** Póster, reparto y hora de acabar cuando se queda en pausa. */
    val pauseCard: Boolean = true,
    /** En Deportes, el partido destacado se ve sin sonido antes de abrirlo. */
    val sportsPreview: Boolean = true,
    /** Fichas con los colores del póster y la imagen en movimiento. */
    val livingDetails: Boolean = true,
    /** Escenas a pantalla completa tras un rato sin tocar nada. */
    val screensaver: Boolean = true,
    /** Posiciones en las listas de [SubtitleLook]. */
    val subtitleSize: Int = 1,
    val subtitleColor: Int = 0,
    val subtitleBox: Int = 0,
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
            p[AUTO_NEXT] = s.autoNext
            p[AUTO_FALLBACK] = s.autoFallback
            p[AUTO_SUBS] = s.autoSubtitles
            p[RICH_POSTERS] = s.richPosters
            p[RELEASE_ALERTS] = s.releaseAlerts
            p[LOCAL_TORRENTS] = s.localTorrents
            p[POSTER_BACKGROUND] = s.posterBackground
            p[INTRO] = s.intro
            p[INTRO_SOUND] = s.introSound
            p[SCREENSAVER] = s.screensaver
            p[SEASONAL_INTRO] = s.seasonalIntro
            p[CINEMA_MODE] = s.cinemaMode
            p[LIVING_DETAILS] = s.livingDetails
            p[PAUSE_CARD] = s.pauseCard
            p[SPORTS_PREVIEW] = s.sportsPreview
            p[SUB_SIZE] = s.subtitleSize
            p[SUB_COLOR] = s.subtitleColor
            p[SUB_BOX] = s.subtitleBox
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
            autoNext = p[AUTO_NEXT] ?: d.autoNext,
            autoFallback = p[AUTO_FALLBACK] ?: d.autoFallback,
            autoSubtitles = p[AUTO_SUBS] ?: d.autoSubtitles,
            richPosters = p[RICH_POSTERS] ?: d.richPosters,
            releaseAlerts = p[RELEASE_ALERTS] ?: d.releaseAlerts,
            localTorrents = p[LOCAL_TORRENTS] ?: d.localTorrents,
            posterBackground = p[POSTER_BACKGROUND] ?: d.posterBackground,
            intro = p[INTRO] ?: d.intro,
            introSound = p[INTRO_SOUND] ?: d.introSound,
            screensaver = p[SCREENSAVER] ?: d.screensaver,
            seasonalIntro = p[SEASONAL_INTRO] ?: d.seasonalIntro,
            cinemaMode = p[CINEMA_MODE] ?: d.cinemaMode,
            livingDetails = p[LIVING_DETAILS] ?: d.livingDetails,
            pauseCard = p[PAUSE_CARD] ?: d.pauseCard,
            sportsPreview = p[SPORTS_PREVIEW] ?: d.sportsPreview,
            subtitleSize = p[SUB_SIZE] ?: d.subtitleSize,
            subtitleColor = p[SUB_COLOR] ?: d.subtitleColor,
            subtitleBox = p[SUB_BOX] ?: d.subtitleBox,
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
        val AUTO_NEXT = booleanPreferencesKey("auto_next")
        val AUTO_FALLBACK = booleanPreferencesKey("auto_fallback")
        val AUTO_SUBS = booleanPreferencesKey("auto_subtitles")
        val SUB_SIZE = intPreferencesKey("subtitle_size")
        val SUB_COLOR = intPreferencesKey("subtitle_color")
        val SUB_BOX = intPreferencesKey("subtitle_box")
        val POSTER_BACKGROUND = booleanPreferencesKey("poster_background")
        val INTRO = booleanPreferencesKey("intro")
        val INTRO_SOUND = booleanPreferencesKey("intro_sound")
        val SEASONAL_INTRO = booleanPreferencesKey("seasonal_intro")
        val CINEMA_MODE = booleanPreferencesKey("cinema_mode")
        val LIVING_DETAILS = booleanPreferencesKey("living_details")
        val PAUSE_CARD = booleanPreferencesKey("pause_card")
        val SPORTS_PREVIEW = booleanPreferencesKey("sports_preview")
        val SCREENSAVER = booleanPreferencesKey("screensaver")
        val LOCAL_TORRENTS = booleanPreferencesKey("local_torrents")
        val RELEASE_ALERTS = booleanPreferencesKey("release_alerts")
        val RICH_POSTERS = booleanPreferencesKey("rich_posters")
    }
}
