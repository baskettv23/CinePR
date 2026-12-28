package com.cinepr.app.collections

import android.content.Context
import com.cinepr.core.Lang
import com.cinepr.core.Outcome
import com.cinepr.core.UserFacingException
import com.cinepr.core.httpMessage
import com.cinepr.core.outcome
import com.cinepr.core.tr
import com.cinepr.metadata.ShelfPack
import com.cinepr.metadata.ShelfReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.InputStream

/** [ready] pasa a true cuando ya se miró si había algo guardado. */
data class CollectionsState(val pack: ShelfPack? = null, val ready: Boolean = false)

/** Las colecciones que importó el usuario. CinePR no trae ninguna: son archivos de otras personas. */
class CollectionsStore(context: Context, private val http: OkHttpClient) {
    private val file = File(context.filesDir, "colecciones.json")
    private val lock = Mutex()
    private var language = ""
    private val _state = MutableStateFlow(CollectionsState())
    val state = _state.asStateFlow()

    val saved: Boolean get() = file.exists()

    fun raw(): String = runCatching { if (file.exists()) file.readText() else "" }.getOrDefault("")

    /** Los nombres se traducen al leer, así que tras cambiar de idioma se lee otra vez. */
    suspend fun open() = lock.withLock {
        if (_state.value.ready && language == Lang.tag) return@withLock
        language = Lang.tag
        val pack = withContext(Dispatchers.IO) { raw().takeIf { it.isNotEmpty() }?.let { runCatching { ShelfReader.parse(it) }.getOrNull() } }
        _state.value = CollectionsState(pack, true)
    }

    /** Sustituye lo que hubiera, y solo si el archivo se entiende. */
    suspend fun import(text: String): Outcome<ShelfPack> = outcome {
        val pack = withContext(Dispatchers.Default) { ShelfReader.parse(text) }
        lock.withLock {
            withContext(Dispatchers.IO) {
                val temp = File(file.path + ".tmp")
                temp.writeText(text)
                if (!temp.renameTo(file)) throw UserFacingException(tr("No se pudo guardar", "Couldn't save"))
            }
            language = Lang.tag
            _state.value = CollectionsState(pack, true)
        }
        pack
    }

    suspend fun importUrl(address: String): Outcome<ShelfPack> {
        val text = outcome {
            withContext(Dispatchers.IO) {
                val url = direct(address.trim()).toHttpUrlOrNull() ?: throw UserFacingException(tr("La dirección no es válida", "The address isn't valid"))
                http.newCall(Request.Builder().url(url).header("User-Agent", "CinePR").build()).execute().use { r ->
                    if (!r.isSuccessful) throw UserFacingException(httpMessage(r.code))
                    r.body?.byteStream()?.let(::limited).orEmpty()
                }
            }
        }
        return when (text) {
            is Outcome.Ok -> import(text.value)
            is Outcome.Err -> text
        }
    }

    suspend fun importStream(open: () -> InputStream?): Outcome<ShelfPack> {
        val text = outcome { withContext(Dispatchers.IO) { open()?.use(::limited) ?: throw UserFacingException(tr("No se pudo leer el archivo", "Couldn't read the file")) } }
        return when (text) {
            is Outcome.Ok -> import(text.value)
            is Outcome.Err -> text
        }
    }

    suspend fun remove() = lock.withLock {
        withContext(Dispatchers.IO) { file.delete() }
        _state.value = CollectionsState(null, true)
    }

    private fun limited(input: InputStream): String {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return out.toString("UTF-8")
            out.write(buffer, 0, n)
            if (out.size() > MAX) throw UserFacingException(tr("El archivo es demasiado grande", "The file is too big"))
        }
    }

    companion object {
        private const val MAX = 16 * 1024 * 1024
        private val blob = Regex("""^https?://github\.com/([^/]+/[^/]+)/blob/(.+)$""")
        private val gist = Regex("""^https?://gist\.github\.com/([^/]+/[0-9a-f]+)/?$""")

        /** De la página de GitHub que se ve en el navegador al archivo en sí. */
        internal fun direct(url: String): String = url.replace(blob, "https://raw.githubusercontent.com/$1/$2").replace(gist, "https://gist.githubusercontent.com/$1/raw")
    }
}
