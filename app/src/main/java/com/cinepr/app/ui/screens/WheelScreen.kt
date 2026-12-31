package com.cinepr.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import com.cinepr.app.ui.isWide
import com.cinepr.app.ui.IconButtonBox
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.cinepr.app.AppContainer
import com.cinepr.app.BuildConfig
import com.cinepr.app.R
import com.cinepr.app.playback.Continue
import com.cinepr.app.ui.Brand
import com.cinepr.app.ui.ButtonStyle
import com.cinepr.app.ui.CineButton
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.LocalSettings
import com.cinepr.app.ui.Routes
import com.cinepr.app.ui.TicketShape
import com.cinepr.app.ui.Type
import com.cinepr.app.ui.backdrop
import com.cinepr.app.ui.marqueeStyle
import com.cinepr.app.ui.perforation
import com.cinepr.app.ui.press
import com.cinepr.core.MediaType
import com.cinepr.core.getOrNull
import com.cinepr.core.tr
import com.cinepr.metadata.Catalog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue
import com.cinepr.core.YearInReview
import java.util.Calendar

private const val CUT = 0.68f

/** Un boleto de la rueda. [status] es un dato real del estado de la app, no un eslogan. */
private class Stop(val route: String, val name: String, val status: String, val art: String?, val progress: Float = 0f)

/** Imágenes de fondo para los boletos de Películas y Series, tomadas de las tendencias. */
class WheelViewModel(container: AppContainer) : ViewModel() {
    private val _resume = MutableStateFlow(Continue.instant(container.library.data.value))

    /** Para el boleto «Continuar»; null si no hay nada empezado. */
    val resume = _resume.asStateFlow()
    private val _art = MutableStateFlow<Map<MediaType, List<String>>>(emptyMap())
    val art = _art.asStateFlow()

    init {
        viewModelScope.launch {
            container.library.data.collectLatest { d -> _resume.value = Continue.instant(d) ?: Continue.find(container, d) }
        }
        viewModelScope.launch {
            container.refreshTick.collect {
                _art.value = MediaType.entries.associateWith { type ->
                    container.metadata.catalog(type, Catalog.TRENDING, null, 1).getOrNull()?.items.orEmpty().mapNotNull { it.backdrop }
                }
            }
        }
    }
}

/**
 * Menú principal: una rueda de boletos gigantes que gira en profundidad. Se arrastra con el dedo
 * y con el mando se mueve con izquierda y derecha; OK entra en el boleto del centro.
 */
@Composable
fun WheelScreen(go: (String) -> Unit, onUpdate: () -> Unit) {
    val container = LocalContainer.current
    val p = LocalPalette.current
    val vm: WheelViewModel = viewModel { WheelViewModel(container) }
    val art by vm.art.collectAsStateWithLifecycle()
    val library by container.library.data.collectAsStateWithLifecycle()
    val cinema by container.cinema.state.collectAsStateWithLifecycle()
    val channels by container.sports.state.collectAsStateWithLifecycle()
    val sources by container.sources.sources.collectAsStateWithLifecycle()

    val active = sources.count { it.enabled && it.isUseful }
    val lists = sources.filter { it.enabled }.sumOf { it.catalogs.size }
    val services = container.debrid.configured()
    val movies = art[MediaType.MOVIE].orEmpty()
    val shows = art[MediaType.TV].orEmpty()
    val noKey = tr("Falta la clave de TMDb", "TMDb key missing")
    val hasKey = container.metadata.hasTmdbKey()
    val profiles by container.profiles.data.collectAsStateWithLifecycle()
    val kids = profiles.current.kids
    val resume by vm.resume.collectAsStateWithLifecycle()
    val next = resume?.let { e ->
        Stop(
            Routes.streams(e.title.type, e.title.id, e.season, e.episode, auto = true),
            tr("Continuar", "Continue"), Continue.status(e), e.title.backdrop, e.fraction,
        )
    }
    // En diciembre y enero, el resumen del año queda justo a la izquierda del primero.
    val year = remember(library.log) {
        val now = Calendar.getInstance()
        val month = now.get(Calendar.MONTH) + 1
        if (!YearInReview.inSeason(month)) null else YearInReview.of(YearInReview.yearToShow(now.get(Calendar.YEAR), month), library.log)
    }?.let { r -> Stop(Routes.YEAR, tr("Tu ${r.year}", "Your ${r.year}"), tr("Tu año en cine", "Your year in movies"), r.top.firstOrNull()?.title?.backdrop ?: movies.getOrNull(6)) }
    val wide = isWide()
    val all = listOfNotNull(
        next,
        Stop(Routes.MOVIES, tr("Películas", "Movies"), if (hasKey) tr("Tendencias, estrenos y géneros", "Trending, new and genres") else noKey, movies.getOrNull(0)),
        Stop(Routes.SHOWS, "Series", if (hasKey) tr("Temporadas y episodios", "Seasons and episodes") else noKey, shows.getOrNull(0)),
        Stop(
            Routes.SPORTS, tr("Deportes", "Sports"),
            if (channels.configured) tr("Marcadores y tus canales", "Scores and your channels") else tr("Marcadores en vivo", "Live scores"),
            "android.resource://${BuildConfig.APPLICATION_ID}/${if (wide) R.drawable.deportes_wide else R.drawable.deportes_tall}",
        ),
        Stop(
            Routes.CINEMA, tr("Cartelera", "Theater"),
            cinema.data.soon.size.let { if (it == 0) "Caribbean Cinemas Barceloneta" else tr("Barceloneta: $it por venir", "Barceloneta: $it coming soon") },
            "android.resource://${BuildConfig.APPLICATION_ID}/${if (wide) R.drawable.cartelera_wide else R.drawable.cartelera_tall}",
        ),
        Stop(Routes.SAGAS, "Sagas", tr("Completas y en orden", "Complete and in order"), movies.getOrNull(2)),
        Stop(Routes.ROULETTE, tr("¿Qué veo?", "Surprise me"), tr("Gira y elige por ti", "Spin and let it choose"), movies.getOrNull(5)),
        Stop(
            Routes.LISTS, tr("Listas", "Lists"),
            when (lists) {
                0 -> tr("De tus addons", "From your addons")
                1 -> tr("1 lista", "1 list")
                else -> tr("$lists listas", "$lists lists")
            },
            shows.getOrNull(1),
        ),
        Stop(
            Routes.COLLECTIONS, tr("Colecciones", "Collections"),
            if (container.collections.saved) tr("Actores, estudios, géneros", "Actors, studios, genres") else tr("Trae las de Kaptain", "Get Kaptain's"),
            movies.getOrNull(5),
        ),
        Stop(Routes.SEARCH, tr("Buscar", "Search"), tr("Por título, IMDb o TMDb", "By title, IMDb or TMDb"), movies.getOrNull(1)),
        Stop(
            Routes.LIBRARY, tr("Mi lista", "My list"),
            tr("${library.saved.size} guardadas, ${library.watching.size} a medias", "${library.saved.size} saved, ${library.watching.size} in progress"),
            library.watching.firstOrNull()?.title?.backdrop ?: library.saved.firstOrNull()?.backdrop ?: shows.getOrNull(3),
        ),
        Stop(Routes.CALENDAR, tr("Estrenos", "Releases"), tr("De lo que sigues", "From what you follow"), shows.getOrNull(4)),
        Stop(
            Routes.SOURCES, tr("Fuentes", "Sources"),
            when (active) {
                0 -> tr("Añade la primera", "Add your first one")
                1 -> tr("1 activa", "1 active")
                else -> tr("$active activas", "$active active")
            },
            movies.getOrNull(3),
        ),
        Stop(
            Routes.VAULT, tr("Bóveda", "Vault"),
            if (services.isEmpty()) tr("Conecta tu debrid", "Connect your debrid") else services.joinToString(tr(" y ", " and ")) { it.name },
            shows.getOrNull(2),
        ),
        Stop(Routes.SETTINGS, tr("Ajustes", "Settings"), tr("Tema ${p.name}", "${p.name} theme"), movies.getOrNull(4)),
        year,
    )
    val stops = if (kids) all.filter { Routes.allowedForKids(it.route) } else all

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Brand()
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (wide && !hasKey && !kids) CineButton(tr("Traer del móvil", "From phone"), style = ButtonStyle.QUIET) { go(Routes.RECEIVE) }
                val label = tr("Perfil: ${profiles.current.name}", "Profile: ${profiles.current.name}")
                Box(
                    Modifier.press(CircleShape) { go(Routes.PROFILES) }.semantics { contentDescription = label }.padding(4.dp),
                ) { ProfileBadge(profiles.current, 36) }
                if (!kids) {
                    // En el móvil no cabe el texto junto al nombre y la bandera.
                    if (wide) CineButton(tr("Actualizar", "Update"), icon = Icons.Filled.Refresh, style = ButtonStyle.QUIET, onClick = onUpdate)
                    else IconButtonBox(Icons.Filled.Refresh, tr("Actualizar", "Update"), onClick = onUpdate)
                }
                val context = LocalContext.current
                val exit = { context.findActivity()?.finishAndRemoveTask() ?: Unit }
                if (wide) CineButton(tr("Salir", "Exit"), icon = Icons.AutoMirrored.Filled.ExitToApp, style = ButtonStyle.QUIET, onClick = exit)
                else IconButtonBox(Icons.AutoMirrored.Filled.ExitToApp, tr("Salir", "Exit"), onClick = exit)
            }
        }
        // Al cambiar el número de boletos la rueda empieza de nuevo por el primero.
        key(stops.size) { Wheel(stops, Modifier.fillMaxWidth().weight(1f)) { go(it.route) } }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun Wheel(stops: List<Stop>, modifier: Modifier, onOpen: (Stop) -> Unit) {
    // Muchas páginas virtuales sobre unas pocas reales: la rueda gira sin fin en ambos sentidos.
    val loops = 400
    val pager = rememberPagerState(initialPage = stops.size * loops / 2) { stops.size * loops }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val animate = LocalSettings.current.animations
    val beam = if (animate) beamPhase() else remember { mutableFloatStateOf(0.5f) }

    val keys = LocalInputModeManager.current.inputMode == InputMode.Keyboard

    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun turn(delta: Int) {
        // targetPage permite encadenar pulsaciones rápidas del mando sin perder ninguna.
        val target = pager.targetPage + delta
        scope.launch {
            if (animate) pager.animateScrollToPage(target, animationSpec = spring(dampingRatio = 0.78f, stiffness = 260f)) else pager.scrollToPage(target)
        }
    }

    BoxWithConstraints(
        modifier
            .focusRequester(focus)
            .onFocusChanged { focused = it.hasFocus }
            .onKeyEvent { e ->
                when (e.key) {
                    Key.DirectionLeft -> { if (e.type == KeyEventType.KeyDown) turn(-1); true }
                    Key.DirectionRight -> { if (e.type == KeyEventType.KeyDown) turn(1); true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        // Al soltar, para que la misma pulsación no active algo en la pantalla siguiente.
                        if (e.type == KeyEventType.KeyUp) onOpen(stops[pager.currentPage % stops.size])
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        val landscape = maxWidth > maxHeight
        val cardWidth: Dp = if (landscape) (maxHeight * 0.98f).coerceAtMost(maxWidth * 0.52f) else (maxWidth * 0.76f).coerceAtMost(maxHeight * 0.62f)
        val cardHeight: Dp = if (landscape) maxHeight * 0.84f else (cardWidth * 1.62f).coerceAtMost(maxHeight * 0.86f)
        HorizontalPager(
            state = pager,
            pageSize = PageSize.Fixed(cardWidth),
            contentPadding = PaddingValues(horizontal = (maxWidth - cardWidth) / 2),
            beyondViewportPageCount = 2,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val stop = stops[page % stops.size]
            Box(Modifier.fillMaxHeight().zIndex(-(pager.currentPage - page).absoluteValue.toFloat()), contentAlignment = Alignment.Center) {
                Ticket(
                    stop = stop,
                    index = page % stops.size,
                    offset = { pager.offsetOf(page) },
                    beam = beam,
                    highlighted = focused && keys,
                    modifier = Modifier.fillMaxWidth().height(cardHeight),
                ) { if (page == pager.currentPage) onOpen(stop) else turn(page - pager.currentPage) }
            }
        }
    }
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

/** Distancia de una página al centro: 0 en el centro, 1 la siguiente a la izquierda. */
private fun PagerState.offsetOf(page: Int) = (currentPage - page) + currentPageOffsetFraction

@Composable
private fun beamPhase(): State<Float> =
    rememberInfiniteTransition(label = "beam").animateFloat(
        0f, 1f, infiniteRepeatable(tween(7_000, easing = LinearEasing), RepeatMode.Reverse), label = "beam",
    )

@Composable
private fun Ticket(
    stop: Stop,
    index: Int,
    offset: () -> Float,
    beam: State<Float>,
    highlighted: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val color = p.reel[index % p.reel.size]
    val shape = remember { TicketShape(CUT, notch = 18.dp, corner = 18.dp) }
    // Todo lo que depende del giro se lee dentro de graphicsLayer: se redibuja sin recomponer.
    Column(
        modifier
            .graphicsLayer {
                val o = offset().coerceIn(-2f, 2f)
                val far = o.absoluteValue
                cameraDistance = 11f * density
                rotationY = o * 42f
                rotationZ = o * -2.5f
                val s = lerp(1f, 0.8f, far.coerceAtMost(1f))
                scaleX = s
                scaleY = s
                // Las vecinas se acercan al centro para que asomen por detrás.
                translationX = o * size.width * 0.16f
                translationY = far * 14.dp.toPx()
                alpha = lerp(1f, 0.55f, far.coerceAtMost(1f))
                shadowElevation = lerp(26f, 4f, far.coerceAtMost(1f)) * density
                this.shape = shape
                clip = true
            }
            .background(color)
            // El foco del mando lo lleva la rueda entera, no cada boleto.
            .focusProperties { canFocus = false }
            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClickLabel = stop.name, onClick = onClick)
            .perforation(CUT, Ink.copy(alpha = 0.55f), inset = 30.dp),
    ) {
        Box(Modifier.fillMaxWidth().weight(CUT).clipToBounds()) {
            if (stop.art != null) {
                // La foto se tiñe con el color del boleto, como una impresión a una tinta. Un póster propio va a todo color.
                val poster = stop.art.startsWith("android.resource")
                AsyncImage(
                    model = if (poster) stop.art else backdrop(stop.art),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    colorFilter = if (poster) null else ColorFilter.tint(color, BlendMode.Multiply),
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        // Paralaje: la foto se mueve menos que el boleto.
                        scaleX = 1.3f
                        scaleY = 1.3f
                        translationX = offset() * size.width * 0.13f
                    },
                )
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient((if (poster) 0.74f else 0.35f) to Color.Transparent, 1f to color)))
            } else {
                Canvas(Modifier.fillMaxSize()) { drawProjector(beam.value, offset()) }
            }
        }
        Column(
            Modifier.fillMaxWidth().weight(1 - CUT).padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(stop.name.uppercase(), style = marqueeStyle(), color = Ink, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
            Text(stop.status, style = Type.strong, color = Ink.copy(alpha = 0.85f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (stop.progress > 0f) {
                Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(5.dp).background(Ink.copy(alpha = 0.25f))) {
                    Box(Modifier.fillMaxWidth(stop.progress).fillMaxHeight().background(Ink))
                }
            } else if (highlighted) FocusHint(offset)
        }
    }
}

/** Raya bajo el nombre del boleto central, solo cuando se maneja con mando o teclado. */
@Composable
private fun FocusHint(offset: () -> Float) {
    Box(
        Modifier
            .padding(top = 8.dp)
            .graphicsLayer { alpha = (1f - offset().absoluteValue * 2).coerceIn(0f, 1f) }
            .fillMaxWidth(0.4f)
            .height(5.dp)
            .background(Ink),
    )
}

/** Tinta de los boletos de la rueda; sus colores son siempre claros, también en el tema claro. */
private val Ink = Color(0xFF14201F)

/** Haz de proyector que barre el boleto cuando no hay una foto que mostrar. */
private fun DrawScope.drawProjector(phase: Float, offset: Float) {
    val lens = Offset(size.width * (0.5f + offset * 0.2f), size.height * 1.02f)
    val sway = (phase - 0.5f) * size.width * 0.5f
    fun cone(spread: Float, shift: Float, alpha: Float) {
        val path = Path().apply {
            moveTo(lens.x, lens.y)
            lineTo(size.width / 2 - spread + sway + shift, 0f)
            lineTo(size.width / 2 + spread + sway + shift, 0f)
            close()
        }
        drawPath(path, Brush.verticalGradient(listOf(Color.White.copy(alpha = alpha), Color.White.copy(alpha = 0f)), startY = size.height, endY = 0f))
    }
    cone(size.width * 0.52f, 0f, 0.45f)
    cone(size.width * 0.24f, sway * 0.3f, 0.55f)
    drawCircle(Ink, radius = size.width * 0.11f, center = lens)
    drawCircle(Color.White.copy(alpha = 0.9f), radius = size.width * 0.045f, center = lens)
}
