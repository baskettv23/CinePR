package com.cinepr.app.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cinepr.app.AppContainer
import com.cinepr.app.ui.ButtonStyle
import com.cinepr.app.ui.Choice
import com.cinepr.app.ui.CineButton
import com.cinepr.app.ui.Loading
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.LocalSettings
import com.cinepr.app.ui.Notice
import com.cinepr.app.ui.PosterTicket
import com.cinepr.app.ui.Routes
import com.cinepr.app.ui.ScreenHeader
import com.cinepr.app.ui.Type
import com.cinepr.core.MediaType
import com.cinepr.core.Outcome
import com.cinepr.core.Title
import com.cinepr.core.getOrNull
import com.cinepr.core.tr
import com.cinepr.metadata.Catalog
import com.cinepr.metadata.TmdbGenre
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue
import kotlin.math.roundToInt
import kotlin.random.Random

/** De dónde sale la elección. Con [type] nulo, de Mi lista. */
data class RouletteFilter(val type: MediaType? = MediaType.MOVIE, val genre: Int? = null)

data class RouletteState(
    val filter: RouletteFilter = RouletteFilter(),
    val genres: List<TmdbGenre> = emptyList(),
    /** Boletos que pasan por la ruleta; el último es el elegido. */
    val strip: List<Title> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

class RouletteViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(RouletteState())
    val state = _state.asStateFlow()
    private var job: Job? = null
    private val shown = mutableSetOf<String>()

    init {
        set(RouletteFilter())
    }

    fun set(f: RouletteFilter) {
        val typeChanged = f.type != _state.value.filter.type || _state.value.genres.isEmpty()
        _state.update { it.copy(filter = f, genres = if (typeChanged) emptyList() else it.genres) }
        if (typeChanged && f.type != null) viewModelScope.launch {
            val g = container.metadata.genres(f.type).getOrNull().orEmpty()
            _state.update { if (it.filter.type == f.type) it.copy(genres = g) else it }
        }
        spin()
    }

    fun spin() {
        job?.cancel()
        _state.update { it.copy(loading = true, error = null, strip = emptyList()) }
        job = viewModelScope.launch {
            val f = _state.value.filter
            val library = container.library.data.value
            val pool = if (f.type == null) library.saved else {
                // Un catálogo y una página al azar: así no salen siempre los mismos veinte.
                val catalog = listOf(Catalog.POPULAR, Catalog.TOP_RATED).random()
                val r = container.metadata.catalog(f.type, catalog, f.genre, Random.nextInt(1, 6))
                val items = (r as? Outcome.Ok)?.value?.items.orEmpty()
                // Un género pequeño puede no llegar a esa página.
                if (items.isNotEmpty()) items else when (val first = container.metadata.catalog(f.type, catalog, f.genre, 1)) {
                    is Outcome.Ok -> first.value.items
                    is Outcome.Err -> {
                        _state.update { it.copy(loading = false, error = first.message) }
                        return@launch
                    }
                }
            }
            val fresh = pool.filter { it.key !in library.seen && it.key !in shown }.ifEmpty { pool.filter { it.key !in library.seen } }.ifEmpty { pool }
            if (fresh.isEmpty()) {
                val empty = if (f.type == null) tr("Tu lista está vacía. Guarda algo y vuelve.", "Your list is empty. Save something and come back.") else tr("No hay nada de ese género.", "Nothing in that genre.")
                _state.update { it.copy(loading = false, error = empty) }
                return@launch
            }
            val pick = fresh.random()
            shown += pick.key
            _state.update { it.copy(loading = false, strip = (0 until 22).map { i -> pool[(i + Random.nextInt(2)) % pool.size] } + pick) }
        }
    }
}

/** Ruleta de boletos que frena en una película o serie al azar que todavía no has visto. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RouletteScreen(go: (String) -> Unit, back: () -> Unit) {
    val container = LocalContainer.current
    val p = LocalPalette.current
    val animate = LocalSettings.current.animations
    val vm: RouletteViewModel = viewModel { RouletteViewModel(container) }
    val state by vm.state.collectAsStateWithLifecycle()
    val f = state.filter
    val position = remember(state.strip) { Animatable(if (animate) 0f else (state.strip.size - 1).coerceAtLeast(0).toFloat()) }
    LaunchedEffect(position) {
        if (animate && state.strip.isNotEmpty()) position.animateTo((state.strip.size - 1).toFloat(), tween(3_200, easing = CubicBezierEasing(0.1f, 0.7f, 0.1f, 1f)))
    }
    val center by remember(position) { derivedStateOf { position.value.roundToInt() } }
    val stopped = state.strip.isNotEmpty() && center == state.strip.lastIndex

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("¿Qué veo hoy?", "What should I watch?"), back)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Choice(tr("Películas", "Movies"), f.type == MediaType.MOVIE) { vm.set(RouletteFilter(MediaType.MOVIE)) } }
                item { Choice("Series", f.type == MediaType.TV) { vm.set(RouletteFilter(MediaType.TV)) } }
                item { Choice(tr("De mi lista", "From my list"), f.type == null) { vm.set(RouletteFilter(null)) } }
            }
            if (state.genres.isNotEmpty() && f.type != null) LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Choice(tr("Cualquiera", "Any"), f.genre == null) { vm.set(f.copy(genre = null)) } }
                items(state.genres, key = { it.id }) { g -> Choice(g.name, f.genre == g.id) { vm.set(f.copy(genre = g.id)) } }
            }
            val error = state.error
            when {
                error != null -> Notice(tr("No se pudo girar", "Couldn't spin"), error, action = tr("Probar otra vez", "Try again"), onAction = vm::spin)
                state.strip.isEmpty() -> Loading()
                else -> {
                    val pick = state.strip.last()
                    Box(Modifier.fillMaxWidth().height(330.dp).clipToBounds(), contentAlignment = Alignment.Center) {
                        // Solo se componen los boletos que se ven; el giro se lee al dibujar.
                        for (i in (center - 3)..(center + 3)) {
                            val t = state.strip.getOrNull(i) ?: continue
                            key(i) {
                                PosterTicket(
                                    t,
                                    Modifier.width(158.dp).zIndex(-(i - center).absoluteValue.toFloat()).graphicsLayer {
                                        val o = i - position.value
                                        translationX = o * size.width * 0.92f
                                        rotationY = (o * -24f).coerceIn(-60f, 60f)
                                        cameraDistance = 12f * density
                                        val s = 1f - o.absoluteValue.coerceAtMost(3f) * 0.12f
                                        scaleX = s
                                        scaleY = s
                                        alpha = if (o.absoluteValue < 0.5f) 1f else 0.5f
                                    },
                                ) { if (stopped) go(Routes.detail(pick)) }
                            }
                        }
                    }
                    Text(if (stopped) pick.name else " ", style = Type.section, color = p.second, maxLines = 1)
                    FlowRow(Modifier.padding(bottom = 28.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CineButton(tr("Esa misma", "That one"), enabled = stopped) { go(Routes.detail(pick)) }
                        CineButton(tr("Girar otra vez", "Spin again"), style = ButtonStyle.QUIET, onClick = vm::spin)
                    }
                }
            }
        }
    }
}
