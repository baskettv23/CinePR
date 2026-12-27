package com.cinepr.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.viewinterop.AndroidView
import com.cinepr.app.R
import com.cinepr.core.Season
import com.cinepr.player.FilmView

private const val FADE_MS = 700

/** El vídeo de cada época, apaisado o vertical. */
private fun film(season: Season, wide: Boolean): Int = when (season) {
    Season.NONE -> if (wide) R.raw.entrada_wide else R.raw.entrada_tall
    Season.CHRISTMAS -> if (wide) R.raw.navidad_wide else R.raw.navidad_tall
    Season.NEW_YEAR -> if (wide) R.raw.ano_wide else R.raw.ano_tall
    Season.KINGS -> if (wide) R.raw.reyes_wide else R.raw.reyes_tall
    Season.HALLOWEEN -> if (wide) R.raw.halloween_wide else R.raw.halloween_tall
}

/**
 * Entrada de cine: un vídeo propio con su música en el mismo archivo, para que imagen y sonido no
 * se separen aunque el equipo tenga las animaciones aceleradas. Cualquier tecla la salta.
 */
@Composable
fun Intro(season: Season, onEnd: () -> Unit) {
    BackHandler(onBack = onEnd)
    val settings = LocalSettings.current
    val wide = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    val video = remember { film(if (settings.seasonalIntro) season else Season.NONE, wide) }
    var ended by remember { mutableStateOf(false) }
    var cover by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(ended) {
        if (!ended) return@LaunchedEffect
        // El vídeo acaba en negro; el menú aparece por debajo. Con reloj propio, no con el de las animaciones.
        val start = withFrameNanos { it }
        while (cover > 0f) cover = 1f - (withFrameNanos { it } - start) / 1_000_000f / FADE_MS
        onEnd()
    }
    Box(Modifier.fillMaxSize().clearAndSetSemantics { }.graphicsLayer { alpha = cover.coerceIn(0f, 1f) }.background(Color.Black)) {
        AndroidView(factory = { FilmView(it, video, settings.introSound) { ended = true } }, modifier = Modifier.fillMaxSize(), onRelease = { it.release() })
    }
}
