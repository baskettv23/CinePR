package com.cinepr.app.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import com.cinepr.core.Title
import com.cinepr.core.tr
import kotlinx.coroutines.delay
import java.util.Locale

/** Un estreno de la cartelera, con el logo de la película si TMDb lo tiene. */
data class Feature(val title: Title, val logo: String?)

private const val TURN_MS = 9_000L

/** Cartel ancho que va pasando estrenos. Con el mando, izquierda y derecha los cambian y OK abre la ficha. */
@Composable
fun Billboard(features: List<Feature>, onOpen: (Title) -> Unit) {
    if (features.isEmpty()) return
    val p = LocalPalette.current
    val wide = isWide()
    val animate = LocalSettings.current.animations
    val owner = LocalLifecycleOwner.current
    var index by rememberSaveable { mutableIntStateOf(0) }
    val now = features[index.mod(features.size)]
    LaunchedEffect(index, features.size) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(TURN_MS)
            index = (index + 1).mod(features.size)
        }
    }
    val label = tr("Cartelera: ${now.title.name}", "Featured: ${now.title.name}")
    Box(
        Modifier.fillMaxWidth().height(if (wide) 236.dp else 230.dp)
            .onPreviewKeyEvent { e ->
                val step = when (e.key) {
                    Key.DirectionRight -> 1
                    Key.DirectionLeft -> -1
                    else -> return@onPreviewKeyEvent false
                }
                if (e.type == KeyEventType.KeyDown) index = (index + step).mod(features.size)
                true
            }
            .press(RoundedCornerShape(14.dp), focusScale = 1.012f) { onOpen(now.title) }
            .semantics { contentDescription = label }
            .background(p.roomRaised),
    ) {
        Crossfade(now, Modifier.fillMaxSize().clearAndSetSemantics { }, tween(if (animate) 900 else 0), label = "cartelera") { f ->
            Box(Modifier.fillMaxSize()) {
                LivingImage(backdrop(f.title.backdrop), Modifier.fillMaxSize())
                // Siempre oscuro bajo el logo: suelen ser blancos, también con el tema claro.
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.25f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.88f))))
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.55f), 0.6f to Color.Transparent)))
                Column(
                    Modifier.align(Alignment.BottomStart).padding(start = if (wide) 28.dp else 18.dp, end = 18.dp, bottom = if (wide) 18.dp else 26.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (f.logo != null) {
                        AsyncImage(
                            f.logo, null, Modifier.width(if (wide) 300.dp else 220.dp).height(if (wide) 88.dp else 72.dp),
                            contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
                        )
                    } else {
                        Text(f.title.name, style = Type.marquee, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 560.dp))
                    }
                    val facts = listOfNotNull(
                        f.title.year,
                        f.title.rating.takeIf { it > 0 }?.let { tr("Nota ", "Rating ") + String.format(Locale.US, "%.1f", it) },
                    ).joinToString("  ·  ")
                    if (facts.isNotEmpty()) Text(facts, style = Type.strong, color = Color.White.copy(alpha = 0.9f))
                    if (wide && f.title.overview.isNotBlank()) {
                        Text(f.title.overview, style = Type.small, color = Color.White.copy(alpha = 0.8f), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 520.dp))
                    }
                }
            }
        }
        Row(Modifier.align(Alignment.BottomEnd).padding(16.dp).clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            features.indices.forEach { i -> Box(Modifier.size(7.dp).background(Color.White.copy(alpha = if (i == index.mod(features.size)) 0.95f else 0.35f), CircleShape)) }
        }
    }
}
