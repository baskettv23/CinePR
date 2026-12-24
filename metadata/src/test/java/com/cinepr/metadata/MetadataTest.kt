package com.cinepr.metadata

import com.cinepr.core.MediaType
import com.cinepr.core.Network
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MetadataTest {
    @Test
    fun reconoceIds() {
        assertEquals(SearchInput.Imdb("tt0017136"), SearchInput.parse(" https://www.imdb.com/title/tt0017136/ "))
        assertEquals(SearchInput.Tmdb(MediaType.TV, 1399), SearchInput.parse("tmdb:tv:1399"))
        assertEquals(SearchInput.Tmdb(MediaType.MOVIE, 19), SearchInput.parse("https://www.themoviedb.org/movie/19-metropolis"))
        assertEquals(SearchInput.Text("Coco"), SearchInput.parse("Coco "))
    }

    @Test
    fun estrenosDeSeriesUsanSuCampoDeFecha() {
        val q = MetadataRepository.discoverQuery(MediaType.TV, Catalog.RECENT, 18, 2, "2026-12-24")
        assertEquals("first_air_date.desc", q["sort_by"])
        assertEquals("2026-12-24", q["first_air_date.lte"])
        assertEquals("18", q["with_genres"])
        assertFalse("primary_release_date.lte" in q)
    }

    @Test
    fun elPerfilDeNinosFiltraSiempre() {
        val movie = MetadataRepository.discoverQuery(MediaType.MOVIE, Catalog.TRENDING, 35, 1, "2026-01-01", kids = true)
        assertEquals("PG", movie["certification.lte"])
        assertEquals("35", movie["with_genres"])
        assertEquals("10762|10751", MetadataRepository.discoverQuery(MediaType.TV, Catalog.POPULAR, 80, 1, "2026-01-01", kids = true)["with_genres"])
    }

    @Test
    fun prefiereElTrailerDoblado() {
        fun v(k: String, t: String, l: String, site: String = "YouTube") = TmdbVideo(k, site, t, l)
        val all = listOf(v("a", "Trailer", "en"), v("b", "Teaser", "es"), v("c", "Trailer", "es"), v("d", "Clip", "es"), v("e", "Trailer", "es", "Vimeo"))
        assertEquals("c", MetadataRepository.pickTrailer(all, "es"))
        assertEquals("b", MetadataRepository.pickTrailer(all.take(2), "es"))
        assertEquals("a", MetadataRepository.pickTrailer(all.take(1), "es"))
        assertEquals(null, MetadataRepository.pickTrailer(all.takeLast(2), "es"))
    }

    @Test
    fun limpiaNombresDeSaga() {
        assertEquals("Toy Story", SagaNames.clean("Toy Story - Colección"))
        assertEquals("Insidious", SagaNames.clean("Insidious Collection"))
        assertEquals("Alien", SagaNames.clean("Colección Alien"))
        assertEquals("Star Trek: Alternate Reality", SagaNames.clean("Star Trek: Alternate Reality Collection"))
    }

    @Test
    fun noConfundeSagasDeNombreCorto() {
        fun hit(id: Int, n: String) = TmdbCollectionHit(id, n)
        val hits = listOf(hit(1, "It Happened Collection"), hit(2, "It Collection"))
        assertEquals(2, SagaNames.pick(hits, "It Collection")?.id)
        assertEquals(null, SagaNames.pick(listOf(hit(3, "Scary Cars Collection")), "Cars Collection"))
        assertEquals(4, SagaNames.pick(listOf(hit(4, "Fast and Furious Saga")), "The Fast and the Furious Collection")?.id)
    }

    @Test
    fun ordenaLaSagaYMarcaLasNoEstrenadas() {
        val movies = MetadataRepository.arrange(
            listOf(TmdbItem(3, "C"), TmdbItem(2, "B", releaseDate = "2013-09-12"), TmdbItem(1, "A", releaseDate = "2010-09-14"), TmdbItem(2, "B"), TmdbItem(4, "D", releaseDate = "2027-08-01")),
            today = "2026-12-24",
        )
        assertEquals(listOf(1, 2, 4, 3), movies.map { it.title.id })
        assertEquals(listOf(true, true, false, false), movies.map { it.released })
    }

    @Test
    fun catalogoDeSagasSinClavesRepetidas() {
        val keys = SagaCatalog.all.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(keys.size > 150)
        assertTrue(keys.none { it.isEmpty() })
    }

    @Test
    fun leeFichaConCamposNulos() {
        val d = Network.json.decodeFromString(
            TmdbDetail.serializer(),
            """{"id":19,"title":"Metrópolis","overview":null,"release_date":"1927-02-06","vote_average":null,"otro":1}""",
        )
        val t = d.toTitle(MediaType.MOVIE)
        assertEquals("1927", t.year)
        assertTrue(t.overview.isEmpty())
    }
}
