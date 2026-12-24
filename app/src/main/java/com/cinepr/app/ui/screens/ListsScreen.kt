package com.cinepr.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cinepr.app.AppContainer
import com.cinepr.app.ui.ButtonStyle
import com.cinepr.app.ui.CineButton
import com.cinepr.app.ui.Loading
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.Notice
import com.cinepr.app.ui.PosterTicket
import com.cinepr.app.ui.Routes
import com.cinepr.app.ui.ScreenHeader
import com.cinepr.app.ui.Type
import com.cinepr.app.ui.isWide
import com.cinepr.core.Outcome
import com.cinepr.core.Title
import com.cinepr.core.tr
import com.cinepr.sources.AddonCatalog
import com.cinepr.sources.CatalogItem
import com.cinepr.sources.SourceConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Contenido de una lista. [items] es null mientras llega la primera tanda. */
data class ListState(
    val items: List<CatalogItem>? = null,
    val error: String? = null,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
)

private fun listKey(s: SourceConfig, c: AddonCatalog) = "${s.url}|${c.type}|${c.id}"

/** Carga cada lista solo cuando su fila entra en pantalla: un addon puede ofrecer decenas. */
class ListsViewModel(private val container: AppContainer) : ViewModel() {
    private val _lists = MutableStateFlow<Map<String, ListState>>(emptyMap())
    val lists = _lists.asStateFlow()

    init {
        viewModelScope.launch {
            var last = container.refreshTick.value
            container.refreshTick.collect {
                if (it != last) {
                    last = it
                    _lists.value = emptyMap()
                }
            }
        }
    }

    fun load(source: SourceConfig, catalog: AddonCatalog, retry: Boolean = false) {
        val key = listKey(source, catalog)
        if (key in _lists.value && !retry) return
        set(key, ListState())
        viewModelScope.launch {
            when (val r = container.sources.catalog(source, catalog)) {
                is Outcome.Ok -> set(key, ListState(r.value, hasMore = catalog.hasSkip && r.value.isNotEmpty()))
                is Outcome.Err -> set(key, ListState(emptyList(), r.message))
            }
        }
    }

    fun more(source: SourceConfig, catalog: AddonCatalog) {
        val key = listKey(source, catalog)
        val now = _lists.value[key] ?: return
        val items = now.items ?: return
        if (now.loadingMore || !now.hasMore) return
        set(key, now.copy(loadingMore = true))
        viewModelScope.launch {
            val next = (container.sources.catalog(source, catalog, items.size) as? Outcome.Ok)?.value.orEmpty()
            val all = (items + next).distinctBy { it.id }
            // Hay addons que ignoran la posición y repiten la primera tanda: sin títulos nuevos, se acabó.
            set(key, ListState(all, hasMore = all.size > items.size))
        }
    }

    private fun set(key: String, state: ListState) = _lists.update { it + (key to state) }
}

/** Las listas de todos los addons activos, una fila por lista. */
@Composable
fun ListsScreen(go: (String) -> Unit, back: () -> Unit, update: @Composable () -> Unit) {
    val container = LocalContainer.current
    val vm: ListsViewModel = viewModel { ListsViewModel(container) }
    val lists by vm.lists.collectAsStateWithLifecycle()
    val sources by container.sources.sources.collectAsStateWithLifecycle()
    val open = rememberOpener(go)
    val p = LocalPalette.current
    val side = if (isWide()) 32.dp else 16.dp
    val rows = remember(sources) { sources.filter { it.enabled }.flatMap { s -> s.catalogs.map { s to it } }.distinctBy { (s, c) -> listKey(s, c) } }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("Listas", "Lists"), back, update)
        if (rows.isEmpty()) {
            Notice(
                tr("Todavía no hay listas", "No lists yet"),
                tr("Salen de los addons que ofrecen catálogos, como BetterPosters. Si ya añadiste uno, pulsa Actualizar.", "They come from addons that offer catalogs, like BetterPosters. If you already added one, press Update."),
                action = tr("Ir a Fuentes", "Go to Sources"), onAction = { go(Routes.SOURCES) },
            )
            return@Column
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            items(rows, key = { (s, c) -> listKey(s, c) }) { (source, catalog) ->
                val state = lists[listKey(source, catalog)]
                LaunchedEffect(state == null) { if (state == null) vm.load(source, catalog) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = side),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(catalog.displayName, style = Type.section, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(source.name, style = Type.small, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        CineButton(tr("Ver todo", "See all"), style = ButtonStyle.QUIET) { go(Routes.list(source.url, catalog.type, catalog.id)) }
                    }
                    val items = state?.items
                    when {
                        state?.error != null -> Row(
                            Modifier.padding(horizontal = side), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(state.error, style = Type.body, color = p.muted, modifier = Modifier.weight(1f))
                            CineButton(tr("Reintentar", "Retry"), style = ButtonStyle.PAPER) { vm.load(source, catalog, retry = true) }
                        }
                        items == null -> Loading()
                        items.isEmpty() -> Text(tr("Esta lista está vacía ahora mismo.", "This list is empty right now."), style = Type.body, color = p.muted, modifier = Modifier.padding(horizontal = side))
                        else -> LazyRow(contentPadding = PaddingValues(horizontal = side, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(items, key = { it.id }) { item -> PosterTicket(item.asTitle(), Modifier.width(136.dp)) { open(item) } }
                        }
                    }
                }
            }
        }
    }
}

/** Una lista completa, con carga continua. */
@Composable
fun ListScreen(sourceUrl: String, type: String, id: String, go: (String) -> Unit, back: () -> Unit) {
    val container = LocalContainer.current
    val vm: ListsViewModel = viewModel { ListsViewModel(container) }
    val lists by vm.lists.collectAsStateWithLifecycle()
    val sources by container.sources.sources.collectAsStateWithLifecycle()
    val open = rememberOpener(go)
    val source = sources.firstOrNull { it.url == sourceUrl }
    val catalog = source?.catalogs?.firstOrNull { it.id == id && it.type == type }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(catalog?.displayName ?: tr("Lista", "List"), back)
        if (source == null || catalog == null) {
            Notice(tr("Esta lista ya no existe", "This list is gone"), tr("Puede que hayas quitado su addon.", "You may have removed its addon."), action = tr("Volver", "Back"), onAction = back)
            return@Column
        }
        val state = lists[listKey(source, catalog)]
        LaunchedEffect(state == null) { if (state == null) vm.load(source, catalog) }
        val items = state?.items
        when {
            state?.error != null -> Notice(tr("No se pudo cargar", "Couldn't load"), state.error, action = tr("Reintentar", "Retry"), onAction = { vm.load(source, catalog, retry = true) })
            items == null -> Loading()
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(132.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(items, key = { it.id }) { item -> PosterTicket(item.asTitle()) { open(item) } }
                if (state.hasMore) item(key = "mas", span = { GridItemSpan(maxLineSpan) }) {
                    Loading()
                    LaunchedEffect(items.size) { vm.more(source, catalog) }
                }
            }
        }
    }
}

/** Abre la ficha de un título de lista: antes hay que averiguar su ID de TMDb. */
@Composable
private fun rememberOpener(go: (String) -> Unit): (CatalogItem) -> Unit {
    val container = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    return { item ->
        if (!busy) {
            busy = true
            scope.launch {
                when (val r = container.metadata.tmdbId(item.type, item.id)) {
                    is Outcome.Ok -> go(Routes.detail(item.type, r.value))
                    is Outcome.Err -> Toast.makeText(context, r.message, Toast.LENGTH_LONG).show()
                }
                busy = false
            }
        }
    }
}

/** Solo para dibujar el boleto: no lleva ID de TMDb, así que no debe guardarse en la biblioteca. */
private fun CatalogItem.asTitle() = Title(id = 0, type = type, name = name, year = year, poster = poster, rating = rating)
