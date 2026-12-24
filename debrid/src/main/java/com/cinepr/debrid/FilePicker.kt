package com.cinepr.debrid

/** Elige el archivo correcto dentro de un torrent con varios. */
internal object FilePicker {
    private val videoExt = setOf("mkv", "mp4", "avi", "m4v", "ts", "m2ts", "webm", "mov", "wmv", "mpg", "mpeg", "ogv")

    fun isVideo(name: String) = name.substringAfterLast('.', "").lowercase() in videoExt

    /**
     * Orden de confianza: nombre exacto, temporada y episodio, índice y, al final, tamaño.
     * El índice va detrás porque cada servicio numera los archivos a su manera; solo se usa
     * si apunta a un vídeo.
     */
    fun <T> pick(files: List<T>, hint: FileHint, name: (T) -> String, size: (T) -> Long): T? {
        val videos = files.filter { isVideo(name(it)) && "sample" !in base(name(it)).lowercase() }
        if (videos.isEmpty()) return null
        val wanted = hint.fileName
        if (wanted != null) {
            videos.firstOrNull { base(name(it)).equals(base(wanted), ignoreCase = true) }?.let { return it }
        }
        if (hint.season != null && hint.episode != null) {
            videos.filter { isEpisode(base(name(it)), hint.season, hint.episode) }.maxByOrNull(size)?.let { return it }
        }
        if (hint.fileIndex != null) {
            files.getOrNull(hint.fileIndex)?.takeIf { it in videos }?.let { return it }
        }
        return videos.maxByOrNull(size)
    }

    fun isEpisode(fileName: String, season: Int, episode: Int): Boolean {
        val patterns = listOf(
            Regex("""s0*$season[\s._-]*e0*$episode(?!\d)""", RegexOption.IGNORE_CASE),
            Regex("""(?<!\d)0*${season}x0*$episode(?!\d)""", RegexOption.IGNORE_CASE),
        )
        return patterns.any { it.containsMatchIn(fileName) }
    }

    private fun base(path: String) = path.substringAfterLast('/')
}

internal object Magnet {
    private val btih = Regex("""xt=urn:btih:([a-zA-Z0-9]{32,40})""")

    fun hash(magnet: String): String? = btih.find(magnet)?.groupValues?.get(1)?.lowercase()
}
