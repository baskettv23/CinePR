package com.cinepr.debrid

import com.cinepr.core.Network
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DebridTest {
    private data class F(val name: String, val size: Long)

    private val pack = listOf(
        F("Show/info.txt", 1), F("Show/Show.S01E01.mkv", 900), F("Show/Show.S01E10.mkv", 950), F("Show/Show.S01E02.mkv", 800),
        F("Show/sample.mkv", 5000),
    )

    private fun pick(h: FileHint, files: List<F> = pack) = FilePicker.pick(files, h, F::name, F::size)?.name

    @Test
    fun eligeEpisodioSinConfundir1Con10() {
        assertEquals("Show/Show.S01E01.mkv", pick(FileHint(season = 1, episode = 1)))
        assertEquals("Show/Show.S01E10.mkv", pick(FileHint(season = 1, episode = 10)))
        assertTrue(FilePicker.isEpisode("show 1x02.mkv", 1, 2))
        assertFalse(FilePicker.isEpisode("show 11x02.mkv", 1, 2))
    }

    @Test
    fun elNombreMandaSobreElIndice() {
        assertEquals("Show/Show.S01E02.mkv", pick(FileHint(fileName = "show.s01e02.mkv", fileIndex = 1)))
        assertEquals("Show/Show.S01E01.mkv", pick(FileHint(fileIndex = 1)))
    }

    @Test
    fun sinPistasEligeElMasGrandeEIgnoraMuestras() {
        assertEquals("Show/Show.S01E10.mkv", pick(FileHint(fileIndex = 0)))
        assertNull(pick(FileHint(), listOf(F("a.rar", 10))))
    }

    @Test
    fun leeLosListosDeTorBoxEnSusDosFormatos() {
        fun parse(s: String) = cachedHashes(Network.json.parseToJsonElement(s))
        assertEquals(setOf("aa", "bb"), parse("""[{"hash":"AA","name":"x"},{"hash":"bb"},{"name":"sin hash"}]"""))
        assertEquals(setOf("aa"), parse("""{"AA":{"name":"x"}}"""))
        assertEquals(emptySet<String>(), parse("null"))
    }

    @Test
    fun hashDelMagnet() {
        assertEquals("abcdef0123456789abcdef0123456789abcdef01", Magnet.hash("magnet:?xt=urn:btih:ABCDEF0123456789ABCDEF0123456789ABCDEF01&dn=x"))
    }

    @Test
    fun torboxListoSoloSiEstaTerminadoYPresente() {
        val t = Network.json.decodeFromString(
            TbTorrent.serializer(),
            """{"id":5,"name":"x","download_finished":true,"download_present":false,"files":null,"download_state":null}""",
        )
        assertFalse(t.ready)
    }

    @Test
    fun laConexionPropiaSoloSeUsaSiSeActivoYSeEligio() {
        assertTrue(DebridManager.usesOwn("local", allowLocal = true, anyService = true))
        assertTrue(DebridManager.usesOwn("realdebrid", allowLocal = true, anyService = false))
        assertFalse(DebridManager.usesOwn("torbox", allowLocal = true, anyService = true))
        assertFalse(DebridManager.usesOwn("local", allowLocal = false, anyService = true))
        assertFalse(DebridManager.usesOwn("local", allowLocal = false, anyService = false))
    }
}
