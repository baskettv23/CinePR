package com.cinepr.sources

import com.cinepr.core.Lang
import com.cinepr.core.MediaType
import com.cinepr.core.tr
import kotlinx.serialization.Serializable

@Serializable
enum class SourceKind {
    /** Addon con el protocolo de Stremio (manifest.json + /stream/…). */
    ADDON,

    /** Plugin propio de CinePR: un JSON que describe cómo consultar una API y leer su respuesta. */
    PLUGIN,

    /** Repositorio de extensiones de Cloudstream: se lee su catálogo, pero no se ejecutan sus .cs3. */
    CLOUDSTREAM;

    val label: String
        get() = when (this) {
            ADDON -> "Addon"
            PLUGIN -> "Plugin"
            CLOUDSTREAM -> "Cloudstream"
        }
}

/** Fuente añadida por el usuario. El orden de la lista guardada es su prioridad. */
@Serializable
data class SourceConfig(
    val url: String,
    val kind: SourceKind,
    val name: String,
    val description: String = "",
    val version: String = "",
    val enabled: Boolean = true,
    /** Tipos admitidos ("movie", "series"); vacío = todos. */
    val types: List<String> = emptyList(),
    /** Prefijos de ID que entiende el addon ("tt", "tmdb:"); vacío = IMDb. */
    val idPrefixes: List<String> = emptyList(),
    /** false cuando el addon no ofrece streams (solo catálogo, subtítulos…). */
    val hasStreams: Boolean = true,
    val plugin: PluginSpec? = null,
    val extensions: List<CloudstreamExtension> = emptyList(),
    /** true si el addon ofrece subtítulos. */
    val hasSubtitles: Boolean = false,
    /** Listas de títulos que ofrece el addon. */
    val catalogs: List<AddonCatalog> = emptyList(),
) {
    /** Solo el dominio: el resto de la URL suele llevar claves y no debe mostrarse. */
    val host: String get() = url.substringAfter("://").substringBefore('/').substringAfterLast('@')

    val canPlay: Boolean get() = kind != SourceKind.CLOUDSTREAM && hasStreams

    /** Sirve para algo dentro de CinePR: da vídeos o da listas. */
    val isUseful: Boolean get() = canPlay || catalogs.isNotEmpty() || hasSubtitles
}

/** Una lista de un addon, por ejemplo "Trending Movies". */
@Serializable
data class AddonCatalog(
    val id: String,
    /** "movie" o "series". */
    val type: String,
    val name: String,
    /** true si admite pedir más títulos a partir de una posición. */
    val hasSkip: Boolean = false,
) {
    val mediaType: MediaType get() = if (type == "movie") MediaType.MOVIE else MediaType.TV

    /** Nombre en el idioma de la app cuando es uno de los habituales en inglés; si no, el original. */
    val displayName: String get() = if (Lang.isEnglish) name else CatalogNames.spanish(name)
}

/** Título dentro de una lista. [id] es de IMDb ("tt…") o de TMDb ("tmdb:…"). */
data class CatalogItem(val id: String, val type: MediaType, val name: String, val year: String?, val poster: String?, val rating: Double)

internal object CatalogNames {
    private val pattern = Regex("""(Latest|New|Top \d+|Coming Soon|Trending|Popular|Top Rated)(?: (Movies|Series|Shows|TV Shows|Anime))?""", RegexOption.IGNORE_CASE)

    fun spanish(name: String): String {
        val m = pattern.matchEntire(name.trim()) ?: return name
        val kind = when (m.groupValues[2].lowercase()) {
            "movies" -> "películas"
            "series", "shows", "tv shows" -> "series"
            "anime" -> "anime"
            else -> ""
        }
        val list = m.groupValues[1].lowercase()
        return when {
            list == "latest" || list == "new" -> "Estrenos: $kind"
            list == "coming soon" -> "Próximamente: $kind"
            list == "trending" -> "Tendencias: $kind"
            list == "popular" -> "Populares: $kind"
            list == "top rated" -> "Mejor valoradas: $kind"
            else -> "Las ${list.removePrefix("top ")} de hoy: $kind"
        }.removeSuffix(": ")
    }
}

@Serializable
data class CloudstreamExtension(
    val name: String,
    val description: String = "",
    val language: String = "",
    val types: List<String> = emptyList(),
    /** 0 caído, 1 bien, 2 lento, 3 beta (según el código de Cloudstream). */
    val status: Int = 1,
)

/** Lo que se busca. Se conservan los dos títulos porque muchas fuentes solo conocen el original. */
data class StreamQuery(
    val type: MediaType,
    val title: String,
    val originalTitle: String,
    val year: String?,
    val imdbId: String?,
    val tmdbId: Int,
    val season: Int? = null,
    val episode: Int? = null,
)

data class StreamItem(
    val sourceName: String,
    val sourcePriority: Int,
    val title: String,
    val detail: String = "",
    /** Resolución vertical; 0 = desconocida. */
    val quality: Int = 0,
    val sizeBytes: Long? = null,
    val seeds: Int? = null,
    val tags: List<String> = emptyList(),
    val url: String? = null,
    val magnet: String? = null,
    val infoHash: String? = null,
    val fileIndex: Int? = null,
    val fileName: String? = null,
    val headers: Map<String, String> = emptyMap(),
) {
    /** true = se reproduce sin pasar por un servicio debrid. */
    val isDirect: Boolean get() = url != null

    val key: String get() = infoHash?.let { "$it:${fileIndex ?: fileName.orEmpty()}" } ?: url ?: magnet ?: title

    val qualityLabel: String
        get() = when (quality) {
            0 -> "?"
            2160 -> "4K"
            else -> "${quality}p"
        }
}

/** Respuesta de una fuente concreta: sus resultados o el motivo por el que falló. */
data class SourceBatch(val source: SourceConfig, val items: List<StreamItem>, val error: String? = null)

enum class StreamSort {
    BEST, QUALITY, SIZE, SEEDS, SOURCE;

    val label: String
        get() = when (this) {
            BEST -> tr("Recomendado", "Recommended")
            QUALITY -> tr("Calidad", "Quality")
            SIZE -> tr("Tamaño", "Size")
            SEEDS -> "Seeds"
            SOURCE -> tr("Fuente", "Source")
        }
}
