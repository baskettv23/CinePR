package com.cinepr.sources

import com.cinepr.core.MediaType
import com.cinepr.core.Network
import com.cinepr.core.UserFacingException
import com.cinepr.core.tr
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLEncoder

/**
 * Plugin declarativo de CinePR. No contiene código: solo dice a qué URL preguntar y en qué
 * campos de la respuesta JSON están los datos. Por eso añadir uno no puede ejecutar nada en el equipo.
 * El formato está documentado en docs/PLUGINS.md.
 */
@Serializable
data class PluginSpec(
    /** Versión del formato; por ahora solo existe la 1. */
    val cinepr: Int,
    val name: String,
    val description: String = "",
    val version: String = "1",
    val movie: String? = null,
    val series: String? = null,
    val headers: Map<String, String> = emptyMap(),
    /** Ruta hasta la lista de resultados, p. ej. "response.docs". Vacía = la raíz ya es la lista. */
    val results: String = "",
    val fields: PluginFields,
)

/** Cada campo es una ruta ("info.size") o una plantilla con llaves ("https://x.org/{id}"). */
@Serializable
data class PluginFields(
    val title: String,
    val url: String? = null,
    val magnet: String? = null,
    val infoHash: String? = null,
    val size: String? = null,
    val seeds: String? = null,
    val quality: String? = null,
    val detail: String? = null,
)

object PluginEngine {
    private val slot = Regex("""\{([^{}]+)\}""")

    /** URL lista para pedir, o null si el plugin no admite el tipo o falta un dato que su plantilla necesita. */
    fun requestUrl(spec: PluginSpec, q: StreamQuery): String? {
        val template = (if (q.type == MediaType.MOVIE) spec.movie else spec.series) ?: return null
        val values = mapOf(
            "title" to q.title,
            "originalTitle" to q.originalTitle,
            "year" to q.year,
            "imdb" to q.imdbId,
            "tmdb" to q.tmdbId.toString(),
            "season" to q.season?.toString(),
            "episode" to q.episode?.toString(),
            "season2" to q.season?.toString()?.padStart(2, '0'),
            "episode2" to q.episode?.toString()?.padStart(2, '0'),
        )
        var missing = false
        val url = slot.replace(template) { m ->
            val v = values[m.groupValues[1]]
            if (v == null) missing = true
            URLEncoder.encode(v.orEmpty(), "UTF-8").replace("+", "%20")
        }
        return if (missing) null else url
    }

    fun parse(spec: PluginSpec, body: String, sourceName: String, priority: Int): List<StreamItem> {
        val root = Network.json.parseToJsonElement(body)
        val list = at(root, spec.results) as? JsonArray
            ?: throw UserFacingException(tr("La respuesta no tiene la lista «${spec.results}»", "The response has no “${spec.results}” list"))
        return list.mapNotNull { item(spec.fields, it, sourceName, priority) }
    }

    private fun item(f: PluginFields, e: JsonElement, sourceName: String, priority: Int): StreamItem? {
        val title = read(e, f.title) ?: return null
        val url = read(e, f.url)?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        val magnet = read(e, f.magnet)?.takeIf { it.startsWith("magnet:?") }
        val hash = (read(e, f.infoHash) ?: magnet?.let(StreamParser::hashOf))?.lowercase()
        if (url == null && magnet == null && hash == null) return null
        val detail = read(e, f.detail).orEmpty()
        val text = listOfNotNull(title, detail, read(e, f.quality)).joinToString(" ")
        val rawSize = read(e, f.size)
        return StreamItem(
            sourceName = sourceName,
            sourcePriority = priority,
            title = title,
            detail = detail,
            quality = StreamParser.quality(text),
            // El tamaño puede venir en bytes ("734003200") o como texto ("700 MB").
            sizeBytes = rawSize?.toLongOrNull() ?: StreamParser.sizeBytes(rawSize ?: text),
            seeds = read(e, f.seeds)?.toDoubleOrNull()?.toInt() ?: StreamParser.seeds(text),
            tags = StreamParser.tags(text),
            url = url,
            magnet = magnet ?: hash?.let { StreamParser.magnet(it, title) },
            infoHash = hash,
        )
    }

    private fun read(e: JsonElement, field: String?): String? {
        if (field.isNullOrBlank()) return null
        if ('{' !in field) return text(at(e, field))
        var missing = false
        val out = slot.replace(field) { m ->
            val v = text(at(e, m.groupValues[1]))
            if (v == null) missing = true
            v.orEmpty()
        }
        return if (missing) null else out
    }

    private fun text(e: JsonElement?): String? = when (e) {
        null, is JsonNull -> null
        is JsonPrimitive -> e.content.ifBlank { null }
        // Algunas APIs devuelven lista cuando un campo tiene varios valores: vale el primero.
        is JsonArray -> text(e.firstOrNull())
        is JsonObject -> null
    }

    /** Sigue una ruta tipo "a.b.0.c". */
    internal fun at(root: JsonElement, path: String): JsonElement? {
        var e: JsonElement? = root
        if (path.isBlank()) return e
        for (part in path.split('.')) {
            val now = e
            e = when (now) {
                is JsonObject -> now[part]
                is JsonArray -> part.toIntOrNull()?.let { now.getOrNull(it) }
                else -> null
            }
        }
        return e
    }
}
