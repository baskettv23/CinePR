package com.cinepr.app.cinema

import android.content.Context
import com.cinepr.core.Lang
import com.cinepr.core.Network
import com.cinepr.core.Outcome
import com.cinepr.core.UserFacingException
import com.cinepr.core.getOrNull
import com.cinepr.core.outcome
import com.cinepr.core.tr
import com.cinepr.metadata.CinemaData
import com.cinepr.metadata.CinemaEntry
import com.cinepr.metadata.CinemaFilm
import com.cinepr.metadata.CinemaReader
import com.cinepr.metadata.MetadataRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File

data class CinemaState(val data: CinemaData = CinemaData(), val loading: Boolean = false, val error: String? = null)

/** Cartelera de un cine, leída de su web. Se guarda para no pedirla a cada rato. */
class CinemaStore(context: Context, private val http: OkHttpClient, private val metadata: MetadataRepository, private val base: String, private val scope: CoroutineScope) {
    private val file = File(context.filesDir, "cine.json")
    private val lock = Mutex()
    private val _state = MutableStateFlow(CinemaState())
    val state = _state.asStateFlow()

    /** La página del cine, para abrirla en el navegador. */
    val page: String get() = base + "home/"

    init {
        scope.launch(Dispatchers.IO) { lock.withLock { read() } }
    }

    private var opened = false

    private fun read() {
        if (opened) return
        opened = true
        runCatching { if (file.exists()) _state.value = CinemaState(Network.json.decodeFromString(CinemaData.serializer(), file.readText())) }
    }

    /** Sigue aunque se salga de la pantalla: a medias no serviría. */
    fun load(force: Boolean = false) {
        scope.launch { refresh(force) }
    }

    private suspend fun refresh(force: Boolean) = lock.withLock {
        withContext(Dispatchers.IO) {
            read()
            val now = System.currentTimeMillis()
            val old = _state.value.data
            val fresh = now - old.updatedAt < BOARD_MS && old.films.values.all { it.language == Lang.tag }
            if (fresh && !force) return@withContext
            _state.update { it.copy(loading = true, error = null) }
            val r = outcome {
                val board = CinemaReader.board(Network.getText(http, base + "showtimes/", AGENT), base)
                if (board.days.isEmpty() && board.soon.isEmpty()) throw UserFacingException(tr("La página del cine no trae películas ahora mismo", "The theater's page has no movies right now"))
                board
            }
            when (r) {
                is Outcome.Err -> _state.update { it.copy(loading = false, error = r.message) }
                is Outcome.Ok -> {
                    val slugs = (r.value.days.flatMap { d -> d.rows.map { it.slug to it.name } } + r.value.soon.map { it.slug to it.name }).distinctBy { it.first }
                    val keep = slugs.mapNotNull { (s, _) -> old.films[s]?.let { s to it } }.toMap()
                    _state.update { it.copy(data = CinemaData(r.value, keep, now)) }
                    fill(slugs, now)
                    _state.update { it.copy(loading = false) }
                    runCatching { file.writeText(Network.json.encodeToString(CinemaData.serializer(), _state.value.data)) }
                }
            }
        }
    }

    /** Una página por película, de tres en tres para no cargar la web del cine. */
    private suspend fun fill(slugs: List<Pair<String, String>>, now: Long) = coroutineScope {
        val gate = Semaphore(3)
        slugs.forEach { (slug, name) ->
            launch {
                gate.withPermit {
                    val old = _state.value.data.films[slug]
                    val recent = old != null && now - old.readAt < FILM_MS
                    if (recent && old?.language == Lang.tag && old.title != null) return@withPermit
                    val film = if (recent) old!!.film else outcome { CinemaReader.film(Network.getText(http, base + "movie/$slug/", AGENT), slug) }.getOrNull()
                    val known = film ?: old?.film ?: CinemaFilm(slug, name)
                    val entry = CinemaEntry(known, metadata.match(known) ?: old?.title, Lang.tag, if (film == null) 0 else if (recent) old!!.readAt else now)
                    _state.update { s -> s.copy(data = s.data.copy(films = s.data.films + (slug to entry))) }
                }
            }
        }
    }

    private companion object {
        const val BOARD_MS = 3 * 3_600_000L
        const val FILM_MS = 3 * 86_400_000L
        val AGENT = mapOf("User-Agent" to "CinePR (Android)")
    }
}
