package com.cinepr.metadata

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.QueryMap

@Serializable
data class TmdbItem(
    val id: Int = 0,
    val title: String? = null,
    val name: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("first_air_date") val firstAirDate: String? = null,
    @SerialName("vote_average") val voteAverage: Double = 0.0,
    val overview: String = "",
    @SerialName("media_type") val mediaType: String? = null,
)

@Serializable
data class TmdbPage(
    val page: Int = 1,
    val results: List<TmdbItem> = emptyList(),
    @SerialName("total_pages") val totalPages: Int = 1,
)

@Serializable
data class TmdbFind(
    @SerialName("movie_results") val movies: List<TmdbItem> = emptyList(),
    @SerialName("tv_results") val shows: List<TmdbItem> = emptyList(),
)

@Serializable
data class TmdbGenre(val id: Int, val name: String)

@Serializable
data class TmdbGenres(val genres: List<TmdbGenre> = emptyList())

@Serializable
data class TmdbCast(
    val name: String = "",
    val character: String? = null,
    @SerialName("profile_path") val profilePath: String? = null,
)

@Serializable
data class TmdbCredits(val cast: List<TmdbCast> = emptyList())

@Serializable
data class TmdbExternalIds(@SerialName("imdb_id") val imdbId: String? = null)

@Serializable
data class TmdbSeasonSummary(
    @SerialName("season_number") val number: Int,
    val name: String? = null,
    @SerialName("episode_count") val episodeCount: Int = 0,
)

/** Sirve para /movie/{id} y /tv/{id}: los campos que no aplican llegan vacíos. */
@Serializable
data class TmdbDetail(
    val id: Int = 0,
    val title: String? = null,
    val name: String? = null,
    @SerialName("original_title") val originalTitle: String? = null,
    @SerialName("original_name") val originalName: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("first_air_date") val firstAirDate: String? = null,
    @SerialName("vote_average") val voteAverage: Double = 0.0,
    val overview: String = "",
    val tagline: String? = null,
    val runtime: Int? = null,
    val genres: List<TmdbGenre> = emptyList(),
    val seasons: List<TmdbSeasonSummary> = emptyList(),
    val credits: TmdbCredits? = null,
    @SerialName("external_ids") val externalIds: TmdbExternalIds? = null,
    val recommendations: TmdbPage? = null,
    @SerialName("belongs_to_collection") val collection: TmdbCollectionHit? = null,
)

@Serializable
data class TmdbCollectionHit(
    val id: Int = 0,
    val name: String = "",
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
)

@Serializable
data class TmdbCollectionPage(val results: List<TmdbCollectionHit> = emptyList())

@Serializable
data class TmdbCollection(
    val id: Int = 0,
    val name: String = "",
    val overview: String = "",
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
    val parts: List<TmdbItem> = emptyList(),
)

@Serializable
data class TmdbEpisode(
    @SerialName("episode_number") val number: Int,
    val name: String = "",
    val overview: String = "",
    @SerialName("still_path") val stillPath: String? = null,
    @SerialName("air_date") val airDate: String? = null,
    val runtime: Int? = null,
)

@Serializable
data class TmdbSeason(val episodes: List<TmdbEpisode> = emptyList())

@Serializable
data class TmdbConfiguration(val images: TmdbImages? = null)

@Serializable
data class TmdbImages(@SerialName("secure_base_url") val secureBaseUrl: String? = null)

/** https://developer.themoviedb.org/reference */
interface TmdbApi {
    @GET("configuration")
    suspend fun configuration(): TmdbConfiguration

    @GET("trending/{type}/week")
    suspend fun trending(@Path("type") type: String, @Query("page") page: Int): TmdbPage

    @GET("discover/{type}")
    suspend fun discover(@Path("type") type: String, @QueryMap query: Map<String, String>): TmdbPage

    @GET("search/multi")
    suspend fun search(@Query("query") query: String, @Query("page") page: Int, @Query("include_adult") adult: Boolean = false): TmdbPage

    /** [language] null = el de la app. Los nombres del catálogo de sagas están en inglés y se buscan así. */
    @GET("search/collection")
    suspend fun searchCollection(@Query("query") query: String, @Query("language") language: String? = null): TmdbCollectionPage

    @GET("collection/{id}")
    suspend fun collection(@Path("id") id: Int): TmdbCollection

    @GET("search/movie")
    suspend fun searchMovie(@Query("query") query: String, @Query("year") year: String): TmdbPage

    @GET("find/{id}")
    suspend fun find(@Path("id") imdbId: String, @Query("external_source") source: String = "imdb_id"): TmdbFind

    @GET("genre/{type}/list")
    suspend fun genres(@Path("type") type: String): TmdbGenres

    @GET("{type}/{id}")
    suspend fun detail(
        @Path("type") type: String,
        @Path("id") id: Int,
        @Query("append_to_response") append: String = "credits,external_ids,recommendations",
    ): TmdbDetail

    @GET("tv/{id}/season/{season}")
    suspend fun season(@Path("id") id: Int, @Path("season") season: Int): TmdbSeason
}
