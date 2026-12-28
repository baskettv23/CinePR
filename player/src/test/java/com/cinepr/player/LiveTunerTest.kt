package com.cinepr.player

import com.cinepr.player.LiveTuner.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTunerTest {
    @Test
    fun cadaCorteAumentaLaReserva() {
        val t = LiveTuner()
        val first = t.reserveMs
        assertEquals(Step.WAIT, t.stalled(0))
        val second = t.reserveMs
        t.stalled(10_000)
        assertTrue(first < second && second < t.reserveMs)
        repeat(20) { t.stalled(20_000) }
        assertTrue(t.reserveMs <= 15_000)
    }

    @Test
    fun muchosCortesSeguidosPidenOtroEnlace() {
        val t = LiveTuner()
        listOf(0L, 30_000L, 60_000L).forEach { assertEquals(Step.WAIT, t.stalled(it)) }
        assertEquals(Step.SWITCH, t.stalled(90_000))
        t.changed()
        assertEquals(Step.WAIT, t.stalled(95_000))
    }

    @Test
    fun cortesSueltosNoCambianDeEnlace() {
        val t = LiveTuner()
        repeat(12) { assertEquals(Step.WAIT, t.stalled(it * 100_000L)) }
    }

    @Test
    fun reconectaSoloSiDejaDeEntrarVideo() {
        val t = LiveTuner()
        // Entra poco a poco: se espera.
        for (s in 0..20) assertEquals(Step.WAIT, t.loading(s * 1000L, s * 400L))
        for (s in 21..28) assertEquals(Step.WAIT, t.loading(s * 1000L, 8_000L))
        assertEquals(Step.RECONNECT, t.loading(29_000, 8_000L))
        t.playing()
        assertEquals(Step.WAIT, t.loading(90_000, 0))
    }
}
