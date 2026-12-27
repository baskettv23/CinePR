package com.cinepr.player

import java.io.Serializable

data class PlayerSubtitle(val path: String, val language: String, val label: String) : Serializable

/** Un vídeo listo para abrir. */
data class PlayItem(
    val url: String,
    val label: String,
    val playKey: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<PlayerSubtitle> = emptyList(),
    /** Se sabe por el nombre que el audio ya está en el idioma de la app, aunque la pista no lo diga. */
    val ownLanguage: Boolean = false,
    /** Activar subtítulos cuando el audio esté en otro idioma. */
    val autoSubtitles: Boolean = true,
    /** Para la pantalla de pausa; null si no se sabe qué título es. */
    val card: TitleCard? = null,
    /** Canal en directo: no tiene final ni posición, y si se corta hay que volver a conectar. */
    val live: Boolean = false,
)

/**
 * Lo que el reproductor necesita de la app para seguir solo: otro enlace si este falla y el
 * siguiente episodio. El reproductor no sabe de fuentes ni de servicios debrid.
 */
interface PlaySession {
    val current: PlayItem

    /** Nombre del siguiente episodio, o null si no hay o si está desactivado. */
    val nextLabel: String?

    /** Otro enlace para lo mismo, o null si ya no quedan. */
    suspend fun alternative(): PlayItem?

    /** Busca y prepara el siguiente episodio, sin empezar todavía. */
    suspend fun prepareNext(): PlayItem?

    /** El reproductor ha empezado este vídeo. */
    fun started(item: PlayItem)
}

/** Entrega la sesión a la actividad: un Intent no puede llevar un objeto con funciones. */
object PlayerBridge {
    @Volatile
    var session: PlaySession? = null
}
