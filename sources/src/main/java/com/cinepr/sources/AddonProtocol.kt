package com.cinepr.sources

import com.cinepr.core.MediaType
import com.cinepr.core.Network
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URLEncoder

/** Protocolo de addons: https://github.com/Stremio/stremio-addon-sdk/tree/master/docs */
@Serializable
internal data class WireProxyHeaders(val request: Map<String, String> = emptyMap())

@Serializable
internal data class WireHints(
    val filename: String? = null,
    val videoSize: Long? = null,
    val proxyHeaders: WireProxyHeaders? = null,
)

@Serializable
internal data class WireStream(
    val name: String? = null,
    val title: String? = null,
    val description: String? = null,
    val url: String? = null,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val sources: List<String> = emptyList(),
    val behaviorHints: WireHints? = null,
)

@Serializable
internal data class WireStreams(val streams: List<WireStream> = emptyList())

internal object AddonProtocol {
    fun baseUrl(manifestUrl: String): String = manifestUrl.substringBefore("/manifest.json")

    /** ID que se pide al addon, según los prefijos que declara; null si no hay ninguno compatible. */
    fun streamId(source: SourceConfig, q: StreamQuery): String? {
        val acceptsImdb = source.idPrefixes.isEmpty() || source.idPrefixes.any { it.startsWith("tt") }
        val base = when {
            q.imdbId != null && acceptsImdb -> q.imdbId
            source.idPrefixes.any { it.startsWith("tmdb") } -> "tmdb:${q.tmdbId}"
            else -> return null
        }
        return if (q.type == MediaType.TV) "$base:${q.season ?: 1}:${q.episode ?: 1}" else base
    }

    fun parse(body: String, source: SourceConfig, priority: Int): List<StreamItem> =
        Network.json.decodeFromString(WireStreams.serializer(), body).streams.mapNotNull { s ->
            val url = s.url?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            val hash = s.infoHash?.lowercase() ?: s.url?.takeIf { it.startsWith("magnet:") }?.let(StreamParser::hashOf)
            if (url == null && hash == null) return@mapNotNull null
            val info = listOfNotNull(s.title, s.description).joinToString("\n")
            val text = listOfNotNull(s.name, info, s.behaviorHints?.filename).joinToString("\n")
            val title = (
                s.behaviorHints?.filename
                    ?: info.lineSequence().firstOrNull { it.isNotBlank() }
                    ?: s.name?.replace('\n', ' ')
                    ?: source.name
                ).trim()
            StreamItem(
                sourceName = source.name,
                sourcePriority = priority,
                title = title,
                detail = s.name.orEmpty().replace('\n', ' ').trim(),
                quality = StreamParser.quality(text),
                sizeBytes = StreamParser.sizeBytes(info) ?: s.behaviorHints?.videoSize,
                seeds = StreamParser.seeds(text),
                tags = StreamParser.tags(text),
                url = url,
                magnet = hash?.let { h ->
                    StreamParser.magnet(h, title, s.sources.filter { it.startsWith("tracker:") }.map { it.removePrefix("tracker:") })
                },
                infoHash = hash,
                fileIndex = s.fileIdx,
                fileName = s.behaviorHints?.filename,
                headers = s.behaviorHints?.proxyHeaders?.request.orEmpty(),
            )
        }

    /** "resources" mezcla textos ("stream") y objetos ({"name":"stream","types":[…],"idPrefixes":[…]}). */
    fun fromManifest(url: String, m: JsonObject): SourceConfig {
        val resources = (m["resources"] as? JsonArray).orEmpty()
        fun resource(name: String) = resources.firstOrNull { (it as? JsonPrimitive)?.contentOrNull == name || (it as? JsonObject)?.str("name") == name }
        val stream = resource("stream")
        val own = stream as? JsonObject
        return SourceConfig(
            url = url,
            kind = SourceKind.ADDON,
            name = m.str("name") ?: url.substringAfter("://").substringBefore('/'),
            description = m.str("description").orEmpty(),
            version = m.str("version").orEmpty(),
            types = (own?.strings("types") ?: m.strings("types")).orEmpty(),
            idPrefixes = (own?.strings("idPrefixes") ?: m.strings("idPrefixes")).orEmpty(),
            hasStreams = stream != null,
            hasSubtitles = resource("subtitles") != null,
            catalogs = catalogs(m),
        )
    }

    /** Se descartan las listas que exigen un dato (las de búsqueda, sobre todo) y los tipos que no son cine ni series. */
    private fun catalogs(m: JsonObject): List<AddonCatalog> =
        (m["catalogs"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull { c ->
            val extra = (c["extra"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            // Formato antiguo del protocolo: nombres sueltos en vez de objetos.
            val required = c.strings("extraRequired").orEmpty() + extra.filter { it.str("isRequired") == "true" }.mapNotNull { it.str("name") }
            val supported = c.strings("extraSupported").orEmpty() + extra.mapNotNull { it.str("name") }
            val id = c.str("id")
            val type = c.str("type")
            if (id == null || (type != "movie" && type != "series") || required.isNotEmpty()) return@mapNotNull null
            AddonCatalog(id, type, c.str("name") ?: id, "skip" in supported)
        }

    fun catalogUrl(source: SourceConfig, c: AddonCatalog, skip: Int): String {
        val id = URLEncoder.encode(c.id, "UTF-8").replace("+", "%20")
        return "${baseUrl(source.url)}/catalog/${c.type}/$id" + (if (skip > 0) "/skip=$skip" else "") + ".json"
    }

    fun parseCatalog(body: String, type: MediaType): List<CatalogItem> {
        val metas = (Network.json.parseToJsonElement(body) as? JsonObject)?.get("metas") as? JsonArray ?: return emptyList()
        return metas.filterIsInstance<JsonObject>().mapNotNull { m ->
            val id = m.str("id")?.takeIf { it.startsWith("tt") || it.startsWith("tmdb:") } ?: return@mapNotNull null
            CatalogItem(
                id = id,
                type = type,
                name = m.str("name") ?: return@mapNotNull null,
                year = (m.str("releaseInfo") ?: m.str("year"))?.take(4),
                poster = m.str("poster")?.takeIf { it.startsWith("http") },
                rating = m.str("imdbRating")?.toDoubleOrNull() ?: 0.0,
            )
        }.distinctBy { it.id }
    }
}

internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.strings(key: String): List<String>? =
    (this[key] as? JsonArray)?.mapNotNull { e: JsonElement -> (e as? JsonPrimitive)?.contentOrNull }
