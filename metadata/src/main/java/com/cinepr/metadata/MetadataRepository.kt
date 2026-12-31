package com.cinepr.metadata

import com.cinepr.core.Lang
import com.cinepr.core.getOrNull
import com.cinepr.core.MediaType
import com.cinepr.core.Network
import com.cinepr.core.Outcome
import com.cinepr.core.SecureStore
import com.cinepr.core.Title
import com.cinepr.core.UserFacingException
import com.cinepr.core.outcome
import com.cinepr.core.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap

enum class Catalog { TRENDING, POPULAR, TOP_RATED, RECENT }

data class TitlePage(val items: List<Title>, val page: Int, val hasMore: Boolean)

data class Score(val source: String, val value: String)

data class ExtraInfo(val scores: List<Score>, val rated: String?, val awards: String?, val director: String?)

data class TitleDetail(
    val title: Title,
    val originalName: String,
    val imdbId: String?,
    val tagline: String?,
    val runtime: Int?,
    val genres: List<String>,
    val cast: List<TmdbCast>,
    val seasons: List<TmdbSeasonSummary>,
    val similar: List<Title>,
    /** Saga a la que pertenece la película, si TMDb la conoce. */
    val saga: SagaHit? = null,
    /** ID del tráiler en YouTube. */
    val trailer: String? = null,
    val releaseDate: String? = null,
    val nextEpisode: TmdbEpisode? = null,
    val lastEpisode: TmdbEpisode? = null,
)

data class Person(val name: String, val biography: String, val photo: String?, val titles: List<Title>)

/** Valores que vienen de secrets.properties en tiempo de compilación (pueden estar vacíos). */
data class BuildKeys(val tmdb: String, val omdb: String)

class MetadataRepository(
    private val secure: SecureStore,
    private val buildKeys: BuildKeys,
    client: OkHttpClient,
    tmdbBaseUrl: String,
    private val imageBaseUrl: String,
) {
    private val cache = client.cache

    private val tmdbClient = client.newBuilder()
        .addInterceptor { chain ->
            val key = tmdbKey()
            val url = chain.request().url.newBuilder()
            if (chain.request().url.queryParameter("language") == null) url.setQueryParameter("language", Lang.tag)
            val request = chain.request().newBuilder()
            // TMDb acepta la clave v3 en la URL o el token v4 (un JWT, empieza por "eyJ") en la cabecera.
            if (key.startsWith("eyJ")) request.header("Authorization", "Bearer $key") else url.setQueryParameter("api_key", key)
            chain.proceed(request.url(url.build()).build())
        }
        .build()

    private val tmdb = Network.retrofit(tmdbBaseUrl, tmdbClient).create(TmdbApi::class.java)
    private val omdb = Network.retrofit("https://www.omdbapi.com/", client).create(OmdbApi::class.java)

    /** Perfil de niños: los catálogos solo traen contenido infantil o familiar. */
    @Volatile
    var kids = false

    fun hasTmdbKey() = tmdbKey().isNotBlank()
    fun hasOmdbKey() = omdbKey().isNotBlank()

    fun saveTmdbKey(key: String?) = secure.put(SecureStore.Keys.TMDB, key?.trim())
    fun saveOmdbKey(key: String?) = secure.put(SecureStore.Keys.OMDB, key?.trim())

    private fun tmdbKey() = secure.get(SecureStore.Keys.TMDB) ?: buildKeys.tmdb
    private fun omdbKey() = secure.get(SecureStore.Keys.OMDB) ?: buildKeys.omdb

    fun image(path: String?, size: String): String? = path?.let { if (it.startsWith("http")) it else "$imageBaseUrl$size$it" }

    suspend fun validateTmdb(): Outcome<Unit> = tmdbCall { tmdb.configuration(); Unit }

    suspend fun validateOmdb(): Outcome<Unit> = outcome {
        // tt0017136 = Metrópolis (1927), un título estable para probar la clave.
        val r = omdb.byImdb("tt0017136", omdbKey())
        if (r.response != "True") throw UserFacingException(r.error ?: tr("OMDb rechazó la clave", "OMDb rejected the key"))
    }

    suspend fun catalog(type: MediaType, catalog: Catalog, genre: Int?, page: Int): Outcome<TitlePage> = tmdbCall {
        // "Tendencias" no admite género en TMDb; con género se usa popularidad.
        if (catalog == Catalog.TRENDING && genre == null && !kids) {
            tmdb.trending(type.tmdbPath, page).toPage(type)
        } else {
            tmdb.discover(type.tmdbPath, discoverQuery(type, catalog, genre, page, LocalDateText.today(), kids)).toPage(type)
        }
    }

    suspend fun genres(type: MediaType): Outcome<List<TmdbGenre>> = tmdbCall {
        // En series, el perfil de niños ya ocupa el filtro de género.
        if (kids && type == MediaType.TV) emptyList() else tmdb.genres(type.tmdbPath).genres
    }

    /** Acepta texto, un ID de IMDb ("tt0017136") o de TMDb ("tmdb:movie:19", "tmdb:tv:1399"). */
    suspend fun search(text: String, page: Int): Outcome<TitlePage> = tmdbCall {
        when (val q = SearchInput.parse(text)) {
            is SearchInput.Imdb -> {
                val r = tmdb.find(q.id)
                TitlePage(r.movies.map { it.toTitle(MediaType.MOVIE) } + r.shows.map { it.toTitle(MediaType.TV) }, 1, false)
            }
            is SearchInput.Tmdb -> TitlePage(listOf(tmdb.detail(q.type.tmdbPath, q.id).toTitle(q.type)), 1, false)
            is SearchInput.Text -> {
                val r = tmdb.search(q.text, page)
                TitlePage(
                    r.results.mapNotNull {
                        when (it.mediaType) {
                            "movie" -> it.toTitle(MediaType.MOVIE)
                            "tv" -> it.toTitle(MediaType.TV)
                            else -> null
                        }
                    },
                    r.page,
                    r.page < r.totalPages,
                )
            }
        }
    }

    /** Pasa el ID de un addon ("tt…", "tmdb:123") al de TMDb, que es el que usa la app. */
    suspend fun tmdbId(type: MediaType, addonId: String): Outcome<Int> = tmdbCall {
        val direct = addonId.takeIf { it.startsWith("tmdb:") }?.substringAfterLast(':')?.toIntOrNull()
        direct ?: tmdb.find(addonId).let { if (type == MediaType.MOVIE) it.movies else it.shows }.firstOrNull()?.id
            ?: throw UserFacingException(tr("TMDb todavía no tiene la ficha de este título", "TMDb doesn't have this title yet"))
    }

    suspend fun detail(type: MediaType, id: Int): Outcome<TitleDetail> = tmdbCall {
        val d = tmdb.detail(type.tmdbPath, id)
        TitleDetail(
            title = d.toTitle(type),
            originalName = d.originalTitle ?: d.originalName ?: d.title ?: d.name.orEmpty(),
            imdbId = d.externalIds?.imdbId?.takeIf { it.startsWith("tt") },
            tagline = d.tagline?.ifBlank { null },
            runtime = d.runtime?.takeIf { it > 0 },
            genres = d.genres.map { it.name },
            cast = d.credits?.cast.orEmpty().take(15),
            seasons = d.seasons.filter { it.episodeCount > 0 }.sortedBy { if (it.number == 0) Int.MAX_VALUE else it.number },
            saga = d.collection?.takeIf { it.id != 0 }?.let { SagaHit(it.id, SagaNames.clean(it.name), it.posterPath) },
            releaseDate = d.releaseDate?.ifBlank { null },
            nextEpisode = d.nextEpisode,
            lastEpisode = d.lastEpisode,
            trailer = pickTrailer(d.videos?.results.orEmpty(), Lang.tag.substringBefore('-')),
            similar = d.recommendations?.results.orEmpty().filter { it.id != 0 }.map { it.toTitle(type) },
        )
    }

    /** Dirección del logo en el idioma de la app; si no, en inglés o sin idioma. */
    suspend fun logo(type: MediaType, id: Int): String? =
        tmdbCall { pickLogo(tmdb.art(type.tmdbPath, id).logos, Lang.tag.substringBefore('-')) }.getOrNull()?.let { image(it, "w500") }

    private val imdbIds = ConcurrentHashMap<String, String>()
    private val imdbGate = Semaphore(6)

    /** ID de IMDb de un título. Se recuerda, y además TMDb queda en la caché de disco. */
    suspend fun imdbId(type: MediaType, id: Int): String? {
        val key = "${type.tmdbPath}:$id"
        val known = imdbIds[key]
        if (known != null) return known.ifEmpty { null }
        val r = tmdbCall { imdbGate.withPermit { tmdb.externalIds(type.tmdbPath, id).imdbId.orEmpty() } }
        return (r as? Outcome.Ok)?.value?.also { imdbIds[key] = it }?.ifEmpty { null }
    }

    /** Filmografía de una persona: primero lo más visto; fuera programas de entrevistas y noticias. */
    suspend fun person(id: Int): Outcome<Person> = tmdbCall {
        val p = tmdb.person(id)
        val titles = p.credits?.cast.orEmpty()
            .filter { it.genreIds.none { g -> g == TALK_SHOW || g == NEWS } }
            .sortedByDescending { it.voteCount }
            .mapNotNull {
                when (it.mediaType) {
                    "movie" -> it.toTitle(MediaType.MOVIE)
                    "tv" -> it.toTitle(MediaType.TV)
                    else -> null
                }
            }
            .distinctBy { it.key }
        Person(p.name, p.biography, p.profilePath, titles)
    }

    /** Evita lanzar decenas de peticiones a la vez cuando la portada de sagas entra en pantalla. */
    private val sagaGate = Semaphore(8)

    /** Saga del catálogo: une sus colecciones y extras, sin repetir y por fecha de estreno. */
    suspend fun saga(def: SagaDef): Outcome<Saga> = tmdbCall {
        val (found, extras) = coroutineScope {
            val collections = def.collections.map { name -> async { sagaGate.withPermit { collectionByName(name) } } }
            val movies = def.extras.map { extra -> async { sagaGate.withPermit { movieByName(extra) } } }
            collections.awaitAll().filterNotNull() to movies.awaitAll().filterNotNull()
        }
        val main = found.firstOrNull()
        val movies = arrange(found.flatMap { it.parts } + extras)
        if (movies.isEmpty()) throw UserFacingException(tr("TMDb no tiene esta saga", "TMDb doesn't have this saga"))
        Saga(
            name = def.customName ?: main?.let { SagaNames.clean(it.name) } ?: def.fallbackName,
            // La sinopsis de una colección no describe una saga formada por varias.
            overview = if (found.size == 1) main?.overview.orEmpty() else "",
            poster = main?.posterPath ?: movies.first().title.poster,
            backdrop = main?.backdropPath ?: movies.firstNotNullOfOrNull { it.title.backdrop },
            movies = movies,
        )
    }

    suspend fun sagaById(id: Int): Outcome<Saga> = tmdbCall {
        val c = tmdb.collection(id)
        val movies = arrange(c.parts)
        Saga(SagaNames.clean(c.name), c.overview, c.posterPath, c.backdropPath ?: movies.firstNotNullOfOrNull { it.title.backdrop }, movies)
    }

    /** Una lista de una colección importada. */
    suspend fun shelf(s: ShelfSource, page: Int): Outcome<TitlePage> = tmdbCall {
        val today = LocalDateText.today()
        fun whole(items: List<TmdbItem>) = TitlePage(items.map { it.toTitle(s.type) }, 1, false)
        when (s.kind) {
            ShelfKind.DISCOVER -> tmdb.discover(s.type.tmdbPath, ShelfReader.query(s, page, today)).toPage(s.type)
            ShelfKind.COLLECTION -> TitlePage(arrange(tmdb.collection(s.id).parts).map { it.title }, 1, false)
            ShelfKind.LIST -> tmdb.list(s.id, page).let { l ->
                TitlePage(
                    l.items.filter { it.id != 0 && it.mediaType != "person" }.map { it.toTitle(if (it.mediaType == "tv") MediaType.TV else if (it.mediaType == "movie") MediaType.MOVIE else s.type) },
                    page, page < l.totalPages,
                )
            }
            ShelfKind.PERSON -> {
                val cast = tmdb.person(s.id).credits?.cast.orEmpty()
                whole(ShelfReader.arrange(cast.filter { it.mediaType == s.type.tmdbPath && it.genreIds.none { g -> g == TALK_SHOW || g == NEWS } }, s.sort, today))
            }
            ShelfKind.DIRECTOR -> {
                val id = s.id.takeIf { it != 0 } ?: tmdb.searchPerson(s.name).results.firstOrNull()?.id
                    ?: throw UserFacingException(tr("TMDb no conoce a ${s.name}", "TMDb doesn't know ${s.name}"))
                val crew = tmdb.person(id).credits?.crew.orEmpty()
                whole(ShelfReader.arrange(crew.filter { it.job == "Director" && it.mediaType == s.type.tmdbPath }, s.sort, today))
            }
        }
    }

    suspend fun searchSagas(text: String): Outcome<List<SagaHit>> = tmdbCall {
        tmdb.searchCollection(text.trim()).results.filter { it.id != 0 }.distinctBy { it.id }.map { SagaHit(it.id, SagaNames.clean(it.name), it.posterPath) }
    }

    private suspend fun collectionByName(name: String): TmdbCollection? {
        val hit = SagaNames.pick(tmdb.searchCollection(name, "en-US").results, name)
            ?: SagaNames.pick(tmdb.searchCollection(SagaNames.clean(name), "en-US").results, name)
        return hit?.let { tmdb.collection(it.id) }
    }

    /** [spec] es "Título|año". */
    private suspend fun movieByName(spec: String): TmdbItem? =
        tmdb.searchMovie(spec.substringBefore('|'), spec.substringAfter('|')).results.firstOrNull()

    /** El título de TMDb de una película anunciada por un cine; null si no se está seguro de cuál es. */
    suspend fun match(film: CinemaFilm): Title? =
        tmdbCall { CinemaReader.pick(tmdb.searchMovie(film.name, null).results, film)?.toTitle(MediaType.MOVIE) }.getOrNull()

    suspend fun season(id: Int, season: Int): Outcome<List<TmdbEpisode>> = tmdbCall { tmdb.season(id, season).episodes }

    /** Puntuaciones de OMDb. Devuelve null sin clave: es información adicional, no debe bloquear la ficha. */
    suspend fun extra(imdbId: String): ExtraInfo? {
        if (!hasOmdbKey()) return null
        val r = (outcome { omdb.byImdb(imdbId, omdbKey()) } as? Outcome.Ok)?.value ?: return null
        if (r.response != "True") return null
        fun String?.known() = this?.takeIf { it.isNotBlank() && it != "N/A" }
        return ExtraInfo(
            scores = r.ratings.map {
                Score(
                    when (it.source) {
                        "Internet Movie Database" -> "IMDb"
                        "Rotten Tomatoes" -> "Tomatoes"
                        else -> it.source
                    },
                    it.value.substringBefore("/10").substringBefore("/100"),
                )
            },
            rated = r.rated.known(),
            awards = r.awards.known(),
            director = r.director.known(),
        )
    }

    suspend fun clearCache() = withContext(Dispatchers.IO) { runCatching { cache?.evictAll() }; Unit }

    suspend fun cacheSize(): Long = withContext(Dispatchers.IO) { runCatching { cache?.size() ?: 0L }.getOrDefault(0L) }

    private suspend fun <T> tmdbCall(block: suspend () -> T): Outcome<T> = outcome {
        if (!hasTmdbKey()) {
            throw UserFacingException(
                tr("Falta la clave de TMDb. Ponla en Ajustes, sección Claves", "The TMDb key is missing. Add it in Settings, under Keys"),
            )
        }
        block()
    }

    companion object {
        private const val TALK_SHOW = 10767
        private const val NEWS = 10763

        /** Tráiler en el idioma de la app; si no hay, en cualquier otro. */
        internal fun pickTrailer(videos: List<TmdbVideo>, language: String): String? =
            videos.filter { it.site == "YouTube" && it.key.isNotBlank() && (it.type == "Trailer" || it.type == "Teaser") }
                .minByOrNull { (if (it.language == language) 0 else 2) + (if (it.type == "Trailer") 0 else 1) }
                ?.key

        /** Sin repetidas y por fecha. Las que no tienen fecha están anunciadas y van al final. */
        internal fun arrange(parts: List<TmdbItem>, today: String = LocalDateText.today()): List<SagaMovie> =
            parts.filter { it.id != 0 }
                .distinctBy { it.id }
                .sortedBy { it.releaseDate?.ifBlank { null } ?: "9999" }
                .map { SagaMovie(it.toTitle(MediaType.MOVIE), it.releaseDate?.ifBlank { null }?.let { d -> d <= today } ?: false) }

        /** Los SVG no se pueden dibujar aquí. */
        internal fun pickLogo(logos: List<TmdbLogo>, language: String): String? =
            logos.filter { it.path.endsWith(".png", true) }
                .sortedWith(compareBy<TmdbLogo> { when (it.language) { language -> 0; "en" -> 1; null -> 2; else -> 3 } }.thenByDescending { it.votes })
                .firstOrNull()?.path

        internal fun discoverQuery(type: MediaType, catalog: Catalog, genre: Int?, page: Int, today: String, kids: Boolean = false): Map<String, String> = buildMap {
            put("page", page.toString())
            put("include_adult", "false")
            genre?.let { put("with_genres", it.toString()) }
            if (kids && type == MediaType.MOVIE) {
                // Desde G para dejar fuera las que no tienen clasificación.
                put("certification_country", "US")
                put("certification.gte", "G")
                put("certification.lte", "PG")
            } else if (kids) {
                // TMDb no filtra series por edad: se usan sus géneros Infantil y Familia.
                put("with_genres", "10762|10751")
            }
            val dateField = if (type == MediaType.MOVIE) "primary_release_date" else "first_air_date"
            when (catalog) {
                Catalog.TRENDING, Catalog.POPULAR -> put("sort_by", "popularity.desc")
                Catalog.TOP_RATED -> {
                    put("sort_by", "vote_average.desc")
                    // Sin mínimo de votos dominan títulos con un solo voto de 10.
                    put("vote_count.gte", "300")
                }
                Catalog.RECENT -> {
                    put("sort_by", "$dateField.desc")
                    put("$dateField.lte", today)
                    put("vote_count.gte", "10")
                }
            }
        }
    }
}

internal object LocalDateText {
    /** java.time necesita API 26; la app admite 24, así que se formatea con SimpleDateFormat. */
    fun today(): String = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
}

sealed interface SearchInput {
    data class Text(val text: String) : SearchInput
    data class Imdb(val id: String) : SearchInput
    data class Tmdb(val type: MediaType, val id: Int) : SearchInput

    companion object {
        private val imdb = Regex("""\btt\d{7,10}\b""")
        private val tmdb = Regex("""(?:tmdb:|themoviedb\.org/)(movie|tv)[:/](\d+)""", RegexOption.IGNORE_CASE)

        fun parse(raw: String): SearchInput {
            val text = raw.trim()
            tmdb.find(text)?.let { m ->
                val id = m.groupValues[2].toIntOrNull()
                if (id != null) return Tmdb(if (m.groupValues[1].lowercase() == "tv") MediaType.TV else MediaType.MOVIE, id)
            }
            imdb.find(text)?.let { return Imdb(it.value) }
            return Text(text)
        }
    }
}

private fun TmdbPage.toPage(type: MediaType) = TitlePage(results.map { it.toTitle(type) }, page, page < totalPages && page < 500)

private fun year(a: String?, b: String?): String? = (a?.ifBlank { null } ?: b?.ifBlank { null })?.take(4)

internal fun TmdbItem.toTitle(type: MediaType) = Title(
    id, type, title ?: name ?: "?", year(releaseDate, firstAirDate), posterPath, backdropPath, voteAverage, overview,
)

internal fun TmdbDetail.toTitle(type: MediaType) = Title(
    id, type, title ?: name ?: "?", year(releaseDate, firstAirDate), posterPath, backdropPath, voteAverage, overview,
)
