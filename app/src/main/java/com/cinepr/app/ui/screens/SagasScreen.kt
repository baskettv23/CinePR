package com.cinepr.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.cinepr.app.AppContainer
import com.cinepr.app.ui.Choice
import com.cinepr.app.ui.CineButton
import com.cinepr.app.ui.CineField
import com.cinepr.app.ui.IconButtonBox
import com.cinepr.app.ui.Loading
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.Notice
import com.cinepr.app.ui.PosterTicket
import com.cinepr.app.ui.ProgressLine
import com.cinepr.app.ui.Routes
import com.cinepr.app.ui.ScreenHeader
import com.cinepr.app.ui.Type
import com.cinepr.app.ui.backdrop
import com.cinepr.app.ui.isWide
import com.cinepr.app.ui.marqueeStyle
import com.cinepr.core.MediaType
import com.cinepr.core.Outcome
import com.cinepr.core.Title
import com.cinepr.core.tr
import com.cinepr.metadata.Saga
import com.cinepr.metadata.SagaCatalog
import com.cinepr.metadata.SagaDef
import com.cinepr.metadata.SagaGenre
import com.cinepr.metadata.SagaHit
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SagasState(
    val genre: SagaGenre? = null,
    /** Sagas ya cargadas, por clave. Un error también se guarda, para no repetir la petición sin parar. */
    val loaded: Map<String, Outcome<Saga>> = emptyMap(),
    val query: String = "",
    val hits: Outcome<List<SagaHit>>? = null,
)

class SagasViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(SagasState())
    val state = _state.asStateFlow()
    private val asked = mutableSetOf<String>()
    private var search: Job? = null

    init {
        viewModelScope.launch {
            container.refreshTick.collect {
                asked.clear()
                _state.update { it.copy(loaded = emptyMap()) }
            }
        }
    }

    /** Se llama al aparecer cada boleto: solo se piden las sagas que se llegan a ver. */
    fun load(def: SagaDef) {
        if (!asked.add(def.key)) return
        viewModelScope.launch {
            val r = container.metadata.saga(def)
            _state.update { it.copy(loaded = it.loaded + (def.key to r)) }
        }
    }

    fun genre(g: SagaGenre?) = _state.update { it.copy(genre = g) }

    fun type(text: String) {
        search?.cancel()
        _state.update { it.copy(query = text, hits = null) }
        if (text.trim().length < 2) return
        search = viewModelScope.launch {
            delay(400)
            val r = container.metadata.searchSagas(text)
            _state.update { it.copy(hits = r) }
        }
    }
}

@Composable
fun SagasScreen(go: (String) -> Unit, back: () -> Unit, update: @Composable () -> Unit) {
    val container = LocalContainer.current
    val vm: SagasViewModel = viewModel { SagasViewModel(container) }
    val state by vm.state.collectAsStateWithLifecycle()
    val library by container.library.data.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Sagas", back, update)
        if (!container.metadata.hasTmdbKey()) {
            Notice(
                tr("Falta la clave de TMDb", "TMDb key missing"),
                tr("Las sagas salen de TMDb. La clave es gratis.", "Sagas come from TMDb. The key is free."),
                action = tr("Poner la clave", "Add the key"), onAction = { go(Routes.settings("keys")) },
            )
            return@Column
        }
        val searching = state.query.trim().length >= 2
        val shown = remember(state.genre) { SagaCatalog.all.filter { state.genre == null || it.genre == state.genre } }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(132.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "filtros", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { Choice(tr("Todas", "All"), state.genre == null) { vm.genre(null) } }
                        items(SagaGenre.entries) { g -> Choice(g.label, state.genre == g) { vm.genre(g) } }
                    }
                    CineField(state.query, vm::type, tr("Buscar cualquier saga", "Search any saga"), action = ImeAction.Search, onSubmit = { keyboard?.hide() })
                }
            }
            if (searching) {
                when (val hits = state.hits) {
                    null -> item(span = { GridItemSpan(maxLineSpan) }) { Loading() }
                    is Outcome.Err -> item(span = { GridItemSpan(maxLineSpan) }) { Notice(tr("No se pudo buscar", "Couldn't search"), hits.message) }
                    is Outcome.Ok -> if (hits.value.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Notice(tr("Sin resultados", "No results"), tr("Prueba con el título de la primera película.", "Try the title of the first movie."))
                        }
                    } else {
                        items(hits.value, key = { "r${it.id}" }) { h -> PosterTicket(card(h.name, h.poster), note = tr("Ver saga", "See saga")) { go(Routes.saga(h.id)) } }
                    }
                }
            } else {
                items(shown, key = { it.key }) { def ->
                    val result = state.loaded[def.key]
                    LaunchedEffect(def.key, result == null) { if (result == null) vm.load(def) }
                    val saga = (result as? Outcome.Ok)?.value
                    val note = when (result) {
                        null -> tr("Cargando", "Loading")
                        is Outcome.Ok -> {
                            val total = result.value.movies.size
                            val seen = result.value.movies.count { it.title.key in library.seen }
                            if (seen == 0) movies(total) else tr("$seen de $total vistas", "$seen of $total watched")
                        }
                        is Outcome.Err -> tr("No disponible", "Unavailable")
                    }
                    PosterTicket(card(saga?.name ?: def.fallbackName, saga?.poster), note = note) { go(Routes.saga(def.key)) }
                }
            }
        }
    }
}

private fun movies(n: Int) = if (n == 1) tr("1 película", "1 movie") else tr("$n películas", "$n movies")

/** Solo para dibujar el boleto de una saga; no es una película y no debe guardarse. */
private fun card(name: String, poster: String?) = Title(id = 0, type = MediaType.MOVIE, name = name, poster = poster)

class SagaViewModel(private val container: AppContainer, private val key: String) : ViewModel() {
    private val _state = MutableStateFlow<Outcome<Saga>?>(null)
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch { container.refreshTick.collect { load() } }
    }

    fun retry() {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        _state.value = null
        val id = key.removePrefix("id:").toIntOrNull().takeIf { key.startsWith("id:") }
        val def = SagaCatalog.byKey(key)
        _state.value = when {
            id != null -> container.metadata.sagaById(id)
            def != null -> container.metadata.saga(def)
            else -> Outcome.Err(tr("Esta saga ya no está en la lista", "This saga is no longer listed"))
        }
    }
}

/** Una saga con todas sus películas, numeradas por orden de estreno. */
@Composable
fun SagaScreen(key: String, go: (String) -> Unit, back: () -> Unit) {
    val container = LocalContainer.current
    val vm: SagaViewModel = viewModel { SagaViewModel(container, key) }
    val state by vm.state.collectAsStateWithLifecycle()
    val library by container.library.data.collectAsStateWithLifecycle()
    val p = LocalPalette.current
    val side = if (isWide()) 48.dp else 16.dp

    Box(Modifier.fillMaxSize()) {
        when (val r = state) {
            null -> Loading(Modifier.align(Alignment.Center))
            is Outcome.Err -> Notice(tr("No se pudo abrir la saga", "Couldn't open the saga"), r.message, Modifier.align(Alignment.Center), tr("Reintentar", "Retry"), vm::retry)
            is Outcome.Ok -> {
                val saga = r.value
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(132.dp),
                    contentPadding = PaddingValues(bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }) { SagaHeader(saga, library.seen, side, go) }
                    itemsIndexed(saga.movies, key = { _, m -> m.title.id }) { i, m ->
                        val seen = library.watching.firstOrNull { it.title.key == m.title.key }?.fraction?.takeIf { it > 0 }
                        val done = m.title.key in library.seen
                        val date = if (m.released) m.title.year.orEmpty() else tr("Próximamente", "Coming soon")
                        val mark = if (done) tr("Vista", "Watched") else date
                        PosterTicket(m.title, Modifier.padding(horizontal = 8.dp), progress = if (done) 1f else seen, note = "${i + 1}. $mark") { go(Routes.detail(m.title)) }
                    }
                }
            }
        }
        IconButtonBox(
            Icons.AutoMirrored.Filled.ArrowBack, tr("Volver", "Back"),
            Modifier.padding(8.dp).background(p.room.copy(alpha = 0.7f), androidx.compose.foundation.shape.RoundedCornerShape(8.dp)), onClick = back,
        )
    }
}

@Composable
private fun SagaHeader(saga: Saga, seen: Set<String>, side: androidx.compose.ui.unit.Dp, go: (String) -> Unit) {
    val watched = saga.movies.count { it.title.key in seen }
    val next = saga.movies.firstOrNull { it.released && it.title.key !in seen }
    val p = LocalPalette.current
    Box {
        AsyncImage(backdrop(saga.backdrop), null, Modifier.fillMaxWidth().height(230.dp).background(p.roomRaised), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxWidth().height(231.dp).background(Brush.verticalGradient(0.2f to Color.Transparent, 1f to p.room)))
        Column(Modifier.padding(start = side, end = side, top = 140.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(saga.name, style = marqueeStyle(), color = p.text)
            Text(tr("${movies(saga.movies.size)}, en orden de estreno", "${movies(saga.movies.size)}, in release order"), style = Type.strong, color = p.second)
            if (saga.overview.isNotBlank()) Text(saga.overview, style = Type.body, color = p.text, modifier = Modifier.widthIn(max = 760.dp))
            Text(tr("Viste $watched de ${saga.movies.size}", "Watched $watched of ${saga.movies.size}"), style = Type.strong, color = p.text)
            ProgressLine(watched.toFloat() / saga.movies.size, Modifier.widthIn(max = 420.dp))
            if (next != null) CineButton(tr("Te toca: ${next.title.name}", "Up next: ${next.title.name}"), Modifier.padding(top = 6.dp)) { go(Routes.detail(next.title)) }
        }
    }
}
