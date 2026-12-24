package com.cinepr.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cinepr.app.AppContainer
import com.cinepr.app.ui.Choice
import com.cinepr.app.ui.Loading
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.Notice
import com.cinepr.app.ui.PosterTicket
import com.cinepr.app.ui.Routes
import com.cinepr.app.ui.ScreenHeader
import com.cinepr.core.MediaType
import com.cinepr.core.Outcome
import com.cinepr.core.Title
import com.cinepr.core.getOrNull
import com.cinepr.core.tr
import com.cinepr.metadata.Catalog
import com.cinepr.metadata.TitlePage
import com.cinepr.metadata.TmdbGenre
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GridState(
    val items: List<Title> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val hasMore: Boolean = false,
    val page: Int = 0,
)

/** Paginación común de Explorar y Buscar. Una petición nueva cancela la anterior. */
class TitlePager(private val vm: ViewModel, private val load: suspend (Int) -> Outcome<TitlePage>) {
    private val _state = MutableStateFlow(GridState())
    val state = _state.asStateFlow()
    private var job: Job? = null

    fun reset() {
        job?.cancel()
        _state.value = GridState(loading = true)
        fetch(1)
    }

    fun clear() {
        job?.cancel()
        _state.value = GridState()
    }

    fun more() {
        val s = _state.value
        if (s.loading || !s.hasMore) return
        _state.update { it.copy(loading = true) }
        fetch(s.page + 1)
    }

    private fun fetch(page: Int) {
        job = vm.viewModelScope.launch {
            when (val r = load(page)) {
                is Outcome.Ok -> _state.update {
                    // TMDb repite títulos entre páginas cuando la lista cambia; las claves duplicadas romperían la cuadrícula.
                    GridState((it.items + r.value.items).distinctBy(Title::key), false, null, r.value.hasMore, page)
                }
                is Outcome.Err -> _state.update { it.copy(loading = false, error = r.message, hasMore = false) }
            }
        }
    }
}

data class ExploreFilter(val catalog: Catalog = Catalog.TRENDING, val genre: Int? = null)

class ExploreViewModel(private val container: AppContainer, private val type: MediaType) : ViewModel() {
    private val _filter = MutableStateFlow(ExploreFilter())
    val filter = _filter.asStateFlow()
    private val _genres = MutableStateFlow<List<TmdbGenre>>(emptyList())
    val genres = _genres.asStateFlow()
    val pager = TitlePager(this) { page -> _filter.value.let { container.metadata.catalog(type, it.catalog, it.genre, page) } }

    init {
        viewModelScope.launch {
            container.refreshTick.collect {
                pager.reset()
                launch { _genres.value = container.metadata.genres(type).getOrNull().orEmpty() }
            }
        }
    }

    fun set(f: ExploreFilter) {
        if (f == _filter.value) return
        _filter.value = f
        pager.reset()
    }
}

@Composable
fun ExploreScreen(type: MediaType, go: (String) -> Unit, back: () -> Unit, update: @Composable () -> Unit) {
    val container = LocalContainer.current
    val vm: ExploreViewModel = viewModel { ExploreViewModel(container, type) }
    val grid by vm.pager.state.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val genres by vm.genres.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(if (type == MediaType.MOVIE) tr("Películas", "Movies") else "Series", back, update)
        TitleGrid(
            state = grid,
            onMore = vm.pager::more,
            onOpen = { go(Routes.detail(it)) },
            onRetry = vm.pager::reset,
            onSettings = { go(Routes.settings("keys")) },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(Catalog.entries) { c ->
                        Choice(catalogName(c), filter.catalog == c) { vm.set(filter.copy(catalog = c)) }
                    }
                }
                if (genres.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { Choice(tr("Todos los géneros", "All genres"), filter.genre == null) { vm.set(filter.copy(genre = null)) } }
                        items(genres, key = { it.id }) { g ->
                            Choice(g.name, filter.genre == g.id) { vm.set(filter.copy(genre = g.id)) }
                        }
                    }
                }
            }
        }
    }
}

private fun catalogName(c: Catalog) = when (c) {
    Catalog.TRENDING -> tr("Tendencias", "Trending")
    Catalog.POPULAR -> tr("Populares", "Popular")
    Catalog.TOP_RATED -> tr("Mejor valoradas", "Top rated")
    Catalog.RECENT -> tr("Estrenos", "New")
}

/** Cuadrícula de boletos con cabecera, carga continua y estados de error y vacío. */
@Composable
fun TitleGrid(
    state: GridState,
    onMore: () -> Unit,
    onOpen: (Title) -> Unit,
    onRetry: () -> Unit,
    onSettings: () -> Unit,
    emptyText: String = tr("Prueba con otro filtro.", "Try another filter."),
    header: (@Composable () -> Unit)? = null,
) {
    val hasKey = LocalContainer.current.metadata.hasTmdbKey()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(132.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (header != null) item(span = { GridItemSpan(maxLineSpan) }) { header() }
        items(state.items, key = { it.key }) { t -> PosterTicket(t) { onOpen(t) } }
        item(span = { GridItemSpan(maxLineSpan) }) {
            when {
                state.loading -> Loading()
                state.error != null && !hasKey -> Notice(
                    tr("Falta la clave de TMDb", "TMDb key missing"),
                    tr("Es gratis y se pide en themoviedb.org. Sin ella no hay catálogo.", "It's free from themoviedb.org. Without it there is no catalog."),
                    action = tr("Poner la clave", "Add the key"), onAction = onSettings,
                )
                state.error != null -> Notice(
                    tr("No se pudo cargar", "Couldn't load"), state.error,
                    action = tr("Reintentar", "Retry"), onAction = onRetry,
                )
                state.items.isEmpty() && state.page > 0 -> Notice(tr("Sin resultados", "No results"), emptyText)
                // Al llegar al final, este elemento entra en pantalla y pide la página siguiente.
                state.hasMore -> LaunchedEffect(state.page) { onMore() }
            }
        }
    }
}
