package com.cinepr.app.playback

import com.cinepr.app.AppContainer
import com.cinepr.core.LibraryData
import com.cinepr.core.WatchEntry
import com.cinepr.core.getOrNull
import com.cinepr.core.tr

/** Lo que toca seguir viendo: lo que quedó a medias o, si se acabó un episodio, el siguiente. */
object Continue {
    /** Lo último de cada título, sin las películas ya terminadas. */
    fun candidates(d: LibraryData): List<WatchEntry> =
        d.watching.sortedByDescending { it.updatedAt }.distinctBy { it.title.key }.filter { it.season != null || it.playKey !in d.seen }

    /** Lo que se sabe sin consultar nada: si lo último está a medias, es eso. */
    fun instant(d: LibraryData): WatchEntry? = candidates(d).firstOrNull()?.takeIf { it.playKey !in d.seen }

    suspend fun find(container: AppContainer, d: LibraryData): WatchEntry? {
        for (e in candidates(d).take(5)) {
            if (e.playKey !in d.seen) return e
            // Terminado: se busca el siguiente ya emitido. Si no hay, se pasa al próximo título.
            val detail = container.metadata.detail(e.title.type, e.title.id).getOrNull() ?: continue
            var next = container.playback.nextOf(Watching(detail, e.season, e.episode))
            while (next != null && next.entry.playKey in d.seen) next = container.playback.nextOf(next)
            if (next != null) return next.entry
        }
        return null
    }

    fun status(e: WatchEntry): String {
        val name = e.title.name + if (e.season != null) tr(", T${e.season} E${e.episode}", ", S${e.season} E${e.episode}") else ""
        val left = (e.durationMs - e.positionMs) / 60_000
        return if (e.durationMs > 0 && left > 0) tr("$name. Quedan $left min", "$name. $left min left") else name
    }
}
