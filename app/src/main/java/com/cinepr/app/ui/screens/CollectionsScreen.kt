package com.cinepr.app.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.cinepr.app.AppContainer
import com.cinepr.app.BuildConfig
import com.cinepr.app.ui.ButtonStyle
import com.cinepr.app.ui.Choice
import com.cinepr.app.ui.CineButton
import com.cinepr.app.ui.CineField
import com.cinepr.app.ui.Loading
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.Notice
import com.cinepr.app.ui.Panel
import com.cinepr.app.ui.ProgressLine
import com.cinepr.app.ui.Routes
import com.cinepr.app.ui.ScreenHeader
import com.cinepr.app.ui.Type
import com.cinepr.app.ui.isWide
import com.cinepr.app.ui.press
import com.cinepr.core.Outcome
import com.cinepr.core.tr
import com.cinepr.metadata.ShelfFolder
import com.cinepr.metadata.ShelfPack
import com.cinepr.metadata.ShelfSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ImportForm(val busy: Boolean = false, val error: String? = null)

class CollectionsImportViewModel(private val container: AppContainer) : ViewModel() {
    private val _form = MutableStateFlow(ImportForm())
    val form = _form.asStateFlow()

    init {
        viewModelScope.launch { container.collections.open() }
    }

    fun run(block: suspend () -> Outcome<ShelfPack>) {
        if (_form.value.busy) return
        _form.value = ImportForm(busy = true)
        viewModelScope.launch { _form.value = ImportForm(error = (block() as? Outcome.Err)?.message) }
    }

    fun remove() {
        viewModelScope.launch { container.collections.remove() }
    }
}

private fun folders(n: Int) = if (n == 1) tr("1 carpeta", "1 folder") else tr("$n carpetas", "$n folders")

/** Traer colecciones: las de Kaptain con un botón, o cualquier JSON de Nuvio por enlace o archivo. */
@Composable
private fun ImportPanel() {
    val container = LocalContainer.current
    val context = LocalContext.current
    val p = LocalPalette.current
    val vm: CollectionsImportViewModel = viewModel { CollectionsImportViewModel(container) }
    val form by vm.form.collectAsStateWithLifecycle()
    val state by container.collections.state.collectAsStateWithLifecycle()
    var link by rememberSaveable { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.run { container.collections.importStream { context.contentResolver.openInputStream(uri) } }
    }
    fun byLink() {
        if (link.isNotBlank()) vm.run { container.collections.importUrl(link).also { if (it is Outcome.Ok) link = "" } }
    }

    state.pack?.let { pack ->
        Panel {
            Text(tr("${pack.shelves.size} colecciones, ${folders(pack.folders)}", "${pack.shelves.size} collections, ${folders(pack.folders)}"), style = Type.section, color = p.text)
            if (pack.skipped > 0) {
                Text(tr("Otras ${folders(pack.skipped)} no se muestran: dependen de addons de Nuvio o de Trakt.", "Another ${folders(pack.skipped)} aren't shown: they depend on Nuvio addons or Trakt."), style = Type.small, color = p.muted)
            }
            CineButton(tr("Quitar colecciones", "Remove collections"), style = ButtonStyle.QUIET, onClick = vm::remove)
        }
    }
    Panel {
        Text(if (state.pack != null) tr("Cambiar por otras", "Replace them") else tr("Trae tus colecciones", "Bring your collections"), style = Type.section, color = p.text)
        CineButton(tr("Traer las de Kaptain", "Get Kaptain's"), Modifier.fillMaxWidth(), enabled = !form.busy) { vm.run { container.collections.importUrl(BuildConfig.KAPTAIN_URL) } }
        Text(tr("Se bajan del GitHub público de su autor. No son de CinePR.", "Downloaded from the author's public GitHub. They aren't CinePR's."), style = Type.small, color = p.muted)
        CineField(link, { link = it }, tr("O el enlace de un JSON de Nuvio", "Or the link to a Nuvio JSON"), uri = true, onSubmit = ::byLink)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CineButton(tr("Importar enlace", "Import link"), style = ButtonStyle.PAPER, enabled = link.isNotBlank() && !form.busy, onClick = ::byLink)
            CineButton(tr("Elegir archivo", "Pick a file"), style = ButtonStyle.QUIET, enabled = !form.busy) {
                // Muchas teles no traen explorador de archivos.
                runCatching { picker.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }
                    .onFailure { Toast.makeText(context, tr("Este equipo no tiene explorador de archivos. Usa el enlace, o impórtalo en el móvil y pásalo a la TV", "This device has no file browser. Use the link, or import it on your phone and send it to the TV"), Toast.LENGTH_LONG).show() }
            }
        }
        if (form.busy) ProgressLine(null)
        form.error?.let { Text(it, style = Type.body, color = p.accent) }
        Text(tr("En Nuvio: Account > Collections > Export. Desde el móvil también viajan con Ajustes > Pasar a la TV.", "In Nuvio: Account > Collections > Export. From your phone they also travel with Settings > Send to TV."), style = Type.small, color = p.muted)
    }
}

@Composable
fun CollectionsImportScreen(back: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("Importar colecciones", "Import collections"), back)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) { ImportPanel() }
    }
}

private const val ROW = 24

/** Las colecciones importadas, una fila por cada una. */
@Composable
fun CollectionsScreen(go: (String) -> Unit, back: () -> Unit) {
    val container = LocalContainer.current
    val p = LocalPalette.current
    val state by container.collections.state.collectAsStateWithLifecycle()
    val side = if (isWide()) 32.dp else 16.dp
    LaunchedEffect(Unit) { container.collections.open() }
    val pack = state.pack

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("Colecciones", "Collections"), back) {
            if (pack != null) CineButton(tr("Importar", "Import"), style = ButtonStyle.QUIET) { go(Routes.COLLECTIONS_IMPORT) }
        }
        when {
            !state.ready -> Loading()
            pack == null -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) { ImportPanel() }
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                itemsIndexed(pack.shelves) { s, shelf ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.padding(horizontal = side), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(shelf.title, style = Type.section, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${shelf.folders.size}", style = Type.strong, color = p.muted)
                        }
                        LazyRow(contentPadding = PaddingValues(horizontal = side, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            itemsIndexed(shelf.folders.take(ROW)) { i, f -> FolderCard(f, Modifier.width(if (f.wide) 208.dp else 124.dp)) { go(Routes.folder(s, i)) } }
                            if (shelf.folders.size > ROW) item { CineButton(tr("Ver las ${shelf.folders.size}", "See all ${shelf.folders.size}"), style = ButtonStyle.PAPER) { go(Routes.shelf(s)) } }
                        }
                    }
                }
            }
        }
    }
}

/** Todas las carpetas de una colección, con buscador. */
@Composable
fun ShelfScreen(index: Int, go: (String) -> Unit, back: () -> Unit) {
    val container = LocalContainer.current
    val state by container.collections.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { container.collections.open() }
    val shelf = state.pack?.shelves?.getOrNull(index)
    var query by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(shelf?.title ?: tr("Colección", "Collection"), back)
        if (shelf == null) {
            if (!state.ready) Loading() else Gone(back)
            return@Column
        }
        CineField(query, { query = it }, tr("Buscar aquí", "Search here"), Modifier.padding(horizontal = 16.dp))
        val shown = remember(shelf, query) { shelf.folders.withIndex().filter { query.isBlank() || it.value.title.contains(query.trim(), ignoreCase = true) } }
        LazyVerticalGrid(
            GridCells.Adaptive(if (shelf.folders.first().wide) 200.dp else 124.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { itemsIndexed(shown, key = { _, f -> f.index }) { _, f -> FolderCard(f.value) { go(Routes.folder(index, f.index)) } } }
    }
}

@Composable
private fun Gone(back: () -> Unit) =
    Notice(tr("Esta colección ya no está", "This collection is gone"), tr("Puede que la hayas cambiado por otra.", "You may have replaced it."), action = tr("Volver", "Back"), onAction = back)

@Composable
private fun FolderCard(f: ShelfFolder, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    var broken by remember(f.cover) { mutableStateOf(f.cover == null) }
    Box(
        modifier.aspectRatio(if (f.wide) 16f / 9f else 2f / 3f)
            .press(RoundedCornerShape(10.dp), onClick = onClick)
            .semantics { contentDescription = f.title }
            .background(if (broken) p.paper else p.roomRaised),
        contentAlignment = Alignment.Center,
    ) {
        if (!broken) AsyncImage(f.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onError = { broken = true })
        if (broken) {
            Text(f.title, style = Type.section, color = p.ink, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(10.dp).clearAndSetSemantics { })
        } else if (!f.hideTitle) {
            Text(
                f.title, style = Type.small.copy(fontWeight = Type.section.fontWeight), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.62f)).padding(horizontal = 8.dp, vertical = 4.dp).clearAndSetSemantics { },
            )
        }
    }
}

class FolderViewModel(private val container: AppContainer, private var source: ShelfSource) : ViewModel() {
    val pager = TitlePager(this) { page -> container.metadata.shelf(source, page) }

    init {
        viewModelScope.launch { container.refreshTick.collect { pager.reset() } }
    }

    fun pick(s: ShelfSource) {
        if (s == source) return
        source = s
        pager.reset()
    }
}

/** Una carpeta: sus listas como botones y, debajo, los títulos de la elegida. */
@Composable
fun FolderScreen(shelf: Int, index: Int, go: (String) -> Unit, back: () -> Unit) {
    val container = LocalContainer.current
    val state by container.collections.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { container.collections.open() }
    val folder = state.pack?.shelves?.getOrNull(shelf)?.folders?.getOrNull(index)
    var chosen by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(folder?.title ?: tr("Carpeta", "Folder"), back)
        if (folder == null) {
            if (!state.ready) Loading() else Gone(back)
            return@Column
        }
        val vm: FolderViewModel = viewModel { FolderViewModel(container, folder.sources.getOrElse(chosen) { folder.sources.first() }) }
        val grid by vm.pager.state.collectAsStateWithLifecycle()
        TitleGrid(
            state = grid, onMore = vm.pager::more, onOpen = { go(Routes.detail(it)) }, onRetry = vm.pager::reset, onSettings = { go(Routes.settings("keys")) },
            emptyText = tr("TMDb no tiene nada en esta lista ahora.", "TMDb has nothing in this list right now."),
        ) {
            if (folder.sources.size > 1) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(folder.sources) { i, s ->
                    Choice(s.title.ifBlank { "${i + 1}" }, chosen == i) {
                        chosen = i
                        vm.pick(s)
                    }
                }
            }
        }
    }
}
