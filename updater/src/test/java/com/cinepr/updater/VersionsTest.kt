package com.cinepr.updater

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionsTest {
    @Test
    fun comparaPorNumeroYNoPorTexto() {
        assertTrue(Versions.compare("v1.0.12", "1.0.9") > 0)
        assertEquals(0, Versions.compare("v1.0", "1.0.0"))
        assertTrue(Versions.compare("1.0.3", "1.1.0") < 0)
    }
}
