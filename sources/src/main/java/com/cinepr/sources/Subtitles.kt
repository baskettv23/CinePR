package com.cinepr.sources

import com.cinepr.core.MediaType
import com.cinepr.core.Network
import com.cinepr.core.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import java.io.File

/** Subtítulo ya descargado al equipo, listo para el reproductor. */
data class SubtitleFile(val file: File, val language: String, val label: String)

internal data class SubtitleHit(val url: String, val language: String, val release: String, val fileName: String)

/**
 * Busca subtítulos en los addons del usuario que los ofrecen y en el addon público de OpenSubtitles.
 * Se descargan antes de reproducir para no mandar las cabeceras del vídeo a otro servidor.
 */
class SubtitleRepository(client: OkHttpClient, private val sources: SourceRepository, cacheDir: File) {
    private val http = client
    private val dir = File(cacheDir, "subtitles")

    /** Si se pide mientras otra búsqueda igual está en marcha, se espera a esa en vez de repetirla. */
    private val searching = Mutex()

    /** Última búsqueda, para que pedirla al entrar en los resultados sirva después al reproducir. */
    @Volatile
    private var last: Pair<String, List<SubtitleHit>>? = null

    /** Consulta las listas sin descargar nada. */
    suspend fun warm(type: MediaType, imdbId: String, season: Int?, episode: Int?) {
        search(type, imdbId, season, episode)
    }

    /** Hasta tres subtítulos en [language] ("es", "en"), los que más se parecen a la versión [release] del vídeo. */
    suspend fun find(type: MediaType, imdbId: String, season: Int?, episode: Int?, language: String, release: String): List<SubtitleFile> {
        val hits = SubtitleRanker.best(search(type, imdbId, season, episode), language, release)
        return withContext(Dispatchers.IO) {
            dir.mkdirs()
            // Solo hacen falta los de lo que se está viendo.
            dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > DAY }?.forEach { it.delete() }
            coroutineScope {
                hits.mapIndexed { i, hit ->
                    async {
                        val text = safe { withTimeoutOrNull(5_000) { Network.getText(http, hit.url, maxBytes = 2L * 1024 * 1024) } }
                        // Algunos resultados son de otro formato aunque digan .srt.
                        if (text == null || "-->" !in text) return@async null
                        val file = File(dir, "${hit.url.hashCode().toUInt()}.srt").apply { writeText(text) }
                        val name = if (language == "es") tr("Español", "Spanish") else tr("Inglés", "English")
                        SubtitleFile(file, language, "$name ${i + 1}")
                    }
                }.awaitAll().filterNotNull()
            }
        }
    }

    private suspend fun search(type: MediaType, imdbId: String, season: Int?, episode: Int?): List<SubtitleHit> = searching.withLock {
        val id = if (type == MediaType.TV) "$imdbId:${season ?: 1}:${episode ?: 1}" else imdbId
        last?.let { (key, hits) -> if (key == id) return@withLock hits }
        val own = sources.sources.value.filter { it.enabled && it.hasSubtitles }.map { AddonProtocol.baseUrl(it.url) }
        val hits = coroutineScope {
            (own + OPEN_SUBTITLES).distinct().map { base ->
                async {
                    safe { withTimeoutOrNull(5_000) { SubtitleRanker.parse(Network.getText(http, "$base/subtitles/${type.addonType}/$id.json")) } }.orEmpty()
                }
            }.awaitAll().flatten()
        }
        if (hits.isNotEmpty()) last = id to hits
        hits
    }

    /** Un subtítulo que falla nunca debe impedir que empiece el vídeo. */
    private suspend fun <T> safe(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private companion object {
        const val OPEN_SUBTITLES = "https://opensubtitles-v3.strem.io"
        const val DAY = 24 * 3600 * 1000L
    }
}

internal object SubtitleRanker {
    private val codes = mapOf("es" to setOf("spa", "es", "spl", "es-mx", "es-419", "es-la"), "en" to setOf("eng", "en"))
    private val split = Regex("[^a-z0-9]+")

    fun parse(body: String): List<SubtitleHit> {
        val list = (Network.json.parseToJsonElement(body) as? JsonObject)?.get("subtitles") as? JsonArray ?: return emptyList()
        return list.filterIsInstance<JsonObject>().mapNotNull { s ->
            val url = s.str("url")?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            SubtitleHit(url, s.str("lang").orEmpty().lowercase(), s.str("movieReleaseName").orEmpty(), s.str("subtitleFileName").orEmpty())
        }
    }

    /** Cuantas más palabras comparta con el nombre del vídeo (grupo, BluRay, 1080p…), más probable es que esté sincronizado. */
    fun best(hits: List<SubtitleHit>, language: String, release: String, max: Int = 3): List<SubtitleHit> {
        val wanted = words(release)
        return hits
            .filter { it.language in codes[language].orEmpty() }
            .filterNot { h -> listOf(".sub", ".txt", ".idx").any { h.fileName.lowercase().endsWith(it) } }
            .sortedByDescending { h -> (words(h.release) + words(h.fileName)).count { it in wanted } * 2 + if (h.language != "spa" && h.language != "eng") 1 else 0 }
            .distinctBy { it.url }
            .take(max)
    }

    private fun words(s: String) = s.lowercase().split(split).filter { it.length > 1 }.toSet()
}
