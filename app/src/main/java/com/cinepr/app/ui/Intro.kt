package com.cinepr.app.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinepr.app.R
import kotlinx.coroutines.delay

private const val INTRO_MS = 7_000

/** Tramo de la entrada entre [from] y [to], de 0 a 1. */
private fun part(t: Float, from: Float, to: Float) = ((t - from) / (to - from)).coerceIn(0f, 1f)

/** Una marquesina de cine que se enciende letra a letra mientras canta el coquí. Cualquier tecla la salta. */
@Composable
fun Intro(onEnd: () -> Unit) {
    BackHandler(onBack = onEnd)
    val p = LocalPalette.current
    val wide = isWide()
    val t = remember { Animatable(0f) }
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Al abrir, la app aún está cargando y se saltaría imágenes: se espera a que dibuje con soltura.
        repeat(10) { withFrameNanos { } }
        delay(400)
        ready = true
        t.animateTo(1f, tween(INTRO_MS, easing = LinearEasing))
        onEnd()
    }
    if (ready && LocalSettings.current.introSound) CoquiSound()

    Box(
        Modifier.fillMaxSize().clearAndSetSemantics { }.graphicsLayer {
            val out = part(t.value, 0.9f, 1f)
            alpha = 1f - out
            scaleX = 1f + out * 0.12f
            scaleY = scaleX
        }.background(p.room),
        contentAlignment = Alignment.Center,
    ) {
        if (p.scenes) {
            Image(painterResource(Scene.SAN_JUAN.image(wide)), null, Modifier.fillMaxSize().graphicsLayer { alpha = 0.55f * part(t.value, 0.1f, 0.6f) }, contentScale = ContentScale.Crop)
        }
        // La luz del cartel sobre la sala.
        Box(Modifier.fillMaxSize().drawBehind {
            val on = part(t.value, 0.12f, 0.5f)
            drawRect(Brush.radialGradient(listOf(p.second.copy(alpha = 0.30f * on), Color.Transparent), radius = size.maxDimension * 0.42f))
        })
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            val size = if (wide) 84.sp else 50.sp
            val letters = Type.marquee.copy(fontSize = size, lineHeight = size)
            Row(
                Modifier.background(p.roomRaised, RoundedCornerShape(18.dp)).drawBehind { bulbs(t.value, p.second) }
                    .padding(horizontal = if (wide) 54.dp else 34.dp, vertical = if (wide) 38.dp else 28.dp),
            ) {
                "CINEPR".forEachIndexed { i, c ->
                    Text(
                        c.toString(), style = letters, color = if (i < 4) p.text else p.accent,
                        modifier = Modifier.graphicsLayer { alpha = neon(t.value, 0.12f + i * 0.06f) },
                    )
                }
            }
            Row(
                Modifier.graphicsLayer {
                    val on = part(t.value, 0.52f, 0.62f)
                    alpha = on
                    translationY = (1f - on) * 24.dp.toPx()
                },
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                PuertoRicoFlag(if (wide) 40.dp else 30.dp)
                Text("by Danny Mamba", style = Type.section, color = p.text)
            }
        }
    }
}

/** Como un tubo de neón: parpadea dos veces antes de quedarse encendido. */
private fun neon(t: Float, start: Float): Float = when (t - start) {
    in Float.NEGATIVE_INFINITY..0f -> 0.10f
    in 0f..0.02f -> 0.9f
    in 0.02f..0.04f -> 0.25f
    in 0.04f..0.055f -> 0.8f
    in 0.055f..0.07f -> 0.4f
    else -> 1f
}

/** Bombillas alrededor del cartel: se encienden en orden y luego corren. */
private fun DrawScope.bulbs(t: Float, color: Color) {
    val m = 13.dp.toPx()
    val w = size.width - 2 * m
    val h = size.height - 2 * m
    val round = 2 * (w + h)
    val count = (round / 24.dp.toPx()).toInt() / 3 * 3
    val lit = part(t, 0.02f, 0.34f) * count
    val step = (t * INTRO_MS / 240).toInt()
    for (i in 0 until count) {
        val d = round * i / count
        val at = when {
            d < w -> Offset(m + d, m)
            d < w + h -> Offset(m + w, m + d - w)
            d < 2 * w + h -> Offset(m + w - (d - w - h), m + h)
            else -> Offset(m, m + h - (d - 2 * w - h))
        }
        val on = when {
            i >= lit -> 0.12f
            t < 0.36f -> 1f
            else -> if ((i + step) % 3 == 0) 0.3f else 1f
        }
        drawCircle(color.copy(alpha = 0.22f * on), 8.dp.toPx(), at)
        drawCircle(color.copy(alpha = on), 3.6.dp.toPx(), at)
    }
}

@Composable
private fun CoquiSound() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        // Un móvil en silencio o en vibración no debe cantar.
        val sound = if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) null else runCatching {
            MediaPlayer.create(
                context, R.raw.coqui,
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                audio.generateAudioSessionId(),
            )
        }.getOrNull()
        sound?.setVolume(0.6f, 0.6f)
        sound?.start()
        onDispose { sound?.release() }
    }
}
