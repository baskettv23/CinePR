package com.cinepr.metadata

import com.cinepr.core.Title
import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Locale

/** Una tanda: la hora como la escribe el cine y la página donde se compra. */
@Serializable
data class Showing(val time: String, val url: String)

@Serializable
data class CinemaRow(val slug: String, val name: String, val showings: List<Showing>)

/** Tandas de un día; [date] en formato aaaa-mm-dd. */
@Serializable
data class CinemaDay(val date: String, val rows: List<CinemaRow>)

@Serializable
data class CinemaSoon(val slug: String, val name: String)

@Serializable
data class CinemaBoard(val days: List<CinemaDay> = emptyList(), val soon: List<CinemaSoon> = emptyList())

/** Ficha de una película en la web del cine. [release] es el estreno en ese cine. */
@Serializable
data class CinemaFilm(
    val slug: String, val name: String, val about: String = "", val genre: String = "", val minutes: Int = 0,
    val rating: String = "", val release: String? = null, val cast: List<String> = emptyList(), val image: String? = null,
)

/** Ficha del cine y, si TMDb la tiene, su título allí. */
@Serializable
data class CinemaEntry(val film: CinemaFilm, val title: Title? = null, val language: String = "", val readAt: Long = 0)

@Serializable
data class CinemaData(val board: CinemaBoard = CinemaBoard(), val films: Map<String, CinemaEntry> = emptyMap(), val updatedAt: Long = 0) {
    /** Lo que viene y todavía no tiene tandas, de lo más cercano a lo más lejano. */
    val soon: List<CinemaSoon> get() {
        val playing = board.days.flatMap { d -> d.rows.map { it.slug } }.toSet()
        return board.soon.filter { it.slug !in playing }.sortedBy { films[it.slug]?.film?.release ?: "9999" }
    }
}

/** Lee las páginas de Caribbean Cinemas. Traen el contenido en HTML normal, antes de que arranque su propia app. */
object CinemaReader {
    private val token = Regex("""<h4>(.*?)</h4>|<h5>(.*?)</h5>|<a href="([^"]+)">(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
    private val checkout = Regex("""/checkout/showing/([^/"]+)/\d+/?$""")
    private val movie = Regex("""<a href="[^"]*/movie/([^/"]+)/?">(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
    private val soonTitle = Regex("""<h2>\s*COMING SOON\s*</h2>""", RegexOption.IGNORE_CASE)

    /** Solo se aceptan compras dentro de [base], la dirección de ese cine. */
    fun board(html: String, base: String): CinemaBoard {
        val at = soonTitle.find(html)
        val days = LinkedHashMap<String, LinkedHashMap<String, CinemaRow>>()
        var day: String? = null
        var name = ""
        token.findAll(if (at == null) html else html.substring(0, at.range.first)).forEach { m ->
            val (h4, h5, url, text) = m.destructured
            when {
                h4.isNotEmpty() -> day = date(clean(h4))
                h5.isNotEmpty() -> name = clean(h5)
                else -> {
                    val slug = checkout.find(url)?.groupValues?.get(1)
                    val d = day
                    if (slug != null && d != null && name.isNotEmpty() && url.startsWith(base)) {
                        val rows = days.getOrPut(d) { LinkedHashMap() }
                        val old = rows[slug] ?: CinemaRow(slug, name, emptyList())
                        rows[slug] = old.copy(showings = old.showings + Showing(clean(text).uppercase(Locale.US), url))
                    }
                }
            }
        }
        val soon = if (at == null) emptyList() else movie.findAll(html.substring(at.range.last).substringBefore("<h2>")).map { CinemaSoon(it.groupValues[1], clean(it.groupValues[2])) }
            .filter { it.name.isNotEmpty() }.distinctBy { it.slug }.toList()
        return CinemaBoard(days.map { (d, rows) -> CinemaDay(d, rows.values.toList()) }, soon)
    }

    fun film(html: String, slug: String): CinemaFilm? {
        fun prop(name: String) = Regex("""itemprop="$name">([^<]*)<""").find(html)?.groupValues?.get(1)?.let(::clean).orEmpty()
        val title = prop("name").ifEmpty { return null }
        val length = Regex("""PT(?:(\d+)H)?(?:(\d+)M)?""").find(prop("duration"))
        return CinemaFilm(
            slug = slug,
            name = title,
            about = prop("description"),
            genre = prop("genre"),
            minutes = length?.let { (it.groupValues[1].toIntOrNull() ?: 0) * 60 + (it.groupValues[2].toIntOrNull() ?: 0) } ?: 0,
            rating = prop("contentRating"),
            release = prop("dateCreated").takeIf { Regex("""\d{4}-\d{2}-\d{2}""").matches(it) },
            cast = Regex("""itemprop="actor"[^>]*><span itemprop="name">([^<]*)<""").findAll(html).map { clean(it.groupValues[1]) }.toList(),
            // La misma foto, recortada como un póster.
            image = Regex("""itemprop="image" href="(https?://[^"]+)"""").find(html)?.groupValues?.get(1)?.let(::clean)
                ?.let { it.substringBefore('?') + "?fit=crop&w=342&h=513&fm=jpeg&auto=format" },
        )
    }

    /** "Friday, January 1, 2027" pasa a "2027-01-01". */
    private fun date(text: String): String? = runCatching {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.US).parse(text)!!)
    }.getOrNull()

    private fun clean(s: String): String = s.replace(Regex("<[^>]*>"), "")
        .replace(Regex("""&#(x?)([0-9a-fA-F]+);""")) { m ->
            m.groupValues[2].toIntOrNull(if (m.groupValues[1].isEmpty()) 10 else 16)?.takeIf { it in 1..0xFFFF }?.toChar()?.toString().orEmpty()
        }
        .replace("&quot;", "\"").replace("&apos;", "'").replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        .replace(Regex("\\s+"), " ").trim()

    /** La película de TMDb que es esta, solo si el nombre coincide y es de esas fechas: mejor sin ficha que con otra. */
    internal fun pick(hits: List<TmdbItem>, film: CinemaFilm): TmdbItem? {
        val name = plain(film.name)
        val year = film.release?.take(4)?.toIntOrNull()
        return hits.filter { h ->
            val y = h.releaseDate?.take(4)?.toIntOrNull()
            h.id != 0 && (plain(h.title.orEmpty()) == name || plain(h.originalTitle.orEmpty()) == name) && (y == null || year == null || kotlin.math.abs(y - year) <= 1)
        }.maxByOrNull { h -> if (h.releaseDate?.take(4)?.toIntOrNull() == year) 1 else 0 }
    }

    private val marks = Regex("\\p{Mn}+")
    private fun plain(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(marks, "").lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
}
