package com.cinepr.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TorrentTest {
    @Test
    fun cuentaLasPiezasDeUnArchivoQueNoEmpiezaEnElBorde() {
        // Archivo de 100 bytes que empieza en el byte 25 de un torrent con piezas de 10.
        val p = Pieces(25, 100, 10)
        assertEquals(2, p.at(0))
        assertEquals(12, p.at(99))
        assertEquals(5, p.endOf(2))
        assertEquals(listOf(2, 3), p.start(10))
        assertEquals(listOf(11, 12), p.window(11, 1000))
    }

    @Test
    fun entiendeLosSaltos() {
        assertEquals(100L to 999L, StreamServer.parseRange("bytes=100-", 1000))
        assertEquals(100L to 199L, StreamServer.parseRange("bytes=100-199", 1000))
        assertEquals(0L to 999L, StreamServer.parseRange("bytes=0-5000", 1000))
        assertNull(StreamServer.parseRange("bytes=1000-", 1000))
        assertNull(StreamServer.parseRange(null, 1000))
    }

    @Test
    fun aceptaIdentificadoresEnBase32() {
        assertEquals("0000000000000000000000000000000000000000", LocalTorrents.hexHash("a".repeat(32)))
        assertEquals("ff".repeat(20), LocalTorrents.hexHash("7".repeat(32)))
        assertEquals("ab".repeat(20), LocalTorrents.hexHash("AB".repeat(20)))
        assertNull(LocalTorrents.hexHash("zz"))
    }
}
