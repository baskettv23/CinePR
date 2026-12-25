package com.cinepr.sources

import java.net.URLEncoder
import kotlin.math.abs

/** Extrae calidad, tamaño, seeds e idioma del texto libre que devuelven las fuentes. */
object StreamParser {
    private val size = Regex("""(\d+(?:[.,]\d+)?)\s*(TB|TiB|GB|GiB|MB|MiB)\b""", RegexOption.IGNORE_CASE)
    private val seeds = Regex("""(?:👤|👥|🌱|seeders?\s*:?|seeds?\s*:?)\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val fourK = Regex("""2160p?|\b4k\b|\buhd\b""")
    private val sd = Regex("""\b(480|576|360)p?\b|\bsd\b""")
    private val hash = Regex("""btih:([a-zA-Z0-9]{32,40})""")

    fun quality(text: String): Int {
        val t = text.lowercase()
        return when {
            fourK.containsMatchIn(t) -> 2160
            "1440p" in t -> 1440
            "1080" in t -> 1080
            "720" in t -> 720
            sd.containsMatchIn(t) -> 480
            else -> 0
        }
    }

    fun sizeBytes(text: String): Long? {
        val m = size.find(text) ?: return null
        val n = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val unit = when (m.groupValues[2].uppercase().first()) {
            'T' -> 1L shl 40
            'G' -> 1L shl 30
            else -> 1L shl 20
        }
        return (n * unit).toLong()
    }

    fun seeds(text: String): Int? = seeds.find(text)?.groupValues?.get(1)?.toIntOrNull()

    fun tags(text: String): List<String> {
        val t = text.lowercase()
        fun has(p: String) = Regex(p).containsMatchIn(t)
        return buildList {
            // Torrentio marca el latino con 🇲🇽 y Comet con 💃.
            if ("🇲🇽" in text || "💃" in text || has("""\blatino\b|\blat\b|latam|es-la""")) add("Latino")
            if ("🇪🇸" in text || has("""castellano|\bspanish\b|español|\bspa\b""")) add("Español")
            if (has("""\bdual\b|\bmulti\b""")) add("Dual")
            if (has("""\bdv\b|dolby\s*vision|\bdovi\b""")) add("Dolby Vision")
            if (has("""\bhdr(10)?\b|hdr10\+""")) add("HDR")
            when {
                has("""x265|hevc|h\.?265""") -> add("HEVC")
                has("""\bav1\b""") -> add("AV1")
            }
            if ("atmos" in t) add("Atmos") else if ("5.1" in t) add("5.1")
            if (has("""\b(cam|hdcam|telesync|hdts)\b""")) add("CAM")
        }
    }

    fun hashOf(magnet: String): String? = hash.find(magnet)?.groupValues?.get(1)?.lowercase()

    fun magnet(infoHash: String, name: String, trackers: List<String> = emptyList()): String = buildString {
        append("magnet:?xt=urn:btih:").append(infoHash)
        append("&dn=").append(URLEncoder.encode(name, "UTF-8"))
        trackers.take(12).forEach { append("&tr=").append(URLEncoder.encode(it, "UTF-8")) }
    }
}

/** Une los resultados de todas las fuentes, quita repetidos y ordena. */
object StreamRanker {
    fun arrange(
        items: List<StreamItem>,
        sort: StreamSort,
        preferredQuality: Int,
        maxSizeGb: Int = 0,
        onlyQuality: Int? = null,
        /** Idioma de la app ("es-MX", "es-ES"…); en "Recomendado" sus resultados van primero. */
        language: String = "",
        /** Hashes que el servicio debrid ya tiene listos. */
        ready: Set<String> = emptySet(),
        /** Espacio libre si los torrents se bajan con la propia conexión; null si hay servicio debrid. */
        p2pRoom: Long? = null,
    ): List<StreamItem> {
        val maxBytes = if (maxSizeGb > 0) maxSizeGb * (1L shl 30) else Long.MAX_VALUE
        return items
            .asSequence()
            .filter { (it.sizeBytes ?: 0) <= maxBytes }
            .filter { onlyQuality == null || it.quality == onlyQuality }
            .sortedWith(comparator(sort, preferredQuality, language, ready, p2pRoom))
            .distinctBy { it.key }
            .toList()
    }

    private fun comparator(sort: StreamSort, preferred: Int, language: String, ready: Set<String>, p2pRoom: Long?): Comparator<StreamItem> {
        val best = compareByDescending<StreamItem> { score(it, preferred) + languageBonus(it, language) + (if (it.isDirect || it.infoHash in ready) READY else 0) + p2p(it, p2pRoom) }
            .thenByDescending { it.seeds ?: 0 }
            .thenBy { it.sourcePriority }
        return when (sort) {
            StreamSort.BEST -> best
            StreamSort.QUALITY -> compareByDescending<StreamItem> { it.quality }.then(best)
            StreamSort.SIZE -> compareByDescending<StreamItem> { it.sizeBytes ?: -1L }.then(best)
            StreamSort.SEEDS -> compareByDescending<StreamItem> { it.seeds ?: -1 }.then(best)
            StreamSort.SOURCE -> compareBy<StreamItem> { it.sourcePriority }.then(best)
        }
    }

    /** Sin servicio, un torrent sin seeds no arranca y uno que no cabe tampoco: eso manda sobre la calidad. */
    internal fun p2p(item: StreamItem, room: Long?): Int {
        if (room == null || item.isDirect) return 0
        val seeds = when (val n = item.seeds) {
            null -> -200
            in 0..2 -> -800
            in 3..9 -> -200
            else -> n.coerceAtMost(300)
        }
        return seeds + if ((item.sizeBytes ?: 0) > room) -5000 else 0
    }

    /** Lo que se puede ver ya vale más que una diferencia de calidad, pero menos que el idioma. */
    private const val READY = 700

    /** El idioma pesa más que la calidad: antes 720p en latino que 4K en inglés. */
    internal fun languageBonus(item: StreamItem, language: String): Int = when (language) {
        "es-MX" -> if ("Latino" in item.tags) 2000 else if ("Español" in item.tags) 300 else if ("Dual" in item.tags) 200 else 0
        "es-ES" -> if ("Español" in item.tags) 2000 else if ("Latino" in item.tags) 300 else if ("Dual" in item.tags) 200 else 0
        else -> 0
    }

    /** Premia la calidad preferida y, si no la hay, la más cercana; pasarse penaliza más que quedarse corto. */
    internal fun score(item: StreamItem, preferred: Int): Int {
        val target = if (preferred == 0) 2160 else preferred
        val quality = when {
            item.quality == 0 -> 200
            item.quality > target -> 1000 - abs(item.quality - target)
            else -> 1000 - abs(target - item.quality) / 2
        }
        val seeds = if (item.isDirect) 150 else (item.seeds ?: 0).coerceAtMost(100)
        val cam = if ("CAM" in item.tags) -900 else 0
        return quality + seeds + cam
    }
}
