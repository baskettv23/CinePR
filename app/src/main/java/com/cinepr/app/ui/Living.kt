package com.cinepr.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.cinepr.core.Tones
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sin
import kotlin.random.Random

/** Color que una pantalla pone detrás de todo, incluida la barra de estado; null = el del tema. */
val LocalRoomTint = staticCompositionLocalOf<MutableState<Color?>> { error("Sin fondo") }

/** El tema con los colores del póster, o el de siempre mientras no se sabe o si es casi gris. */
@Composable
fun posterPalette(poster: String?): Palette {
    val base = LocalPalette.current
    val on = LocalSettings.current.livingDetails
    val context = LocalContext.current
    val tint = LocalRoomTint.current
    val scheme by produceState<Tones.Scheme?>(null, poster, base.id, on) {
        value = null
        if (!on || poster == null) return@produceState
        // Hardware no: esas imágenes no dejan leer sus píxeles.
        val r = context.imageLoader.execute(ImageRequest.Builder(context).data(poster).size(64, 96).allowHardware(false).build())
        value = (r as? SuccessResult)?.let { ok ->
            withContext(Dispatchers.Default) {
                val b = ok.drawable.toBitmap(40, 60)
                val pixels = IntArray(b.width * b.height)
                b.getPixels(pixels, 0, b.width, 0, 0, b.width, b.height)
                Tones.dominant(pixels)?.let { Tones.scheme(it, base.light, base.id == Palettes.apagon.id) }
            }
        }
    }
    DisposableEffect(scheme) {
        tint.value = scheme?.let { Color(it.room) }
        onDispose { tint.value = null }
    }
    val s = scheme ?: return base
    return remember(s, base) { base.copy(room = Color(s.room), roomRaised = Color(s.raised), accent = Color(s.accent), onAccent = Color(s.onAccent), second = Color(s.accent)) }
}

/** Imagen ancha que se acerca y se desplaza muy despacio, con motas de luz de proyector. */
@Composable
fun LivingImage(url: String?, modifier: Modifier) {
    val move = LocalSettings.current.let { it.animations && it.livingDetails }
    Box(modifier.clipToBounds().background(LocalPalette.current.roomRaised)) {
        if (move) {
            val drift = rememberInfiniteTransition(label = "deriva").animateFloat(0f, 1f, infiniteRepeatable(tween(22_000, easing = LinearEasing), RepeatMode.Reverse), label = "deriva")
            AsyncImage(
                url, null,
                Modifier.fillMaxSize().graphicsLayer {
                    val d = drift.value
                    scaleX = 1.05f + 0.10f * d
                    scaleY = scaleX
                    translationX = size.width * 0.022f * (d - 0.5f) * 2
                    translationY = size.height * 0.02f * (0.5f - d)
                },
                contentScale = ContentScale.Crop,
            )
            LightDust(Modifier.fillMaxSize())
        } else {
            AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

private class Mote(r: Random) {
    val x = r.nextFloat()
    val y = r.nextFloat()
    val size = 0.7f + 2.4f * r.nextFloat() * r.nextFloat()
    val speed = 0.012f + 0.03f * r.nextFloat()
    val phase = r.nextFloat() * 6.28f
}

/** Polvo iluminado por el proyector. El tiempo solo se lee al dibujar: no recompone nada. */
@Composable
fun LightDust(modifier: Modifier) {
    val motes = remember { Random(7).let { r -> List(38) { Mote(r) } } }
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) t = (withFrameNanos { it } - start) / 1_000_000_000f
    }
    Canvas(modifier) {
        val warm = Color(0xFFFFE2B0)
        for (m in motes) {
            val x = ((m.x + 0.02f * sin(t * 0.4f + m.phase) + t * m.speed * 0.3f) % 1f) * size.width
            val y = (1f - (m.y + t * m.speed) % 1f) * size.height
            val glow = 0.35f + 0.35f * sin(t * 1.3f + m.phase)
            val r = m.size.dp.toPx()
            drawCircle(warm.copy(alpha = 0.16f * glow), r * 2.6f, Offset(x, y))
            drawCircle(warm.copy(alpha = 0.75f * glow), r * 0.8f, Offset(x, y))
        }
    }
}
