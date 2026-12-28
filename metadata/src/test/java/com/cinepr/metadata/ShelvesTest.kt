package com.cinepr.metadata

import com.cinepr.core.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class ShelvesTest {
    private val json = """[
      {"title":"Genres","folders":[
        {"title":"Action","tileShape":"LANDSCAPE","hideTitle":true,"coverImageUrl":"https://a/b.webp","sources":[
          {"title":"New Movies","sortBy":"primary_release_date.desc","tmdbId":null,"filters":{"year":2026,"withGenres":"28","voteCountGte":20,"withOriginalLanguage":"en"},"provider":"tmdb","mediaType":"MOVIE","tmdbSourceType":"DISCOVER"},
          {"title":"Top Rated Series","sortBy":"vote_average.desc","tmdbId":null,"filters":{"releaseDateGte":"2010-01-01"},"provider":"tmdb","mediaType":"TV","tmdbSourceType":"DISCOVER"}]},
        {"title":"Roto","sources":[{"provider":"addon","addonId":"x","catalogId":"mdblist.1","type":"movie"}]}]},
      {"title":"Legendary Directors","folders":[{"title":"Wes Anderson","tileShape":"POSTER","sources":[{"provider":"addon","addonId":"x","catalogId":"mdblist.2","type":"movie"}]}]},
      {"title":"Streaming Services","folders":[{"title":"Netflix","catalogSources":[{"addonId":"pw.ers.netflix-catalog","catalogId":"nfx","type":"series"}]}]},
      {"title":"Studios","folders":[{"title":"DC","sources":[{"title":"Rocky Collection","tmdbId":"429","filters":{},"provider":"tmdb","mediaType":"MOVIE","tmdbSourceType":"COMPANY"}]}]},
      {"title":"Awards","folders":[{"title":"Oscars","sources":[{"provider":"trakt","traktListId":1}]}]}]"""

    @Test
    fun leeLoQueSePuedeMostrarYCuentaElResto() {
        val pack = ShelfReader.parse(json)
        assertEquals(listOf("Géneros", "Directores", "Servicios de streaming", "Estudios"), pack.shelves.map { it.title })
        assertEquals(2, pack.skipped)
        assertEquals("Acción", pack.shelves[0].folders[0].title)
        assertEquals(listOf("Películas nuevas", "Series mejor valoradas"), pack.shelves[0].folders[0].sources.map { it.title })
        assertEquals(ShelfKind.DIRECTOR, pack.shelves[1].folders[0].sources[0].kind)
        assertEquals("Wes Anderson", pack.shelves[1].folders[0].sources[0].name)
        assertEquals("8", pack.shelves[2].folders[0].sources[0].filters["withWatchProviders"])
        assertEquals("Rocky", pack.shelves[3].folders[0].sources[0].title)
        assertEquals("429", ShelfReader.query(pack.shelves[3].folders[0].sources[0], 1, "2026-12-27")["with_companies"])
    }

    @Test
    fun traduceLosFiltrosATmdb() {
        val (movies, shows) = ShelfReader.parse(json).shelves[0].folders[0].sources
        val a = ShelfReader.query(movies, 2, "2026-12-27")
        assertEquals("2026", a["primary_release_year"])
        assertEquals("28", a["with_genres"])
        assertEquals("20", a["vote_count.gte"])
        assertEquals("en", a["with_original_language"])
        assertEquals("2026-12-27", a["primary_release_date.lte"])
        assertEquals("2", a["page"])
        val b = ShelfReader.query(shows, 1, "2026-12-27")
        assertEquals("2010-01-01", b["first_air_date.gte"])
        assertEquals("200", b["vote_count.gte"])
        assertNull(b["first_air_date.lte"])
    }

    @Test
    fun nombres() {
        assertEquals("Películas de los 2010 populares", ShelfNames.source("Popular 2010s Movies"))
        assertEquals("Películas de acción nuevas", ShelfNames.source("New Action Movies"))
        assertEquals("Most Popular of the Decade", ShelfNames.source("Most Popular of the Decade"))
        assertEquals("Años 90", ShelfNames.folder("90s Movies"))
        assertEquals("🎬 Sagas de acción", ShelfNames.folder("🎬 Action Collections"))
        assertEquals("Al Pacino", ShelfNames.folder("Al Pacino"))
    }

    @Test
    fun ordenaFilmografias() {
        fun t(id: Int, votes: Int, avg: Double, date: String) = TmdbItem(id = id, voteCount = votes, voteAverage = avg, releaseDate = date)
        val all = listOf(t(1, 500, 6.0, "2001-01-01"), t(2, 5, 9.9, "2020-01-01"), t(3, 200, 8.0, "2030-01-01"), t(1, 500, 6.0, "2001-01-01"))
        assertEquals(listOf(1, 3, 2), ShelfReader.arrange(all, "popularity.desc", "2026-12-27").map { it.id })
        assertEquals(listOf(3, 1), ShelfReader.arrange(all, "vote_average.desc", "2026-12-27").map { it.id })
        assertEquals(listOf(2, 1), ShelfReader.arrange(all, "primary_release_date.desc", "2026-12-27").map { it.id })
    }

    /** Con el archivo publicado por Kaptain, si está a mano: no se guarda en el repositorio porque es suyo. */
    @Test
    fun leeElArchivoPublicado() {
        val file = File("/tmp/kaptain.json")
        assumeTrue(file.exists())
        val pack = ShelfReader.parse(file.readText())
        println("KAPTAIN ${pack.shelves.map { "${it.title} ${it.folders.size}" }} saltadas ${pack.skipped}")
        println("NOMBRES ${pack.shelves.flatMap { it.folders }.flatMap { f -> f.sources.map { it.title } }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(60)}")
        assertTrue(pack.folders > 300)
        assertTrue(pack.shelves.flatMap { it.folders }.flatMap { it.sources }.none { it.type == MediaType.TV && it.kind == ShelfKind.COLLECTION })
    }
}
