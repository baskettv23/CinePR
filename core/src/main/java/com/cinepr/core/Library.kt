package com.cinepr.core

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.io.File
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class LibraryData(
    val saved: List<Title> = emptyList(),
    val watching: List<WatchEntry> = emptyList(),
    /** Claves de lo ya visto: "movie:19" o "tv:1399:1:2". */
    val seen: Set<String> = emptySet(),
    /** Todo lo reproducido, por año: "2026|movie:19". A diferencia de [watching], no se recorta a los últimos. */
    val log: Map<String, Watched> = emptyMap(),
) {
    /** Lo último que se vio de verdad, para recomendar a partir de ello. */
    fun lastWatched(type: MediaType): Title? = watching.filter { it.title.type == type && it.positionMs > 0 }.maxByOrNull { it.updatedAt }?.title

    /** Quita lo empezado y lo ya visto, también si solo se vio algún episodio. */
    fun unwatched(list: List<Title>): List<Title> {
        val started = watching.map { it.title.key }.toSet()
        return list.distinctBy { it.key }.filter { t -> t.key !in started && seen.none { it == t.key || it.startsWith(t.key + ":") } }
    }

    /** El registro con este punto apuntado. Se guarda lo más lejos que se llegó, no cada repaso. */
    fun logged(playKey: String, positionMs: Long, durationMs: Long, at: Long): Map<String, Watched> {
        val title = watching.firstOrNull { it.playKey == playKey }?.title ?: return log
        if (positionMs <= 0 || at <= 0) return log
        val key = "${Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.YEAR)}|$playKey"
        val before = log[key]
        val done = before?.done == true || (durationMs > 0 && positionMs > durationMs * 9 / 10)
        val next = log + (key to Watched(title.copy(overview = ""), maxOf(before?.ms ?: 0, positionMs), done, at))
        return if (next.size <= MAX_LOG) next else next.entries.sortedByDescending { it.value.at }.take(MAX_LOG).associate { it.key to it.value }
    }

    /** Une dos listas. De lo que está a medias en las dos, vale lo más reciente. */
    fun merge(other: LibraryData) = LibraryData(
        saved = (saved + other.saved).distinctBy { it.key },
        watching = (watching + other.watching).sortedByDescending { it.updatedAt }.distinctBy { it.playKey },
        seen = seen + other.seen,
        log = (log.keys + other.log.keys).associateWith { k -> listOfNotNull(log[k], other.log[k]).maxBy { it.ms } },
    )
}

private const val MAX_LOG = 1_500

/** Mi lista, lo que está a medias y lo ya visto. Un JSON privado de la app por perfil. */
class Library private constructor(context: Context) {
    private val dir = context.filesDir

    @Volatile
    private var file = fileOf(Profiles.get(context).current.id)

    /** Última versión de cada archivo, para que cambiar de perfil no pierda una escritura pendiente. */
    private val latest = ConcurrentHashMap<File, LibraryData>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()
    private val state = MutableStateFlow(load())
    val data: StateFlow<LibraryData> = state.asStateFlow()

    private fun fileOf(profile: String) = File(dir, if (profile == Profiles.MAIN) "library.json" else "library-$profile.json")

    fun switchTo(profile: String) {
        val next = fileOf(profile)
        if (next == file) return
        file = next
        state.value = latest[next] ?: load()
    }

    fun delete(profile: String) {
        val f = fileOf(profile)
        latest.remove(f)
        scope.launch { writeLock.withLock { f.delete() } }
    }

    fun merge(other: LibraryData) = change { it.merge(other) }

    fun setSeen(playKey: String, on: Boolean) = change { it.copy(seen = if (on) it.seen + playKey else it.seen - playKey) }

    fun toggleSaved(title: Title) = change { d ->
        if (d.saved.any { it.key == title.key }) d.copy(saved = d.saved.filter { it.key != title.key })
        else d.copy(saved = listOf(title) + d.saved)
    }

    fun startWatching(entry: WatchEntry) = change { d ->
        val previous = d.watching.firstOrNull { it.playKey == entry.playKey }
        val merged = entry.copy(
            positionMs = previous?.positionMs ?: 0,
            durationMs = previous?.durationMs ?: 0,
            updatedAt = System.currentTimeMillis(),
        )
        d.copy(watching = (listOf(merged) + d.watching.filter { it.playKey != entry.playKey }).take(MAX_WATCHING))
    }

    fun saveProgress(playKey: String, positionMs: Long, durationMs: Long) = change { d ->
        d.copy(
            log = d.logged(playKey, positionMs, durationMs, System.currentTimeMillis()),
            watching = d.watching.map {
                if (it.playKey == playKey) it.copy(positionMs = positionMs, durationMs = durationMs, updatedAt = System.currentTimeMillis()) else it
            },
            // Los créditos suelen ocupar el último 10 %.
            seen = if (durationMs > 0 && positionMs > durationMs * 9 / 10) d.seen + playKey else d.seen,
        )
    }

    /** Quita un título de lo que está a medias, con todos sus episodios. */
    fun removeWatching(title: Title) = change { d -> d.copy(watching = d.watching.filter { it.title.key != title.key }) }

    /** Posición para reanudar; 0 si apenas se empezó o si ya se terminó. */
    fun resumePosition(playKey: String): Long {
        val e = state.value.watching.firstOrNull { it.playKey == playKey } ?: return 0
        val nearEnd = e.durationMs > 0 && e.positionMs > e.durationMs * 95 / 100
        return if (e.positionMs < 10_000 || nearEnd) 0 else e.positionMs
    }

    private fun change(block: (LibraryData) -> LibraryData) {
        state.update(block)
        val target = file
        latest[target] = state.value
        scope.launch {
            writeLock.withLock {
                // Se escribe en un temporal y se renombra: un corte a mitad no daña la lista.
                val data = latest[target] ?: return@withLock
                val tmp = File(target.path + ".tmp")
                runCatching {
                    tmp.writeText(Network.json.encodeToString(LibraryData.serializer(), data))
                    tmp.renameTo(target)
                }
            }
        }
    }

    private fun load(): LibraryData = runCatching {
        Network.json.decodeFromString(LibraryData.serializer(), file.readText())
            // Quien viene de una versión sin registro lo empieza con lo que tenía a medias.
            .let { d -> if (d.log.isEmpty()) d.watching.fold(d) { a, e -> a.copy(log = a.logged(e.playKey, e.positionMs, e.durationMs, e.updatedAt)) } else d }
            .let { d -> d.copy(seen = d.seen + d.watching.filter { it.fraction > 0.95f }.map { it.playKey }) }
    }.getOrDefault(LibraryData())

    companion object {
        private const val MAX_WATCHING = 40

        @Volatile
        private var instance: Library? = null

        /** Única instancia por proceso: la comparten la app y la actividad del reproductor. */
        fun get(context: Context): Library = instance ?: synchronized(this) {
            instance ?: Library(context.applicationContext).also { instance = it }
        }
    }
}
