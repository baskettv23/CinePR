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

@Serializable
data class LibraryData(
    val saved: List<Title> = emptyList(),
    val watching: List<WatchEntry> = emptyList(),
)

/** Mi lista y "seguir viendo", guardados en un único JSON privado de la app. */
class Library private constructor(context: Context) {
    private val file = File(context.filesDir, "library.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()
    private val state = MutableStateFlow(load())
    val data: StateFlow<LibraryData> = state.asStateFlow()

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
        d.copy(watching = d.watching.map {
            if (it.playKey == playKey) it.copy(positionMs = positionMs, durationMs = durationMs, updatedAt = System.currentTimeMillis()) else it
        })
    }

    fun removeWatching(playKey: String) = change { d -> d.copy(watching = d.watching.filter { it.playKey != playKey }) }

    /** Posición para reanudar; 0 si apenas se empezó o si ya se terminó. */
    fun resumePosition(playKey: String): Long {
        val e = state.value.watching.firstOrNull { it.playKey == playKey } ?: return 0
        val nearEnd = e.durationMs > 0 && e.positionMs > e.durationMs * 95 / 100
        return if (e.positionMs < 10_000 || nearEnd) 0 else e.positionMs
    }

    private fun change(block: (LibraryData) -> LibraryData) {
        state.update(block)
        scope.launch {
            writeLock.withLock {
                // Se escribe en un temporal y se renombra: un corte a mitad no daña la lista.
                val tmp = File(file.path + ".tmp")
                runCatching {
                    tmp.writeText(Network.json.encodeToString(LibraryData.serializer(), state.value))
                    tmp.renameTo(file)
                }
            }
        }
    }

    private fun load(): LibraryData = runCatching {
        Network.json.decodeFromString(LibraryData.serializer(), file.readText())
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
