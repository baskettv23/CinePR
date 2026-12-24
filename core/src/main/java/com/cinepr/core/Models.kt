package com.cinepr.core

import kotlinx.serialization.Serializable

@Serializable
enum class MediaType {
    MOVIE, TV;

    /** Segmento de ruta en la API de TMDb. */
    val tmdbPath: String get() = if (this == MOVIE) "movie" else "tv"

    /** Nombre del tipo en el protocolo de addons. */
    val addonType: String get() = if (this == MOVIE) "movie" else "series"
}

/** Película o serie tal como aparece en listas y en la biblioteca. */
@Serializable
data class Title(
    val id: Int,
    val type: MediaType,
    val name: String,
    val year: String? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val rating: Double = 0.0,
    val overview: String = "",
) {
    val key: String get() = "${type.tmdbPath}:$id"
}

/** Punto en el que se dejó una reproducción. */
@Serializable
data class WatchEntry(
    val playKey: String,
    val title: Title,
    val season: Int? = null,
    val episode: Int? = null,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val updatedAt: Long = 0,
) {
    val fraction: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

object Format {
    fun bytes(b: Long): String = when {
        b >= 1L shl 30 -> String.format(java.util.Locale.US, "%.1f GB", b / 1073741824.0)
        b >= 1L shl 20 -> String.format(java.util.Locale.US, "%.0f MB", b / 1048576.0)
        b >= 1L shl 10 -> String.format(java.util.Locale.US, "%.0f KB", b / 1024.0)
        else -> "$b B"
    }
}
