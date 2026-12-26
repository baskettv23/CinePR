package com.cinepr.app.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.cinepr.app.AppContainer
import com.cinepr.core.MediaType
import com.cinepr.core.Title
import com.cinepr.core.getOrNull
import com.cinepr.metadata.Catalog
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val SECONDS = 8

class BackdropViewModel(container: AppContainer) : ViewModel() {
    private val _titles = MutableStateFlow<List<Title>>(emptyList())
    val titles = _titles.asStateFlow()

    init {
        viewModelScope.launch {
            container.refreshTick.collect {
                _titles.value = MediaType.entries
                    .flatMap { container.metadata.catalog(it, Catalog.TRENDING, null, 1).getOrNull()?.items.orEmpty() }
                    .filter { it.backdrop != null && it.poster != null }.shuffled()
            }
        }
    }
}

/**
 * Fondo con lo que es tendencia, que cambia cada pocos segundos. [veil] es cuánto lo tapa el color
 * del tema: con 1 no se ve, y tampoco se cargan imágenes.
 */
@Composable
fun PosterBackdrop(veil: Float) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val animate = LocalSettings.current.animations
    val room = LocalPalette.current.room
    val scenes = LocalPalette.current.scenes
    val vm: BackdropViewModel = viewModel { BackdropViewModel(container) }
    val titles by vm.titles.collectAsStateWithLifecycle()
    // Vertical: el póster. Apaisado (TV): la imagen ancha, que llena la pantalla sin recortes raros.
    val wide = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    var shown by rememberSaveable(wide, scenes) { mutableStateOf<Any?>(null) }
    val visible = veil < 1f

    LaunchedEffect(titles, wide, visible, scenes) {
        if ((titles.isEmpty() && !scenes) || !visible) return@LaunchedEffect
        // Con la app en segundo plano o un vídeo delante, se detiene.
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var i = 0
            while (true) {
                val url: Any? = if (scenes) Scene.entries[i % Scene.entries.size].image(wide)
                else titles[i % titles.size].let { container.metadata.image(if (wide) it.backdrop else it.poster, if (wide) "w1280" else "w780") }
                i++
                // Se carga antes de cambiar, para que el fundido no pase por una imagen vacía.
                if (context.imageLoader.execute(ImageRequest.Builder(context).data(url).build()) is SuccessResult) shown = url
                delay(SECONDS * 1_000L)
            }
        }
    }

    val cover by animateFloatAsState(veil, tween(if (animate) 500 else 0), label = "velo")
    if (shown != null && cover < 1f) {
        Crossfade(shown, animationSpec = tween(if (animate) 1_400 else 0), label = "fondo") { url ->
            AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Box(
            Modifier.fillMaxSize().drawBehind {
                drawRect(room.copy(alpha = cover))
                // Arriba, más oscuro: ahí van el nombre y los botones.
                drawRect(Brush.verticalGradient(0f to room.copy(alpha = 0.8f), 0.24f to Color.Transparent))
            },
        )
    }
}
