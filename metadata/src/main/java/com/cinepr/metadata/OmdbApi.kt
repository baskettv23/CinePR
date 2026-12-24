package com.cinepr.metadata

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Query

@Serializable
data class OmdbRating(
    @SerialName("Source") val source: String = "",
    @SerialName("Value") val value: String = "",
)

@Serializable
data class OmdbTitle(
    @SerialName("Response") val response: String = "False",
    @SerialName("Error") val error: String? = null,
    @SerialName("Ratings") val ratings: List<OmdbRating> = emptyList(),
    @SerialName("Rated") val rated: String? = null,
    @SerialName("Awards") val awards: String? = null,
    @SerialName("Director") val director: String? = null,
    @SerialName("BoxOffice") val boxOffice: String? = null,
)

/** https://www.omdbapi.com. La API solo admite la clave como parámetro de la URL. */
interface OmdbApi {
    @GET("/")
    suspend fun byImdb(@Query("i") imdbId: String, @Query("apikey") key: String): OmdbTitle
}
