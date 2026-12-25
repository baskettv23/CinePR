package com.cinepr.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CoreTest {
    @Test
    fun soloSeAbreConLaClaveDelQr() {
        val key = TransferCrypto.newKey()
        assertEquals(32, key.length)
        val sealed = TransferCrypto.seal(key, "hola".toByteArray())
        assertArrayEquals("hola".toByteArray(), TransferCrypto.open(key, sealed))
        assertThrows(Exception::class.java) { TransferCrypto.open(TransferCrypto.newKey(), sealed) }
    }

    @Test
    fun escribeElDesfaseDeLosSubtitulos() {
        assertEquals(listOf("0 s", "+0.5 s", "-1.25 s", "+10 s"), listOf(0L, 500L, -1250L, 10_000L).map(SubtitleLook::offsetText))
    }

    @Test
    fun alUnirListasNoSePierdeNadaYGanaLoMasReciente() {
        fun t(id: Int) = Title(id, MediaType.MOVIE, "t$id")
        val here = LibraryData(listOf(t(1)), listOf(WatchEntry("movie:1", t(1), positionMs = 5, updatedAt = 1)), setOf("movie:9"))
        val other = LibraryData(listOf(t(1), t(2)), listOf(WatchEntry("movie:1", t(1), positionMs = 80, updatedAt = 2)), setOf("movie:8"))
        val r = here.merge(other)
        assertEquals(listOf(1, 2), r.saved.map { it.id })
        assertEquals(80L, r.watching.single().positionMs)
        assertEquals(setOf("movie:8", "movie:9"), r.seen)
    }
}
