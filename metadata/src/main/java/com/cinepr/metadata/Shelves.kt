package com.cinepr.metadata

import com.cinepr.core.Lang
import com.cinepr.core.MediaType
import com.cinepr.core.Network
import com.cinepr.core.UserFacingException
import com.cinepr.core.tr
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

enum class ShelfKind { DISCOVER, COLLECTION, PERSON, DIRECTOR, LIST }

/** Una lista de títulos dentro de una carpeta. [name] solo se usa si no hay [id] (un director por su nombre). */
data class ShelfSource(
    val title: String,
    val kind: ShelfKind,
    val type: MediaType,
    val id: Int = 0,
    val name: String = "",
    val sort: String = "",
    val filters: Map<String, String> = emptyMap(),
)

data class ShelfFolder(val title: String, val cover: String?, val wide: Boolean, val hideTitle: Boolean, val sources: List<ShelfSource>)

data class Shelf(val title: String, val folders: List<ShelfFolder>)

/** [skipped]: carpetas que piden un addon o Trakt y no se pueden llenar desde aquí. */
data class ShelfPack(val shelves: List<Shelf>, val skipped: Int) {
    val folders: Int get() = shelves.sumOf { it.folders.size }
}

/**
 * Lee las colecciones que exporta Nuvio (un JSON con carpetas y, en cada una, sus fuentes). El
 * formato no está documentado: se sacó de archivos publicados, así que lo que no se reconoce se salta.
 */
object ShelfReader {
    fun parse(text: String): ShelfPack {
        val root = runCatching { Network.json.parseToJsonElement(text.trim().removePrefix("\uFEFF")) }.getOrNull()
            ?: throw UserFacingException(tr("Eso no es un JSON de colecciones", "That isn't a collections JSON"))
        val list = when (root) {
            is JsonArray -> root
            is JsonObject -> if ("folders" in root) JsonArray(listOf(root)) else listOf("collections", "data", "items").firstNotNullOfOrNull { root[it] as? JsonArray }
            else -> null
        }?.filterIsInstance<JsonObject>()?.filter { it["folders"] is JsonArray }
        if (list.isNullOrEmpty()) throw UserFacingException(tr("Ese JSON no tiene colecciones", "That JSON has no collections"))
        var skipped = 0
        val shelves = list.mapNotNull { c ->
            val title = c.text("title").orEmpty()
            val folders = (c["folders"] as JsonArray).filterIsInstance<JsonObject>().mapNotNull { f ->
                folder(f, title).also { if (it == null) skipped++ }
            }
            if (folders.isEmpty()) null else Shelf(ShelfNames.shelf(title), folders)
        }
        if (shelves.isEmpty()) throw UserFacingException(tr("Todas esas colecciones dependen de addons de Nuvio y aquí no se pueden mostrar", "All those collections depend on Nuvio addons and can't be shown here"))
        return ShelfPack(shelves, skipped)
    }

    private fun folder(f: JsonObject, shelf: String): ShelfFolder? {
        val title = f.text("title").orEmpty()
        val raw = ((f["sources"] as? JsonArray)?.takeIf { it.isNotEmpty() } ?: f["catalogSources"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        val sources = raw.mapNotNull(::source).ifEmpty {
            // Los directores venían de listas de otro servicio, pero su filmografía está en TMDb.
            if (title.isNotBlank() && shelf.contains("director", ignoreCase = true)) directorOf(title) else emptyList()
        }
        if (sources.isEmpty()) return null
        return ShelfFolder(
            ShelfNames.folder(title), f.text("coverImageUrl")?.takeIf { it.startsWith("http") },
            wide = f.text("tileShape")?.uppercase() != "POSTER", hideTitle = f.text("hideTitle") == "true", sources = sources.distinct(),
        )
    }

    private fun directorOf(name: String) = listOf(
        ShelfSource(tr("Más vistas", "Most watched"), ShelfKind.DIRECTOR, MediaType.MOVIE, name = name, sort = "popularity.desc"),
        ShelfSource(tr("Mejor valoradas", "Top rated"), ShelfKind.DIRECTOR, MediaType.MOVIE, name = name, sort = "vote_average.desc"),
        ShelfSource(tr("Recientes", "Recent"), ShelfKind.DIRECTOR, MediaType.MOVIE, name = name, sort = "primary_release_date.desc"),
    )

    private fun source(s: JsonObject): ShelfSource? {
        val provider = s.text("provider")?.lowercase() ?: if ("addonId" in s) "addon" else "tmdb"
        if (provider == "addon") return streaming(s)
        if (provider != "tmdb") return null
        val type = if (s.text("mediaType")?.uppercase() in setOf("TV", "SERIES", "SHOW")) MediaType.TV else MediaType.MOVIE
        val id = s.text("tmdbId")?.toIntOrNull() ?: 0
        val filters = (s["filters"] as? JsonObject).orEmpty().mapNotNull { (k, v) -> v.flat()?.let { k to it } }.toMap()
        val title = ShelfNames.source(s.text("title").orEmpty())
        val sort = s.text("sortBy").orEmpty()
        fun make(kind: ShelfKind, extra: Map<String, String> = emptyMap()) = ShelfSource(title, kind, type, id, sort = sort, filters = filters + extra)
        val kind = s.text("tmdbSourceType")?.uppercase() ?: "DISCOVER"
        return when {
            kind == "DISCOVER" -> make(ShelfKind.DISCOVER)
            id == 0 -> null
            kind == "COMPANY" -> make(ShelfKind.DISCOVER, mapOf("withCompanies" to "$id"))
            kind == "NETWORK" -> make(ShelfKind.DISCOVER, mapOf("withNetworks" to "$id"))
            kind == "COLLECTION" -> make(ShelfKind.COLLECTION)
            kind == "PERSON" || kind == "ACTOR" -> make(ShelfKind.PERSON)
            kind == "DIRECTOR" -> make(ShelfKind.DIRECTOR)
            kind == "LIST" -> make(ShelfKind.LIST)
            else -> null
        }
    }

    /**
     * Servicios del addon «Streaming Catalogs» y su número en TMDb, que sabe qué hay en cada uno.
     * Algunos cambiaron de número con los años y se piden todos.
     */
    private val services = mapOf(
        "nfx" to "8", "amp" to "9", "hbm" to "1899", "dnp" to "337", "atp" to "350", "hlu" to "15", "pmp" to "531|2303|2616", "pcp" to "386",
        "shd" to "99", "stz" to "43", "dpe" to "520", "cru" to "283", "cts" to "190", "crc" to "258", "mbi" to "11",
    )

    private fun streaming(s: JsonObject): ShelfSource? {
        val code = s.text("catalogId")?.removePrefix("streaming.")?.substringBefore('_') ?: return null
        val id = services[code] ?: return null
        val type = if (s.text("type") == "series") MediaType.TV else MediaType.MOVIE
        return ShelfSource(
            if (type == MediaType.TV) "Series" else tr("Películas", "Movies"), ShelfKind.DISCOVER, type, sort = "popularity.desc",
            filters = mapOf("withWatchProviders" to id, "watchRegion" to "US"),
        )
    }

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.ifBlank { null }

    private fun JsonElement.flat(): String? = when (this) {
        is JsonNull -> null
        is JsonPrimitive -> content.ifBlank { null }
        is JsonArray -> mapNotNull { it.flat() }.joinToString("|").ifEmpty { null }
        else -> null
    }

    private val ignored = setOf("page", "language", "includeAdult", "apiKey", "sortBy")
    private val capital = Regex("(?<=[a-z0-9])(?=[A-Z])")

    /** «voteCountGte» pasa a «vote_count.gte»; fechas y año dependen de si son películas o series. */
    internal fun query(s: ShelfSource, page: Int, today: String): Map<String, String> = buildMap {
        val date = if (s.type == MediaType.MOVIE) "primary_release_date" else "first_air_date"
        s.filters.forEach { (key, value) ->
            if (key in ignored) return@forEach
            val name = when (key) {
                "year" -> if (s.type == MediaType.MOVIE) "primary_release_year" else "first_air_date_year"
                "releaseDateGte" -> "$date.gte"
                "releaseDateLte" -> "$date.lte"
                "runtimeGte" -> "with_runtime.gte"
                "runtimeLte" -> "with_runtime.lte"
                else -> key.replace(capital, "_").lowercase().replace(Regex("_(gte|lte)$"), ".$1")
            }
            put(name, value)
        }
        if ("with_watch_providers" in this && "watch_region" !in this) put("watch_region", "US")
        val sort = when {
            s.sort.startsWith("primary_release_date") || s.sort.startsWith("first_air_date") || s.sort.startsWith("release_date") -> "$date.${s.sort.substringAfterLast('.')}"
            '.' in s.sort -> s.sort
            else -> "popularity.desc"
        }
        put("sort_by", sort)
        // Sin tope, lo primero serían títulos anunciados para dentro de años.
        if (sort == "$date.desc" && "$date.lte" !in this) put("$date.lte", today)
        if (sort == "vote_average.desc" && "vote_count.gte" !in this) put("vote_count.gte", "200")
        put("page", page.toString())
        put("include_adult", "false")
    }

    /** Ordena una filmografía, que TMDb entrega entera y sin orden. */
    internal fun arrange(items: List<TmdbItem>, sort: String, today: String): List<TmdbItem> {
        val once = items.filter { it.id != 0 }.distinctBy { it.id }
        fun date(i: TmdbItem) = (i.releaseDate?.ifBlank { null } ?: i.firstAirDate).orEmpty()
        return when {
            sort.startsWith("vote_average") -> once.filter { it.voteCount >= 100 }.ifEmpty { once }.sortedByDescending { it.voteAverage }
            "date" in sort -> once.filter { date(it).isNotEmpty() && date(it) <= today }.sortedByDescending(::date)
            else -> once.sortedByDescending { it.voteCount }
        }
    }
}

/** Los nombres vienen en inglés. Se traducen los corrientes; los demás se dejan igual. */
object ShelfNames {
    private val shelves = mapOf(
        "for you / trending / new" to "Novedades y tendencias", "trending / new" to "Novedades y tendencias", "discover" to "Descubrir",
        "streaming services" to "Servicios de streaming", "networks" to "Cadenas de TV", "genres" to "Géneros", "film collections" to "Sagas y colecciones",
        "actors" to "Actores", "legendary directors" to "Directores", "directors" to "Directores", "studios" to "Estudios", "by decade" to "Por década",
        "awards" to "Premios", "moods & vibes" to "Según tu ánimo", "based on" to "Basado en…", "international cinema" to "Cine internacional",
        "spotlight" to "Destacados", "documentaries" to "Documentales", "kids & family" to "Niños y familia", "reality tv" to "Telerrealidad",
    )
    private val genres = mapOf(
        "action" to "acción", "adventure" to "aventura", "animation" to "animación", "animated" to "animación", "comedy" to "comedia", "crime" to "crimen",
        "documentary" to "documental", "documentaries" to "documentales", "drama" to "drama", "family" to "familia", "fantasy" to "fantasía", "history" to "historia",
        "horror" to "terror", "music" to "música", "musical" to "musical", "mystery" to "misterio", "romance" to "romance", "sci-fi" to "ciencia ficción",
        "science fiction" to "ciencia ficción", "thriller" to "suspenso", "war" to "guerra", "western" to "vaqueros", "westerns" to "vaqueros", "anime" to "anime",
        "kids" to "infantil", "reality" to "telerrealidad", "sports" to "deportes", "superhero" to "superhéroes", "biography" to "biografía", "true crime" to "crímenes reales",
        "family & animation" to "familia y animación", "fantasy & adventure" to "fantasía y aventura", "stand-up comedy" to "monólogos", "game shows" to "concursos",
    )
    private val exact = mapOf(
        "top all time movies" to "Las mejores de siempre", "top all time series" to "Las mejores series de siempre", "top of the year movies" to "Películas del año", "top of the year series" to "Series del año",
        "for you" to "Para ti", "new movies" to "Películas nuevas", "new series" to "Series nuevas", "new tv" to "Series nuevas", "trending movies" to "Películas en tendencia",
        "trending tv" to "Series en tendencia", "trending series" to "Series en tendencia", "academy awards" to "Premios Óscar", "golden globes" to "Globos de Oro",
        "movies" to "Películas", "series" to "Series", "shows" to "Series", "tv shows" to "Series", "trending" to "Tendencias", "popular" to "Populares",
    )
    private val decade = Regex("""^(\d{2}|\d{4})s(?: Movies)?$""", RegexOption.IGNORE_CASE)
    private val list = Regex("""^(New|Recent|Popular|Trending|Top Rated|Most Popular) (.*?) ?(Movies|Films|Series|TV Shows|Shows|TV)$""", RegexOption.IGNORE_CASE)
    private val collections = Regex("""^(\P{L}*)(.+) Collections$""")

    private val spanish get() = !Lang.isEnglish
    private fun String.capital() = replaceFirstChar { it.uppercase() }

    fun shelf(s: String): String = if (spanish) shelves[s.trim().lowercase()] ?: s else s

    fun folder(s: String): String {
        if (!spanish) return s
        val t = s.trim()
        decade.matchEntire(t)?.let { return "Años ${it.groupValues[1]}" }
        collections.matchEntire(t)?.let { m -> genres[m.groupValues[2].lowercase()]?.let { return "${m.groupValues[1]}Sagas de $it" } }
        return exact[t.lowercase()] ?: genres[t.lowercase()]?.capital() ?: s
    }

    fun source(s: String): String {
        // «Rocky Collection» sobra en una carpeta de sagas.
        val t = s.trim().removeSuffix(" Collection")
        if (!spanish) return t
        exact[t.lowercase()]?.let { return it }
        val m = list.matchEntire(t) ?: return t
        val (kind, middle, what) = m.destructured
        val movies = what.lowercase() in setOf("movies", "films")
        val about = when {
            middle.isBlank() -> ""
            decade.matches(middle) -> " de los ${middle.dropLast(1)}"
            else -> " de " + (genres[middle.lowercase()] ?: return t)
        }
        val how = when (kind.lowercase()) {
            "new" -> "nuevas"
            "recent" -> "recientes"
            "trending" -> "en tendencia"
            "top rated" -> "mejor valoradas"
            else -> "populares"
        }
        return (if (movies) "Películas" else "Series") + about + " " + how
    }
}
