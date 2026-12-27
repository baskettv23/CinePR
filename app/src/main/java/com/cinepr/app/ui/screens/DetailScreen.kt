package com.cinepr.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.cinepr.app.AppContainer
import com.cinepr.app.ui.ButtonStyle
import com.cinepr.app.ui.Choice
import com.cinepr.app.ui.CineButton
import com.cinepr.app.ui.BackOverImage
import com.cinepr.app.ui.LivingImage
import com.cinepr.app.ui.Loading
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.Notice
import com.cinepr.app.ui.PosterTicket
import com.cinepr.app.ui.ProgressLine
import com.cinepr.app.ui.Routes
import com.cinepr.app.ui.TicketShape
import com.cinepr.app.ui.Type
import com.cinepr.app.ui.backdrop
import com.cinepr.app.ui.isWide
import com.cinepr.app.ui.poster
import com.cinepr.app.ui.posterPalette
import com.cinepr.app.ui.press
import com.cinepr.app.ui.usingKeys
import com.cinepr.core.LibraryData
import com.cinepr.core.MediaType
import com.cinepr.core.Outcome
import com.cinepr.core.WatchEntry
import com.cinepr.core.getOrNull
import com.cinepr.core.tr
import com.cinepr.metadata.ExtraInfo
import com.cinepr.metadata.Score
import com.cinepr.metadata.TitleDetail
import com.cinepr.metadata.TmdbEpisode
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

data class DetailState(
    val detail: TitleDetail? = null,
    val error: String? = null,
    val extra: ExtraInfo? = null,
    val season: Int? = null,
    val episodes: List<TmdbEpisode>? = null,
    val episodesError: String? = null,
)

class DetailViewModel(private val container: AppContainer, private val type: MediaType, private val id: Int) : ViewModel() {
    private val _state = MutableStateFlow(DetailState())
    val state = _state.asStateFlow()
    private var seasonJob: Job? = null

    init {
        viewModelScope.launch { container.refreshTick.collect { load() } }
    }

    fun retry() {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        _state.value = DetailState(season = _state.value.season)
        when (val r = container.metadata.detail(type, id)) {
            is Outcome.Err -> _state.update { it.copy(error = r.message) }
            is Outcome.Ok -> {
                val d = r.value
                _state.update { it.copy(detail = d) }
                if (d.seasons.isNotEmpty()) {
                    // Se abre por la temporada que se estaba viendo, si la hay.
                    val watching = container.library.data.value.watching.firstOrNull { it.title.key == d.title.key }?.season
                    openSeason(_state.value.season ?: watching ?: d.seasons.first().number)
                }
                d.imdbId?.let { imdb ->
                    val extra = container.metadata.extra(imdb)
                    _state.update { it.copy(extra = extra) }
                }
            }
        }
    }

    fun openSeason(number: Int) {
        seasonJob?.cancel()
        _state.update { it.copy(season = number, episodes = null, episodesError = null) }
        seasonJob = viewModelScope.launch {
            when (val r = container.metadata.season(id, number)) {
                is Outcome.Ok -> _state.update { it.copy(episodes = r.value) }
                is Outcome.Err -> _state.update { it.copy(episodesError = r.message) }
            }
        }
    }
}

@Composable
fun DetailScreen(type: MediaType, id: Int, go: (String) -> Unit, back: () -> Unit) {
    val container = LocalContainer.current
    val vm: DetailViewModel = viewModel { DetailViewModel(container, type, id) }
    val state by vm.state.collectAsStateWithLifecycle()
    val library by container.library.data.collectAsStateWithLifecycle()
    val kids = container.profiles.current.kids
    // Toda la ficha se viste con los colores del póster.
    CompositionLocalProvider(LocalPalette provides posterPalette(poster(state.detail?.title?.poster))) {
        DetailContent(state, vm, type, id, library, kids, go, back)
    }
}

@Composable
private fun DetailContent(state: DetailState, vm: DetailViewModel, type: MediaType, id: Int, library: LibraryData, kids: Boolean, go: (String) -> Unit, back: () -> Unit) {
    val d = state.detail
    val side = if (isWide()) 48.dp else 20.dp
    val keys = usingKeys()

    Box(Modifier.fillMaxSize()) {
        when {
            d != null -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                item { Hero(d, state.extra, library.saved.any { it.key == d.title.key }, d.title.key in library.seen, library.watching.any { it.title.key == d.title.key }, kids, side, go, back.takeIf { keys }) }
                item { About(d, state.extra, Modifier.padding(horizontal = side)) }
                if (d.seasons.isNotEmpty()) {
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(d.seasons, key = { it.number }) { s ->
                                val name = if (s.number == 0) tr("Especiales", "Specials") else tr("Temporada ${s.number}", "Season ${s.number}")
                                Choice(name, state.season == s.number) { vm.openSeason(s.number) }
                            }
                        }
                    }
                    val episodes = state.episodes
                    val season = state.season ?: 1
                    when {
                        state.episodesError != null -> item {
                            Notice(tr("No se pudo cargar la temporada", "Couldn't load the season"), state.episodesError.orEmpty(), action = tr("Reintentar", "Retry"), onAction = { vm.openSeason(season) })
                        }
                        episodes == null -> item { Loading() }
                        else -> items(episodes, key = { "e${it.number}" }) { e ->
                            val seen = library.watching.firstOrNull { it.playKey == playKey(type, id, season, e.number) }
                            EpisodeRow(e, seen, playKey(type, id, season, e.number) in library.seen, Modifier.padding(horizontal = side)) { go(Routes.streams(type, id, season, e.number)) }
                        }
                    }
                }
                if (d.cast.isNotEmpty() && !kids) item { Cast(d, side, go) }
                if (d.similar.isNotEmpty() && !kids) item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(tr("Parecidas", "Similar"), style = Type.section, color = LocalPalette.current.text, modifier = Modifier.padding(horizontal = side))
                        LazyRow(contentPadding = PaddingValues(horizontal = side, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(d.similar.distinctBy { it.id }, key = { it.id }) { t -> PosterTicket(t, Modifier.width(136.dp)) { go(Routes.detail(t)) } }
                        }
                    }
                }
            }
            state.error != null -> Notice(
                tr("No se pudo abrir la ficha", "Couldn't open this title"), state.error.orEmpty(), Modifier.align(Alignment.Center),
                action = tr("Reintentar", "Retry"), onAction = vm::retry,
            )
            else -> Loading(Modifier.align(Alignment.Center))
        }
        if (!keys || d == null) BackOverImage(back)
    }
}

fun playKey(type: MediaType, id: Int, season: Int?, episode: Int?) =
    if (season != null && episode != null) "${type.tmdbPath}:$id:$season:$episode" else "${type.tmdbPath}:$id"

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun Hero(d: TitleDetail, extra: ExtraInfo?, saved: Boolean, seen: Boolean, started: Boolean, kids: Boolean, side: androidx.compose.ui.unit.Dp, go: (String) -> Unit, onBack: (() -> Unit)?) {
    val p = LocalPalette.current
    val container = LocalContainer.current
    val wide = isWide()
    // Con mando, la ficha se abre sobre su acción principal y no sobre "Volver".
    val first = remember { FocusRequester() }
    val keys = usingKeys()
    LaunchedEffect(Unit) { if (keys) runCatching { first.requestFocus() } }
    Box {
        LivingImage(backdrop(d.title.backdrop), Modifier.fillMaxWidth().height(if (wide) 340.dp else 250.dp))
        Box(Modifier.fillMaxWidth().height(if (wide) 341.dp else 251.dp).background(Brush.verticalGradient(0.3f to Color.Transparent, 1f to p.room)))
        Column(
            Modifier.padding(top = if (wide) 72.dp else 150.dp, start = side, end = side),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.Bottom) {
                AsyncImage(
                    poster(d.title.poster), null,
                    Modifier.width(if (wide) 150.dp else 112.dp).height(if (wide) 225.dp else 168.dp)
                        .graphicsLayer { rotationZ = -3f }
                        .clip(RoundedCornerShape(8.dp)).background(p.roomRaised),
                    contentScale = ContentScale.Crop,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(d.title.name, style = if (wide) Type.marquee else Type.title, color = p.text, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    val facts = listOfNotNull(
                        d.title.year,
                        d.runtime?.let { "${it / 60} h ${it % 60} min" },
                        d.seasons.count { it.number > 0 }.takeIf { it > 0 }?.let { if (it == 1) tr("1 temporada", "1 season") else tr("$it temporadas", "$it seasons") },
                        extra?.rated,
                    )
                    Text(facts.joinToString(", "), style = Type.strong, color = p.text)
                    Text(d.genres.joinToString(", "), style = Type.small, color = p.muted)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (d.title.type == MediaType.MOVIE) {
                    CineButton(tr("Buscar fuentes", "Find sources"), Modifier.focusRequester(first), icon = Icons.Filled.PlayArrow) {
                        go(Routes.streams(d.title.type, d.title.id, null, null))
                    }
                }
                CineButton(
                    if (saved) tr("En mi lista", "In my list") else tr("Guardar", "Save"),
                    if (d.title.type == MediaType.TV) Modifier.focusRequester(first) else Modifier,
                    icon = if (saved) Icons.Filled.Check else Icons.Filled.Add,
                    style = ButtonStyle.QUIET,
                ) { container.library.toggleSaved(d.title) }
                if (d.title.type == MediaType.MOVIE) {
                    CineButton(if (seen) tr("Vista", "Watched") else tr("Marcar vista", "Mark watched"), icon = if (seen) Icons.Filled.Check else null, style = ButtonStyle.QUIET) {
                        container.library.setSeen(d.title.key, !seen)
                    }
                }
                if (started) {
                    CineButton(tr("Quitar de Continuar", "Remove from Continue"), style = ButtonStyle.QUIET) { container.library.removeWatching(d.title) }
                }
                d.trailer?.takeIf { !kids }?.let { video ->
                    val context = LocalContext.current
                    val none = tr("No hay ninguna app para abrir el tráiler", "No app can open the trailer")
                    CineButton(tr("Ver tráiler", "Watch trailer"), icon = Icons.Filled.PlayArrow, style = ButtonStyle.QUIET) {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$video"))) }
                            .onFailure { Toast.makeText(context, none, Toast.LENGTH_LONG).show() }
                    }
                }
                d.saga?.takeIf { !kids }?.let { saga ->
                    CineButton(tr("Saga completa: ${saga.name}", "Full saga: ${saga.name}"), style = ButtonStyle.QUIET) { go(Routes.saga(saga.id)) }
                }
            }
            ScoreTicket(d, extra)
        }
        onBack?.let { BackOverImage(it) }
    }
}

/** Boleto con las puntuaciones: TMDb siempre, y las de OMDb cuando hay clave. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScoreTicket(d: TitleDetail, extra: ExtraInfo?) {
    val p = LocalPalette.current
    val scores = buildList {
        if (d.title.rating > 0) add(Score("TMDb", String.format(Locale.US, "%.1f", d.title.rating)))
        addAll(extra?.scores.orEmpty())
    }
    if (scores.isEmpty()) return
    FlowRow(
        Modifier.background(p.paper, TicketShape(0.5f, notch = 8.dp)).padding(horizontal = 26.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(26.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        scores.forEach { s ->
            Column {
                Text(s.value, style = Type.title, color = p.ink)
                Text(s.source, style = Type.small, color = p.ink.copy(alpha = 0.75f))
            }
        }
    }
}

@Composable
private fun About(d: TitleDetail, extra: ExtraInfo?, modifier: Modifier) {
    val p = LocalPalette.current
    Column(modifier.widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        d.tagline?.let { Text(it, style = Type.section, color = p.second) }
        Text(
            d.title.overview.ifBlank { tr("TMDb no tiene sinopsis en tu idioma.", "TMDb has no overview in your language.") },
            style = Type.body, color = p.text,
        )
        extra?.director?.let { Text(tr("Dirección: ", "Director: ") + it, style = Type.small, color = p.muted) }
        extra?.awards?.let { Text(tr("Premios: ", "Awards: ") + it, style = Type.small, color = p.muted) }
        if (d.originalName != d.title.name) Text(tr("Título original: ", "Original title: ") + d.originalName, style = Type.small, color = p.muted)
    }
}

@Composable
private fun EpisodeRow(e: TmdbEpisode, seen: WatchEntry?, finished: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(
        modifier.fillMaxWidth().press(RoundedCornerShape(10.dp), focusScale = 1.02f, onClick = onClick).background(p.roomRaised),
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                LocalContainer.current.metadata.image(e.stillPath, "w300"), null,
                Modifier.width(124.dp).height(70.dp).clip(RoundedCornerShape(6.dp)).background(p.room), contentScale = ContentScale.Crop,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("${e.number}. ${e.name}", style = Type.strong, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val facts = listOfNotNull(if (finished) tr("Visto", "Watched") else null, e.airDate?.ifBlank { null }, e.runtime?.let { "$it min" }).joinToString(", ")
                if (facts.isNotEmpty()) Text(facts, style = Type.small, color = p.muted)
                if (e.overview.isNotBlank() && isWide()) Text(e.overview, style = Type.small, color = p.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (seen != null && seen.fraction > 0) ProgressLine(seen.fraction)
    }
}

@Composable
private fun Cast(d: TitleDetail, side: androidx.compose.ui.unit.Dp, go: (String) -> Unit) {
    val p = LocalPalette.current
    val metadata = LocalContainer.current.metadata
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("Reparto", "Cast"), style = Type.section, color = p.text, modifier = Modifier.padding(horizontal = side))
        LazyRow(contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(d.cast) { c ->
                Column(Modifier.width(100.dp).press(RoundedCornerShape(10.dp), label = tr("Ver filmografía", "See filmography")) { go(Routes.person(c.id)) }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    AsyncImage(metadata.image(c.profilePath, "w185"), null, Modifier.size(76.dp).clip(CircleShape).background(p.roomRaised), contentScale = ContentScale.Crop)
                    Text(c.name, style = Type.small, color = p.text, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(top = 6.dp))
                    Text(c.character.orEmpty(), style = Type.small, color = p.muted, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
