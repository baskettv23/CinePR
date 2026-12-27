package com.cinepr.sources.sports

import com.cinepr.core.Network
import com.cinepr.core.UserFacingException
import com.cinepr.core.tr
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class League(val id: String, val name: String, val sport: Sport, val path: String) {
    companion object {
        val all = listOf(
            League("nba", "NBA", Sport.BASKETBALL, "basketball/nba"),
            League("nfl", "NFL", Sport.FOOTBALL, "football/nfl"),
            League("mlb", "MLB", Sport.BASEBALL, "baseball/mlb"),
            League("nhl", "NHL", Sport.HOCKEY, "hockey/nhl"),
            League("ucl", "Champions League", Sport.SOCCER, "soccer/uefa.champions"),
            League("epl", "Premier League", Sport.SOCCER, "soccer/eng.1"),
            League("laliga", "LaLiga", Sport.SOCCER, "soccer/esp.1"),
            League("seriea", "Serie A", Sport.SOCCER, "soccer/ita.1"),
            League("mls", "MLS", Sport.SOCCER, "soccer/usa.1"),
            League("ligamx", "Liga MX", Sport.SOCCER, "soccer/mex.1"),
            League("ufc", "UFC", Sport.COMBAT, "mma/ufc"),
            League("f1", "F1", Sport.MOTOR, "racing/f1"),
            League("wnba", "WNBA", Sport.BASKETBALL, "basketball/wnba"),
            League("ncaaf", "NCAA", Sport.FOOTBALL, "football/college-football"),
            League("ncaab", "NCAA", Sport.BASKETBALL, "basketball/mens-college-basketball"),
        )
    }
}

enum class GameState { LIVE, UPCOMING, FINAL }

data class Side(val name: String, val short: String, val logo: String?, val color: Long?, val score: String)

data class Game(
    val id: String,
    val league: League,
    val state: GameState,
    val startsAt: Long,
    /** Para lo que no enfrenta a dos equipos: una velada, una carrera. */
    val title: String,
    val away: Side?,
    val home: Side?,
    /** «Q4 3:55», «Bot 7th», «67'». Viene en inglés del servicio. */
    val clock: String,
    val broadcasts: List<String>,
)

@Serializable
internal data class BoardDto(val events: List<EventDto> = emptyList())

@Serializable
internal data class EventDto(val id: String = "", val date: String = "", val name: String = "", val shortName: String = "", val status: StatusDto = StatusDto(), val competitions: List<CompetitionDto> = emptyList())

@Serializable
internal data class StatusDto(val type: StatusTypeDto = StatusTypeDto())

@Serializable
internal data class StatusTypeDto(val state: String = "pre", val shortDetail: String = "", val name: String = "")

@Serializable
internal data class CompetitionDto(val competitors: List<CompetitorDto> = emptyList(), val broadcasts: List<BroadcastDto> = emptyList(), val geoBroadcasts: List<GeoDto> = emptyList())

@Serializable
internal data class CompetitorDto(val homeAway: String = "", val score: String = "", val team: TeamDto? = null)

@Serializable
internal data class TeamDto(val displayName: String = "", val shortDisplayName: String = "", val logo: String? = null, val color: String? = null)

@Serializable
internal data class BroadcastDto(val names: List<String> = emptyList())

@Serializable
internal data class GeoDto(val media: MediaDto = MediaDto())

@Serializable
internal data class MediaDto(val shortName: String = "")

/**
 * Marcadores del servicio que usa la propia web de ESPN. No está documentado ni es oficial para
 * terceros: puede cambiar o cerrarse sin aviso, así que todos los campos son opcionales.
 */
class Scoreboard(private val client: OkHttpClient, private val baseUrl: String) {
    /** Lo que se pudo leer; si una liga falla, las demás siguen. Falla solo si no contesta ninguna. */
    suspend fun load(leagues: List<League>): Map<League, List<Game>> = coroutineScope {
        var error: Exception? = null
        val out = leagues.map { league ->
            async {
                try {
                    league to parse(league, Network.getText(client, "$baseUrl${league.path}/scoreboard"))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = e
                    null
                }
            }
        }.awaitAll().filterNotNull().toMap()
        if (out.isEmpty() && leagues.isNotEmpty()) throw error ?: UserFacingException(tr("No hay marcadores", "No scores"))
        out
    }

    companion object {
        fun parse(league: League, text: String): List<Game> =
            Network.json.decodeFromString(BoardDto.serializer(), text).events.mapNotNull { game(league, it) }

        private fun game(league: League, e: EventDto): Game? {
            if (e.id.isEmpty()) return null
            val main = e.competitions.firstOrNull()
            val teams = main?.competitors.orEmpty().filter { it.team != null }.takeIf { it.size == 2 && e.competitions.size == 1 }
            val home = teams?.firstOrNull { it.homeAway == "home" } ?: teams?.get(0)
            val away = teams?.firstOrNull { it !== home }
            val type = e.status.type
            return Game(
                id = "${league.id}:${e.id}",
                league = league,
                state = when {
                    // Aplazado o cancelado viene como «post», sin marcador que enseñar.
                    type.state == "in" -> GameState.LIVE
                    type.state == "post" -> GameState.FINAL
                    else -> GameState.UPCOMING
                },
                startsAt = time(e.date),
                title = e.name.ifEmpty { e.shortName },
                away = away?.let(::side),
                home = home?.let(::side),
                clock = type.shortDetail,
                broadcasts = e.competitions.flatMap { c -> c.broadcasts.flatMap { it.names } + c.geoBroadcasts.map { it.media.shortName } }
                    .filter { it.isNotBlank() }.distinct(),
            )
        }

        private fun side(c: CompetitorDto): Side? = c.team?.let { t ->
            Side(t.displayName, t.shortDisplayName.ifEmpty { t.displayName }, t.logo, t.color?.toLongOrNull(16)?.let { 0xFF000000 or it }, c.score)
        }

        /** «2026-12-26T18:00Z», a veces con segundos. */
        internal fun time(s: String): Long = listOf("yyyy-MM-dd'T'HH:mm'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'").firstNotNullOfOrNull { f ->
            runCatching { SimpleDateFormat(f, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(s)?.time }.getOrNull()
        } ?: 0L
    }
}
