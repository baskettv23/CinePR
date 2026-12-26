package com.cinepr.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.cinepr.core.Lang
import com.cinepr.core.Title
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private const val SLIDE_MS = 14_000

private data class Slide(val image: Any, val title: String, val note: String, val turn: Int)

/**
 * Escenas de lo que es tendencia, con la hora. Los textos cambian de esquina con cada imagen para
 * no marcar las pantallas OLED. No mantiene la TV encendida: eso lo decide su propio ajuste.
 */
@Composable
fun Screensaver(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val container = LocalContainer.current
    val context = LocalContext.current
    val animate = LocalSettings.current.animations
    val scenes = LocalPalette.current.scenes
    val vm: BackdropViewModel = viewModel { BackdropViewModel(container) }
    val titles by vm.titles.collectAsStateWithLifecycle()
    val wide = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    var slide by remember { mutableStateOf<Slide?>(null) }

    LaunchedEffect(titles, wide, scenes) {
        var i = 0
        while (true) {
            // Sin catálogo, o de vez en cuando con el tema Puerto Rico, sale una escena de la isla.
            val scene = Scene.entries[i / 3 % Scene.entries.size].takeIf { titles.isEmpty() || (scenes && i % 3 == 0) }
                ?.let { if (titles.isEmpty()) Scene.entries[i % Scene.entries.size] else it }
            val next = if (scene != null) Slide(scene.image(wide), scene.label, "", i) else titles[i % titles.size].slide(container.metadata::image, wide, i)
            i++
            if (context.imageLoader.execute(ImageRequest.Builder(context).data(next.image).build()) is SuccessResult) {
                slide = next
                delay(SLIDE_MS.toLong())
            } else {
                delay(1_500)
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Crossfade(slide, animationSpec = tween(if (animate) 1_600 else 0), label = "escena") { s ->
            if (s != null) Box(Modifier.fillMaxSize()) {
                val zoom = remember(s) { Animatable(1f) }
                LaunchedEffect(s) { if (animate) zoom.animateTo(1.09f, tween(SLIDE_MS + 2_000, easing = LinearEasing)) }
                AsyncImage(
                    s.image, null,
                    Modifier.fillMaxSize().graphicsLayer { scaleX = zoom.value; scaleY = zoom.value },
                    contentScale = ContentScale.Crop,
                )
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.55f), 0.35f to Color.Transparent, 0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.75f))))
                val left = s.turn % 2 == 0
                Column(
                    Modifier.align(if (left) Alignment.BottomStart else Alignment.BottomEnd).padding(horizontal = 48.dp, vertical = 40.dp).widthIn(max = 620.dp),
                    horizontalAlignment = if (left) Alignment.Start else Alignment.End,
                ) {
                    Text(s.title, style = Type.marquee, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (s.note.isNotEmpty()) Text(s.note, style = Type.strong, color = Color.White.copy(alpha = 0.85f))
                }
                Clock(Modifier.align(if (left) Alignment.TopEnd else Alignment.TopStart).padding(horizontal = 48.dp, vertical = 36.dp), left)
            }
        }
    }
}

private fun Title.slide(image: (String?, String) -> String?, wide: Boolean, turn: Int): Slide =
    Slide(image(if (wide) backdrop else poster, if (wide) "w1280" else "w780").orEmpty(), name, year.orEmpty(), turn)

@Composable
private fun Clock(modifier: Modifier, right: Boolean) {
    val context = LocalContext.current
    val now by produceState(Date()) {
        while (true) {
            delay(5_000)
            value = Date()
        }
    }
    val day = remember(now.time / 60_000) {
        DateFormat.getDateInstance(DateFormat.FULL, Locale.forLanguageTag(Lang.tag)).format(now).substringBeforeLast(if (Lang.isEnglish) "," else " de ")
    }
    Column(modifier, horizontalAlignment = if (right) Alignment.End else Alignment.Start) {
        Text(android.text.format.DateFormat.getTimeFormat(context).format(now), style = Type.marquee.copy(fontFamily = Barlow, fontSize = 64.sp, lineHeight = 66.sp), color = Color.White)
        Text(day, style = Type.strong, color = Color.White.copy(alpha = 0.85f))
    }
}
