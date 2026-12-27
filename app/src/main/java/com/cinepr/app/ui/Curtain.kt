package com.cinepr.app.ui

import android.os.SystemClock
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.cinepr.core.Season
import kotlinx.coroutines.delay

/**
 * Lo que puede tapar la app entera: la entrada y el protector de pantalla. La actividad le pasa
 * cada tecla y cada toque; el que quita el telón no llega a lo que hay detrás.
 */
class Curtain(intro: Boolean, val season: Season = Season.NONE, private val idleMs: Long = IDLE_MS) {
    var intro by mutableStateOf(intro)
    var saver by mutableStateOf(false)
    private var touchedAt = SystemClock.elapsedRealtime()
    private var swallowing = false

    fun touch() {
        touchedAt = SystemClock.elapsedRealtime()
    }

    fun open() {
        intro = false
        saver = false
        touch()
    }

    /** true si la pulsación era para quitar el telón y nadie más debe verla. */
    fun intercept(down: Boolean, up: Boolean): Boolean {
        touch()
        if (down && (intro || saver)) {
            open()
            swallowing = true
            return true
        }
        if (!swallowing) return false
        if (up) swallowing = false
        return true
    }

    suspend fun waitUntilIdle(busy: () -> Boolean) {
        touch()
        while (true) {
            delay((idleMs / 4).coerceAtMost(5_000))
            if (busy()) touch()
            if (SystemClock.elapsedRealtime() - touchedAt >= idleMs) break
        }
        saver = true
    }

    companion object {
        const val IDLE_MS = 180_000L
    }
}

val LocalCurtain = staticCompositionLocalOf<Curtain> { error("Sin telón") }

/** Baja el protector tras un rato sin tocar nada. [paused] en pantallas que hay que poder ver quietas. */
@Composable
fun WatchIdle(curtain: Curtain, paused: Boolean) {
    val owner = LocalLifecycleOwner.current
    val view = LocalView.current
    LaunchedEffect(paused, curtain.saver, curtain.intro) {
        if (paused || curtain.saver || curtain.intro) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            curtain.waitUntilIdle { !view.hasWindowFocus() || view.typing() }
        }
    }
}

/** Los diálogos y el teclado van en otra ventana: lo que se pulsa en ellos no pasa por la actividad. */
private fun View.typing() = ViewCompat.getRootWindowInsets(this)?.isVisible(WindowInsetsCompat.Type.ime()) == true
