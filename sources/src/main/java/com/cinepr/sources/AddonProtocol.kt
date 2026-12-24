package com.cinepr.sources

import com.cinepr.core.MediaType
import com.cinepr.core.Network
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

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
        val stream = resources.firstOrNull { (it as? JsonPrimitive)?.contentOrNull == "stream" || (it as? JsonObject)?.str("name") == "stream" }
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
        )
    }
}

internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.strings(key: String): List<String>? =
    (this[key] as? JsonArray)?.mapNotNull { e: JsonElement -> (e as? JsonPrimitive)?.contentOrNull }
