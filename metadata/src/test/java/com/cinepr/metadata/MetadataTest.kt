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
