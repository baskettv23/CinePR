package com.cinepr.sources

import com.cinepr.sources.sports.Channel
import com.cinepr.sources.sports.ChannelText
import com.cinepr.sources.sports.GameState
import com.cinepr.sources.sports.League
import com.cinepr.sources.sports.ListConfig
import com.cinepr.sources.sports.M3u
import com.cinepr.sources.sports.Matcher
import com.cinepr.sources.sports.RawChannel
import com.cinepr.sources.sports.Scoreboard
import com.cinepr.sources.sports.Sport
import com.cinepr.sources.sports.SportsFilter
import com.cinepr.sources.sports.Xtream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsTest {
    private fun pick(name: String, group: String = "", url: String = "http://x/1.ts") = SportsFilter.pick(RawChannel(name, url, group, null))

    @Test
    fun cadaCanalTieneSuOtroFormato() {
        assertEquals("http://srv.tv:80/live/yo/c/12.ts", Xtream.otherFormat("http://srv.tv:80/live/yo/c/12.m3u8"))
        assertEquals("http://srv.tv/live/yo/c/12.m3u8", Xtream.otherFormat("http://srv.tv/live/yo/c/12.ts"))
        assertEquals("http://srv.tv/live/yo/c/12.m3u8", Xtream.otherFormat("http://srv.tv/yo/c/12"))
        assertNull(Xtream.otherFormat("https://srv.tv/canales/espn/index.m3u8"))
    }

    @Test
    fun soloQuedanLosDeportes() {
        assertEquals(Sport.GENERAL, pick("US: ESPN 2 HD", "PUERTO RICO")?.sport)
        assertEquals(Sport.BASKETBALL, pick("NBA TV ᴴᴰ", "USA")?.sport)
        assertEquals(Sport.FOOTBALL, pick("Canal 4", "Fútbol Americano")?.sport)
        assertEquals(Sport.SOCCER, pick("Fútbol 1", "Deportes")?.sport)
        assertEquals(Sport.COMBAT, pick("WWE Network", "Entretenimiento")?.sport)
        assertEquals(Sport.SOCCER, pick("Inter vs Milan", "SERIE A")?.sport)
        assertNull(pick("Rocky (1976)", "Películas"))
        assertNull(pick("Baseball Stories (2019)", "VOD"))
        assertNull(pick("Ballers S01 E02", "Deportes"))
        assertNull(pick("NBA Final 1998", "Deportes", "http://x/movie/u/p/3.mkv"))
        assertNull(pick("HBO", "Entretenimiento"))
        assertNull(pick("El transportador", "Acción"))
        assertNull(pick("##### NBA #####", "NBA"))
        assertNull(pick("PPV 1", "XXX Adultos"))
        assertNull(pick("Fox News", "USA"))
        assertTrue(pick("US: ABC (WABC) New York", "USA")!!.network)
    }

    @Test
    fun leeM3u() {
        val text = """
            #EXTM3U
            #EXTINF:-1 tvg-id="a" tvg-logo="http://l/a.png" group-title="Deportes, HD",Lakers, en vivo
            #EXTVLCOPT:http-user-agent=VLC
            http://x/a.ts
            #EXTINF:-1,Sin grupo
            #EXTGRP:Noticias
            http://x/b.ts|Referer=http://r/&User-Agent=Z
        """.trimIndent()
        val all = M3u.parse(text.lineSequence()).toList()
        assertEquals(listOf("Lakers, en vivo", "Sin grupo"), all.map { it.name })
        assertEquals("Deportes, HD", all[0].group)
        assertEquals("VLC", all[0].headers["User-Agent"])
        assertEquals("http://x/b.ts", all[1].url)
        assertEquals("Noticias", all[1].group)
        assertEquals("http://r/", all[1].headers["Referer"])
    }

    @Test
    fun reconoceLaCuentaDentroDelEnlace() {
        val a = Xtream.account(ListConfig(m3u = "http://srv.tv:8080/get.php?username=yo&password=c%26l&type=m3u_plus&output=ts"))!!
        assertEquals("http://srv.tv:8080/player_api.php?username=yo&password=c%26l&action=get_live_streams", a.api("get_live_streams").toString())
        assertEquals("http://srv.tv:8080/live/yo/c&l/7.ts", a.live("7", "ts"))
        assertEquals("http://srv.tv:80/player_api.php".replace(":80", ""), Xtream.account(ListConfig(server = "srv.tv/", user = "a", pass = "b"))!!.api(null).toString().substringBefore('?'))
        assertNull(Xtream.account(ListConfig(m3u = "http://srv.tv/lista.m3u")))
    }

    private val board = """{"events":[{"id":"1","date":"2026-12-26T18:00Z","name":"Memphis Grizzlies at LA Clippers",
        "status":{"type":{"state":"in","shortDetail":"3:55 - 4th","completed":false}},
        "competitions":[{"competitors":[
          {"homeAway":"home","score":"85","team":{"displayName":"LA Clippers","shortDisplayName":"Clippers","logo":"http://l/c.png","color":"12173f"}},
          {"homeAway":"away","score":"106","team":{"displayName":"Memphis Grizzlies","shortDisplayName":"Grizzlies"}}],
          "broadcasts":[{"market":"national","names":["ESPN2"]}],"geoBroadcasts":[{"media":{"shortName":"NBA League Pass"}}]}]},
        {"id":"2","date":"mal","name":"UFC 1: A vs. B","competitions":[{"competitors":[{"athlete":{"displayName":"A"}},{"athlete":{"displayName":"B"}}]}]}]}"""

    @Test
    fun leeMarcadores() {
        val (game, night) = Scoreboard.parse(League.all.first { it.id == "nba" }, board)
        assertEquals(GameState.LIVE, game.state)
        assertEquals("Clippers", game.home?.short)
        assertEquals("106", game.away?.score)
        assertEquals(0xFF12173F, game.home?.color)
        assertEquals(1_798_308_000_000, game.startsAt)
        assertEquals(listOf("ESPN2", "NBA League Pass"), game.broadcasts)
        assertNull(night.home)
        assertEquals("UFC 1: A vs. B", night.title)
        assertEquals(GameState.UPCOMING, night.state)
    }

    @Test
    fun encuentraElCanalDelPartido() {
        val game = Scoreboard.parse(League.all.first { it.id == "nba" }, board).first()
        val channels = listOf("US: ESPN HD", "US: ESPN 2 SD", "US: ESPN 2 FHD", "UK: ESPN 2", "NBA 04: Grizzlies vs Clippers", "NBA LA Clippers", "NBA League Pass 3", "ESPN Deportes", "MLB Network")
            .map { pick(it, "SPORTS")!! }
        val found = Matcher.find(game, channels)
        assertEquals(listOf("NBA 04: Grizzlies vs Clippers", "US: ESPN 2 FHD", "US: ESPN 2 SD", "NBA LA Clippers", "UK: ESPN 2"), found.map { it.channel.name })
        assertTrue(found[1].sure)
        assertTrue(!found[3].sure)
    }

    @Test
    fun limpiaNombres() {
        assertEquals("ESPN2", ChannelText.core(ChannelText.normal("USA | ESPN 2 ᶠᴴᴰ")))
        assertEquals("FS1", ChannelText.core(ChannelText.normal("US: Fox Sports 1 HD")))
        assertEquals("FHD", Channel("ESPN FHD", "u").quality)
    }
}
