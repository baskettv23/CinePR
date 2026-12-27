package com.cinepr.app.playback

import com.cinepr.app.AppContainer
import com.cinepr.app.ui.screens.playKey
import com.cinepr.core.AppSettings
import com.cinepr.core.MediaType
import com.cinepr.core.WatchEntry
import com.cinepr.core.getOrNull
import com.cinepr.core.tr
import com.cinepr.debrid.FileHint
import com.cinepr.debrid.ResolveState
import com.cinepr.metadata.TitleDetail
import com.cinepr.player.CastFace
import com.cinepr.player.PlayItem
import com.cinepr.player.TitleCard
import com.cinepr.player.PlaySession
import com.cinepr.player.PlayerSubtitle
import com.cinepr.sources.StreamItem
import com.cinepr.sources.StreamQuery
import com.cinepr.sources.StreamRanker
import com.cinepr.sources.StreamSort
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Qué se está viendo: una película, o un episodio de una serie. */
data class Watching(val detail: TitleDetail, val season: Int?, val episode: Int?) {
    val type: MediaType get() = detail.title.type
    val label: String get() = detail.title.name + if (season != null) " T$season E$episode" else ""
    val entry: WatchEntry get() = WatchEntry(playKey(type, detail.title.id, season, episode), detail.title, season, episode)
    val query: StreamQuery
        get() = StreamQuery(type, detail.title.name, detail.originalName, detail.title.year, detail.imdbId, detail.title.id, season, episode)

    fun hint(item: StreamItem) = FileHint(item.fileName, season, episode, item.fileIndex)
}

/** Convierte resultados de las fuentes en vídeos que el reproductor puede abrir. */
class PlaybackHelper(private val container: AppContainer) {
    /** Enlace directo si se puede ver ya; null si hay que esperar o si falla. Prueba en todos los servicios conectados. */
    suspend fun openIfReady(w: Watching, item: StreamItem, settings: AppSettings): String? {
        item.url?.let { return it }
        val magnet = item.magnet ?: return null
        for (service in container.debrid.resolvers(settings.preferredDebrid, settings.localTorrents)) {
            val end = withTimeoutOrNull(25_000) {
                service.resolve(magnet, w.hint(item), onlyReady = true).first { it !is ResolveState.Working }
            }
            if (end is ResolveState.Ready) return end.url
        }
        return null
    }

    suspend fun item(w: Watching, stream: StreamItem, url: String, settings: AppSettings): PlayItem {
        val language = settings.language.substringBefore('-')
        val own = language == "es" && ("Latino" in stream.tags || "Español" in stream.tags)
        val imdb = w.detail.imdbId
        // Con el audio ya en español no se pierde tiempo buscando subtítulos.
        val subtitles = if (!settings.autoSubtitles || own || imdb == null) emptyList() else withTimeoutOrNull(11_000) {
            container.subtitles.find(w.type, imdb, w.season, w.episode, language, stream.fileName ?: stream.title)
        }.orEmpty()
        return PlayItem(
            url = url,
            label = w.label,
            playKey = w.entry.playKey,
            headers = stream.headers,
            subtitles = subtitles.map { PlayerSubtitle(it.file.path, it.language, it.label) },
            ownLanguage = own,
            autoSubtitles = settings.autoSubtitles,
            card = card(w),
        )
    }

    private fun card(w: Watching): TitleCard {
        val d = w.detail
        val m = container.metadata
        val facts = listOfNotNull(d.title.year, d.runtime?.let { "${it / 60} h ${it % 60} min" }?.takeIf { w.season == null }, d.genres.take(2).joinToString(", ").ifBlank { null })
        return TitleCard(
            name = d.title.name,
            episode = w.season?.let { tr("T$it E${w.episode}", "S$it E${w.episode}") },
            facts = facts.joinToString("  ·  "),
            overview = d.title.overview.take(400),
            poster = m.image(d.title.poster, "w500"),
            backdrop = m.image(d.title.backdrop, "w1280"),
            cast = d.cast.take(5).map { CastFace(it.name, it.character.orEmpty(), m.image(it.profilePath, "w185")) },
        )
    }

    /** Todos los resultados, ordenados y con lo que TorBox ya tiene por delante. */
    suspend fun search(w: Watching, settings: AppSettings, quality: Int): List<StreamItem> {
        val all = mutableListOf<StreamItem>()
        withTimeoutOrNull(20_000) { container.sources.streams(w.query).collect { all += it.items } }
        return StreamRanker.arrange(all, StreamSort.BEST, quality, settings.maxSizeGb, language = settings.language, ready = if (container.directTorrents(settings)) emptySet() else ready(all), p2pRoom = container.torrentRoom(settings))
    }

    suspend fun ready(items: List<StreamItem>): Set<String> {
        val hashes = items.filter { !it.isDirect }.mapNotNull { it.infoHash }
        if (hashes.isEmpty()) return emptySet()
        return container.debrid.configured().flatMap { it.ready(hashes) }.toSet()
    }

    /** Siguiente episodio ya emitido: el próximo de la temporada o el primero de la siguiente. */
    suspend fun nextOf(w: Watching): Watching? {
        val season = w.season ?: return null
        val episode = w.episode ?: return null
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        suspend fun aired(s: Int) = container.metadata.season(w.detail.title.id, s).getOrNull().orEmpty()
            .filter { it.airDate.let { d -> !d.isNullOrBlank() && d <= today } }.map { it.number }
        aired(season).filter { it > episode }.minOrNull()?.let { return w.copy(episode = it) }
        // Los especiales (temporada 0) no continúan en la primera.
        val following = w.detail.seasons.map { it.number }.filter { it > season && season > 0 }.minOrNull() ?: return null
        return aired(following).minOrNull()?.let { w.copy(season = following, episode = it) }
    }
}

/** Sigue la reproducción de un título: cambia de enlace si falla y encadena los episodios. */
class TitleSession(
    private val container: AppContainer,
    private val settings: AppSettings,
    private var watching: Watching,
    private var candidates: List<StreamItem>,
    private var playing: StreamItem,
    override var current: PlayItem,
) : PlaySession {
    private class Prepared(val watching: Watching, val candidates: List<StreamItem>, val stream: StreamItem, val item: PlayItem)

    private val helper = container.playback
    private val tried = mutableSetOf(playing.key)
    private var following: Watching? = null
    private var prepared: Prepared? = null

    override val nextLabel: String? get() = following?.let { tr("T${it.season} E${it.episode}", "S${it.season} E${it.episode}") }

    init {
        lookAhead()
    }

    private fun lookAhead() {
        following = null
        prepared = null
        if (!settings.autoNext || watching.season == null) return
        val now = watching
        container.scope.launch {
            val next = helper.nextOf(now)
            if (watching == now) following = next
        }
    }

    override suspend fun alternative(): PlayItem? {
        if (!settings.autoFallback) return null
        repeat(MAX_TRIES) {
            val stream = candidates.firstOrNull { it.key !in tried } ?: return null
            tried += stream.key
            val url = helper.openIfReady(watching, stream, settings)
            if (url != null) {
                playing = stream
                return helper.item(watching, stream, url, settings).also { current = it }
            }
        }
        return null
    }

    override suspend fun prepareNext(): PlayItem? {
        val next = following ?: return null
        prepared?.let { if (it.watching == next) return it.item }
        // Se busca la misma calidad que se está viendo, para que no cambie entre episodios.
        val list = helper.search(next, settings, playing.quality.takeIf { it > 0 } ?: settings.quality)
        for (stream in list.take(MAX_TRIES)) {
            val url = helper.openIfReady(next, stream, settings) ?: continue
            val item = helper.item(next, stream, url, settings)
            prepared = Prepared(next, list, stream, item)
            return item
        }
        return null
    }

    override fun started(item: PlayItem) {
        val p = prepared?.takeIf { it.item === item }
        if (p != null) {
            watching = p.watching
            candidates = p.candidates
            playing = p.stream
            current = item
            tried.clear()
            tried += p.stream.key
            container.library.startWatching(watching.entry)
            lookAhead()
        }
    }

    private companion object {
        const val MAX_TRIES = 6
    }
}
