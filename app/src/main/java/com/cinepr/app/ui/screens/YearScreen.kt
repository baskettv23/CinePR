package com.cinepr.app.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.cinepr.app.AppContainer
import com.cinepr.app.ui.BackOverImage
import com.cinepr.app.ui.CineButton
import com.cinepr.app.ui.LightDust
import com.cinepr.app.ui.LivingImage
import com.cinepr.app.ui.Loading
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.LocalSettings
import com.cinepr.app.ui.Notice
import com.cinepr.app.ui.PuertoRicoFlag
import com.cinepr.app.ui.Routes
import com.cinepr.app.ui.TicketShape
import com.cinepr.app.ui.Type
import com.cinepr.app.ui.backdrop
import com.cinepr.app.ui.isWide
import com.cinepr.app.ui.poster
import com.cinepr.app.ui.usingKeys
import com.cinepr.core.YearInReview
import com.cinepr.core.getOrNull
import com.cinepr.core.tr
import com.cinepr.metadata.TmdbCast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar

/** El resumen con lo que hay que preguntar a TMDb: géneros y caras. */
data class YearState(val review: YearInReview, val genres: List<Pair<String, Int>>, val face: TmdbCast?, val faceTitles: Int)

class YearViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow<YearState?>(null)
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val now = Calendar.getInstance()
            val year = YearInReview.yearToShow(now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1)
            val review = YearInReview.of(year, container.library.data.value.log)
            // Con los más vistos basta para saber los gustos, y no se piden cientos de fichas.
            val known = coroutineScope {
                review.top.take(25).map { t -> async { container.metadata.detail(t.title.type, t.title.id).getOrNull()?.let { it to t.ms } } }.awaitAll()
            }.filterNotNull()
            val genres = known.flatMap { (d, ms) -> d.genres.map { it to ms } }.groupBy({ it.first }, { it.second })
                .mapValues { it.value.sum() }.entries.sortedByDescending { it.value }
            val total = known.sumOf { it.second }.coerceAtLeast(1)
            // La cara más repetida; si nadie repite, el protagonista de lo más visto.
            val faces = known.flatMap { (d, _) -> d.cast.take(8) }.groupBy { it.id }.values
            val face = faces.maxByOrNull { it.size }?.takeIf { it.size > 1 }
            _state.value = YearState(
                review, genres.take(4).map { it.key to (it.value * 100 / total).toInt() },
                (face?.first() ?: known.firstOrNull()?.first?.cast?.firstOrNull()), face?.size ?: 1,
            )
        }
    }
}

private enum class Page { COVER, TIME, COUNT, GENRE, TOP, FACE, TICKET }

private const val PAGE_MS = 7_000

/** «Tu año en cine»: páginas que pasan solas, como un tráiler de lo que se vio. */
@Composable
fun YearScreen(go: (String) -> Unit, back: () -> Unit) {
    val container = LocalContainer.current
    val vm: YearViewModel = viewModel { YearViewModel(container) }
    val state by vm.state.collectAsStateWithLifecycle()
    val s = state
    Box(Modifier.fillMaxSize()) {
        when {
            s == null -> Loading(Modifier.align(Alignment.Center))
            s.review.isEmpty -> Notice(
                tr("Tu ${s.review.year} empieza ahora", "Your ${s.review.year} starts now"),
                tr("Pon una película o un episodio en CinePR y aquí verás tus horas, tus géneros y lo que más viste.", "Play a movie or an episode in CinePR and your hours, genres and most watched will show up here."),
                Modifier.align(Alignment.Center), action = tr("Ver películas", "Browse movies"), onAction = { go(Routes.MOVIES) },
            )
            else -> Story(s, back)
        }
        if (s == null || s.review.isEmpty) BackOverImage(back)
    }
}

@Composable
private fun Story(s: YearState, back: () -> Unit) {
    val p = LocalPalette.current
    val pages = remember(s) {
        Page.entries.filter {
            when (it) {
                Page.GENRE -> s.genres.isNotEmpty()
                Page.FACE -> s.face != null
                else -> true
            }
        }
    }
    var index by rememberSaveable { mutableIntStateOf(0) }
    val page = pages[index.coerceIn(pages.indices)]
    val progress = remember { Animatable(0f) }
    val owner = LocalLifecycleOwner.current
    val focus = remember { FocusRequester() }
    val keys = usingKeys()
    LaunchedEffect(index) {
        progress.snapTo(0f)
        if (page == Page.TICKET) {
            progress.snapTo(1f)
            return@LaunchedEffect
        }
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Reloj propio: con las animaciones del sistema aceleradas, las páginas no darían tiempo a leer.
            val start = androidx.compose.runtime.withFrameNanos { it }
            while (progress.value < 1f) progress.snapTo(((androidx.compose.runtime.withFrameNanos { it } - start) / 1_000_000f / PAGE_MS).coerceAtMost(1f))
            index = (index + 1).coerceAtMost(pages.lastIndex)
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun move(step: Int) { index = (index + step).coerceIn(pages.indices) }

    Box(
        Modifier.fillMaxSize().focusRequester(focus)
            .onPreviewKeyEvent { e ->
                // Sin esto, el primer «atrás» solo sacaría el foco del botón de compartir.
                if (e.key == Key.Back) {
                    if (e.type == KeyEventType.KeyUp) back()
                    return@onPreviewKeyEvent true
                }
                val step = when (e.key) {
                    Key.DirectionRight -> 1
                    Key.DirectionLeft -> -1
                    // En la última, OK es para el botón de compartir.
                    Key.DirectionCenter, Key.Enter -> if (page == Page.TICKET) return@onPreviewKeyEvent false else 1
                    else -> return@onPreviewKeyEvent false
                }
                if (e.type == KeyEventType.KeyDown) move(step)
                true
            }
            .focusable()
            .semantics { contentDescription = tr("Página ${index + 1} de ${pages.size}", "Page ${index + 1} of ${pages.size}") },
    ) {
        AnimatedContent(
            page, transitionSpec = { (fadeIn(tween(700)) + scaleIn(tween(900, easing = FastOutSlowInEasing), initialScale = 1.08f)) togetherWith fadeOut(tween(450)) },
            label = "pagina", modifier = Modifier.fillMaxSize(),
        ) { now -> PageContent(now, s) }
        // Con el dedo: el tercio izquierdo vuelve y el resto avanza.
        if (page != Page.TICKET || !keys) Row(Modifier.fillMaxWidth().fillMaxHeight(if (page == Page.TICKET) 0.12f else 0.86f)) {
            Box(Modifier.weight(1f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null) { move(-1) })
            Box(Modifier.weight(2f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null) { move(1) })
        }
        Row(Modifier.fillMaxWidth().padding(start = 68.dp, end = 16.dp, top = 28.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            pages.indices.forEach { i ->
                Box(Modifier.weight(1f).height(3.dp).background(Color.White.copy(alpha = 0.28f), CircleShape)) {
                    val done = if (i < index) 1f else if (i == index) progress.value else 0f
                    Box(Modifier.fillMaxWidth(done).fillMaxHeight().background(p.second, CircleShape))
                }
            }
        }
        if (!keys) BackOverImage(back)
    }
}

@Composable
private fun PageContent(page: Page, s: YearState) {
    val p = LocalPalette.current
    val wide = isWide()
    val r = s.review
    val image = r.top.getOrNull(page.ordinal % r.top.size.coerceAtLeast(1))?.title?.backdrop
    val huge = Type.marquee.copy(fontSize = if (wide) 104.sp else 76.sp, lineHeight = if (wide) 108.sp else 80.sp)
    val lead = Type.section.copy(fontSize = if (wide) 26.sp else 21.sp, lineHeight = if (wide) 32.sp else 27.sp)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        LivingImage(backdrop(image), Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.72f), 0.5f to p.room.copy(alpha = 0.78f), 1f to Color.Black.copy(alpha = 0.92f))))
        Column(
            Modifier.align(Alignment.Center).padding(horizontal = 28.dp).widthIn(max = 860.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (wide) 14.dp else 18.dp),
        ) {
            when (page) {
                Page.COVER -> {
                    PuertoRicoFlag(46.dp)
                    Text("${r.year}", style = huge, color = p.accent)
                    Text(tr("Tu año en cine", "Your year in movies"), style = Type.marquee, color = Color.White, textAlign = TextAlign.Center)
                    Text(tr("CinePR presenta", "CinePR presents"), style = Type.strong, color = Color.White.copy(alpha = 0.75f))
                }
                Page.TIME -> {
                    val minutes = r.ms / 60_000
                    val hours = minutes >= 60
                    Text(tr("Estuviste frente a la pantalla", "You spent"), style = lead, color = Color.White)
                    CountUp(if (hours) (minutes / 60).toInt() else minutes.toInt(), huge, p.accent)
                    Text(if (hours) (if (minutes / 60 == 1L) tr("hora", "hour watching") else tr("horas", "hours watching")) else tr("minutos", "minutes watching"), style = Type.marquee, color = Color.White)
                    val films = minutes / 120
                    if (films >= 2) Text(tr("Como ver $films películas de dos horas, una detrás de otra.", "Like watching $films two-hour movies back to back."), style = Type.body, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center)
                }
                Page.COUNT -> {
                    Text(tr("Pusiste", "You played"), style = lead, color = Color.White)
                    Row(horizontalArrangement = Arrangement.spacedBy(if (wide) 72.dp else 34.dp), verticalAlignment = Alignment.CenterVertically) {
                        Figure(r.movies, if (r.movies == 1) tr("película", "movie") else tr("películas", "movies"), huge, p.accent)
                        Figure(r.episodes, if (r.episodes == 1) tr("episodio", "episode") else tr("episodios", "episodes"), huge, p.second)
                    }
                }
                Page.GENRE -> {
                    Text(tr("Lo tuyo es", "You're all about"), style = lead, color = Color.White)
                    Text(s.genres.first().first, style = huge.copy(fontSize = if (wide) 72.sp else 44.sp, lineHeight = if (wide) 76.sp else 48.sp), color = p.accent, textAlign = TextAlign.Center)
                    Column(Modifier.widthIn(max = 520.dp).padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        s.genres.forEach { (name, share) -> GenreBar(name, share) }
                    }
                }
                Page.TOP -> {
                    Text(tr("Lo que más viste", "Your most watched"), style = Type.marquee, color = Color.White, textAlign = TextAlign.Center)
                    Row(horizontalArrangement = Arrangement.spacedBy(if (wide) 26.dp else 12.dp), verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 8.dp)) {
                        r.top.take(3).forEachIndexed { i, t ->
                            val w = (if (wide) listOf(172, 144, 126) else listOf(118, 98, 86))[i].dp
                            Column(Modifier.width(w), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("${i + 1}", style = Type.marquee, color = p.second)
                                AsyncImage(poster(t.title.poster), null, Modifier.fillMaxWidth().height(w * 1.5f).clip(RoundedCornerShape(8.dp)).background(p.roomRaised), contentScale = ContentScale.Crop)
                                Text(t.title.name, style = Type.small, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
                Page.FACE -> {
                    val c = s.face ?: return@Column
                    Text(if (s.faceTitles > 1) tr("La cara que más viste", "The face you saw most") else tr("Tu estrella del año", "Your star of the year"), style = lead, color = Color.White)
                    AsyncImage(LocalContainer.current.metadata.image(c.profilePath, "h632"), null, Modifier.size(if (wide) 210.dp else 190.dp).clip(CircleShape).background(p.roomRaised), contentScale = ContentScale.Crop)
                    Text(c.name, style = Type.marquee, color = p.accent, textAlign = TextAlign.Center)
                    if (s.faceTitles > 1) Text(tr("En ${s.faceTitles} de tus títulos", "In ${s.faceTitles} of your titles"), style = Type.strong, color = Color.White.copy(alpha = 0.8f))
                }
                Page.TICKET -> Ticket(s)
            }
        }
        if (LocalSettings.current.animations && page == Page.TICKET) LightDust(Modifier.fillMaxSize())
    }
}

/** El número sube hasta su valor con un reloj propio. */
@Composable
private fun CountUp(value: Int, style: androidx.compose.ui.text.TextStyle, color: Color) {
    var now by remember { mutableIntStateOf(0) }
    LaunchedEffect(value) {
        val start = androidx.compose.runtime.withFrameNanos { it }
        while (now < value) {
            val t = ((androidx.compose.runtime.withFrameNanos { it } - start) / 1_600_000_000f).coerceAtMost(1f)
            now = (value * (1f - (1f - t) * (1f - t) * (1f - t))).toInt().let { if (t >= 1f) value else it }
        }
    }
    Text("$now", style = style, color = color)
}

@Composable
private fun Figure(value: Int, label: String, style: androidx.compose.ui.text.TextStyle, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        CountUp(value, style, color)
        Text(label, style = Type.section, color = Color.White)
    }
}

@Composable
private fun GenreBar(name: String, share: Int) {
    val p = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(name, style = Type.strong, color = Color.White)
            Text("$share %", style = Type.strong, color = Color.White.copy(alpha = 0.8f))
        }
        Box(Modifier.fillMaxWidth().height(7.dp).background(Color.White.copy(alpha = 0.16f), CircleShape)) {
            Box(Modifier.fillMaxWidth((share / 100f).coerceIn(0.03f, 1f)).fillMaxHeight().background(p.accent, CircleShape))
        }
    }
}

/** Boleto dorado con todo, que se puede compartir como imagen. */
@Composable
private fun Ticket(s: YearState) {
    val r = s.review
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    val focus = remember { FocusRequester() }
    val ink = Color(0xFF2A1A05)
    val minutes = r.ms / 60_000
    val time = if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "$minutes min"
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Box(
        Modifier.drawWithContent {
            layer.record { this@drawWithContent.drawContent() }
            drawLayer(layer)
        }.background(Color(0xFF0B1526)).padding(14.dp),
    ) {
        Column(
            Modifier.widthIn(max = 430.dp).fillMaxWidth()
                .background(Brush.linearGradient(listOf(Color(0xFFFFE9A8), Color(0xFFE9B94A), Color(0xFFFFE4A0), Color(0xFFD9A233))), TicketShape(0.32f, notch = 11.dp))
                .padding(horizontal = 30.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("CINEPR ${r.year}", style = Type.title, color = ink)
                PuertoRicoFlag(22.dp)
            }
            Text(tr("Admite a un fan del cine", "Admit one movie fan"), style = Type.small, color = ink.copy(alpha = 0.75f), modifier = Modifier.padding(bottom = 14.dp))
            TicketLine(tr("Tiempo", "Time"), time, ink)
            TicketLine(tr("Películas y episodios", "Movies and episodes"), "${r.movies} + ${r.episodes}", ink)
            s.genres.firstOrNull()?.let { TicketLine(tr("Género", "Genre"), it.first, ink) }
            r.top.firstOrNull()?.let { TicketLine(tr("Lo más visto", "Most watched"), it.title.name, ink) }
            s.face?.let { TicketLine(tr("Estrella", "Star"), it.name, ink) }
        }
    }
    CineButton(tr("Compartir", "Share"), Modifier.padding(top = 6.dp).focusRequester(focus)) {
        scope.launch { runCatching { share(context, layer.toImageBitmap().asAndroidBitmap(), r.year) } }
    }
}

@Composable
private fun TicketLine(label: String, value: String, ink: Color) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = Type.small, color = ink.copy(alpha = 0.72f), modifier = Modifier.weight(0.42f))
        Text(value, style = Type.strong, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.weight(0.58f))
    }
}

private suspend fun share(context: Context, picture: android.graphics.Bitmap, year: Int) {
    val file = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "compartir").apply { mkdirs() }
        File(dir, "mi-$year-en-cine.png").also { f -> f.outputStream().use { picture.copy(android.graphics.Bitmap.Config.ARGB_8888, false).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.compartir", file)
    val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, null))
}
