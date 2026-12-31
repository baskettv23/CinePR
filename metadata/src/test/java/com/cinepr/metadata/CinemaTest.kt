package com.cinepr.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CinemaTest {
    private val base = "https://cine.x/barceloneta/"

    @Test
    fun leeTandasYProximas() {
        val html = """<h1>Showtimes</h1><h2>Showtimes</h2><h3>Barceloneta</h3><h4>Friday, January 1, 2027</h4><h5>Uno &amp; Dos</h5><ul><li><a href="${base}checkout/showing/uno/11/">3:00 pm</a></li><li><a href="${base}checkout/showing/uno/12/">4:10 pm</a></li></ul>
<h5>Mala</h5><ul><li><a href="https://otro.x/checkout/showing/mala/9/">1:00 pm</a></li></ul><h4>Saturday, January 2, 2027</h4><h5>Uno &amp; Dos</h5><ul><li><a href="${base}checkout/showing/uno/13/">5:00 pm</a></li></ul>
<h2>COMING SOON</h2><p>COMING SOON
<a href="${base}movie/la-esquina/">La Esquina &#39;tá en Candela</a> - <a href="${base}movie/fing/">FING!</a></p><h2>Footer</h2><p><a href="${base}movie/no/">No</a></p>"""
        val b = CinemaReader.board(html, base)
        assertEquals(listOf("2027-01-01", "2027-01-02"), b.days.map { it.date })
        assertEquals(CinemaRow("uno", "Uno & Dos", listOf(Showing("3:00 PM", base + "checkout/showing/uno/11/"), Showing("4:10 PM", base + "checkout/showing/uno/12/"))), b.days[0].rows.single())
        assertEquals(listOf("La Esquina 'tá en Candela", "FING!"), b.soon.map { it.name })
        assertEquals(CinemaBoard(), CinemaReader.board("<html>Loading...</html>", base))
    }

    @Test
    fun leeLaFicha() {
        val f = CinemaReader.film("""<h1 itemprop="name">Popiwa</h1><span itemprop="description">Tres amigos.</span><span itemprop="genre">Comedy</span><span itemprop="duration">PT1H30M</span><span itemprop="contentRating">NR</span><span itemprop="dateCreated">2026-12-31</span><div itemprop="actor" itemscope itemtype="https://schema.org/Person"><span itemprop="name">Carlos &#39;Caramelo&#39; Cruz</span></div><a itemprop="image" href="https://i.x/abc?fit=crop&w=1000&h=500">x</a>""", "popiwa")!!
        assertEquals(listOf("Popiwa", "Comedy", "NR", "2026-12-31"), listOf(f.name, f.genre, f.rating, f.release))
        assertEquals(90, f.minutes)
        assertEquals(listOf("Carlos 'Caramelo' Cruz"), f.cast)
        assertTrue(f.image!!.startsWith("https://i.x/abc?fit=crop&w=342&h=513"))
        assertNull(CinemaReader.film("<html></html>", "x"))
    }

    @Test
    fun soloAceptaLaMismaPelicula() {
        val film = CinemaFilm("river", "River", release = "2027-01-14")
        val old = TmdbItem(id = 1, title = "River", releaseDate = "2015-01-01")
        val other = TmdbItem(id = 2, title = "River Wild", releaseDate = "2027-01-14")
        val good = TmdbItem(id = 3, title = "El río", originalTitle = "River", releaseDate = "2026-11-02")
        assertEquals(3, CinemaReader.pick(listOf(old, other, good), film)?.id)
        assertNull(CinemaReader.pick(listOf(old, other), film))
    }

    /** Con las páginas de verdad, si están a mano. */
    @Test
    fun leeLaWebDelCine() {
        val file = File("/tmp/tandas.html")
        org.junit.Assume.assumeTrue(file.exists())
        val b = CinemaReader.board(file.readText(), "https://home.caribbeancinemas.com/barceloneta/")
        println("CINE dias ${b.days.map { d -> d.date to d.rows.map { it.name + " " + it.showings.size } }} pronto ${b.soon}")
        println("CINE ficha ${CinemaReader.film(File("/tmp/peli.html").readText(), "x")}")
        assertTrue(b.days.isNotEmpty() || b.soon.isNotEmpty())
    }
}
