package com.cinepr.app

import android.app.Application
import android.net.Uri
import com.cinepr.app.playback.PlaybackHelper
import com.cinepr.core.AppSettings
import com.cinepr.core.Lang
import com.cinepr.core.Library
import com.cinepr.core.Network
import com.cinepr.core.Profile
import com.cinepr.core.Profiles
import com.cinepr.app.cinema.CinemaStore
import com.cinepr.app.collections.CollectionsStore
import com.cinepr.core.SecureFile
import com.cinepr.core.SecureStore
import com.cinepr.core.SettingsStore
import com.cinepr.debrid.DebridManager
import com.cinepr.metadata.BuildKeys
import com.cinepr.metadata.MetadataRepository
import com.cinepr.sources.SourceRepository
import com.cinepr.sources.SubtitleRepository
import com.cinepr.sources.sports.Scoreboard
import com.cinepr.sources.sports.SportsRepository
import com.cinepr.torrent.LocalTorrents
import com.cinepr.updater.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking

class CineApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** Dependencias de la app, creadas a mano: son pocas y así el arranque se lee de arriba abajo. */
class AppContainer(app: Application) {
    val settings = SettingsStore(app)

    /** Se lee una vez al arrancar porque el tamaño de la caché y el idioma se necesitan antes de dibujar nada. */
    val initial: AppSettings = runBlocking { settings.current() }

    /** Al día con los ajustes, para quien no los tiene a mano. */
    @Volatile
    var cinemaMode = initial.cinemaMode

    init {
        Lang.tag = initial.language
        Network.metadataTtlHours = initial.cacheHours
    }

    val secure = SecureStore(app)
    private val http = Network.baseClient()
    val metadata = MetadataRepository(
        secure = secure,
        buildKeys = BuildKeys(BuildConfig.TMDB_API_KEY, BuildConfig.OMDB_API_KEY),
        client = Network.metadataClient(app, http, initial.cacheMb),
        tmdbBaseUrl = BuildConfig.TMDB_BASE_URL,
        imageBaseUrl = BuildConfig.TMDB_IMAGE_URL,
    )
    private val torrents = LocalTorrents(app)
    val debrid = DebridManager(secure, http, torrents, BuildConfig.TORBOX_URL)

    /** Espacio para un torrent si se va a reproducir con la propia conexión; null si lo hace un servicio. */
    fun torrentRoom(s: AppSettings): Long? = if (directTorrents(s)) torrents.room() else null

    /** Los torrents se bajan con la conexión propia, sin pasar por ningún servicio. */
    fun directTorrents(s: AppSettings): Boolean = debrid.usesOwn(s.preferredDebrid, s.localTorrents)
    val sources = SourceRepository(secure, http, BuildConfig.DIRECTORY_URL.split(" "))
    val sports = SportsRepository(secure, http, SecureFile(app, "canales"))
    val collections = CollectionsStore(app, http)
    val scoreboard = Scoreboard(http, BuildConfig.SPORTS_URL)
    val subtitles = SubtitleRepository(http, sources, app.cacheDir)
    val profiles = Profiles.get(app)
    val library = Library.get(app)
    val playback = PlaybackHelper(this)

    /** Trabajo que debe sobrevivir a una pantalla, como preparar el siguiente episodio. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val updater = Updater(app, http, BuildConfig.GITHUB_REPO, BuildConfig.VERSION_NAME)

    val cinema = CinemaStore(app, http, metadata, BuildConfig.CINEMA_URL, scope)

    private val refreshState = MutableStateFlow(0)

    /** Cambia cada vez que hay que volver a pedir los metadatos (actualizar, clave nueva, otro idioma). */
    val refreshTick: StateFlow<Int> = refreshState.asStateFlow()

    fun reloadMetadata() = refreshState.update { it + 1 }

    /** Enlace cinepr:// con el que se abrió la app, pendiente de atender. */
    val pendingLink = MutableStateFlow<Uri?>(null)

    init {
        metadata.kids = profiles.current.kids
    }

    fun switchProfile(p: Profile) {
        profiles.select(p.id)
        library.switchTo(p.id)
        metadata.kids = p.kids
        reloadMetadata()
    }
}
