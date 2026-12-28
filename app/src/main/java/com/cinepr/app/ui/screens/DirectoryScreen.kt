package com.cinepr.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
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
import com.cinepr.app.ui.CineField
import com.cinepr.app.ui.Loading
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.Notice
import com.cinepr.app.ui.Panel
import com.cinepr.app.ui.ScreenHeader
import com.cinepr.app.ui.Type
import com.cinepr.core.Outcome
import com.cinepr.core.tr
import com.cinepr.sources.DirectoryEntry
import com.cinepr.sources.KnownSources
import com.cinepr.sources.SourceConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.Normalizer

data class DirectoryState(
    val entries: List<DirectoryEntry>? = null,
    val error: String? = null,
    val adding: Set<String> = emptySet(),
    /** Por qué no se pudo añadir, por dirección. */
    val failed: Map<String, String> = emptyMap(),
)

class DirectoryViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(DirectoryState())
    val state = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = DirectoryState()
        viewModelScope.launch {
            _state.value = when (val r = container.sources.directory()) {
                is Outcome.Ok -> DirectoryState(r.value)
                is Outcome.Err -> DirectoryState(error = r.message)
            }
        }
    }

    fun add(url: String) {
        if (url in _state.value.adding) return
        _state.update { it.copy(adding = it.adding + url, failed = it.failed - url) }
        viewModelScope.launch {
            val r = container.sources.add(url)
            _state.update { it.copy(adding = it.adding - url, failed = if (r is Outcome.Err) it.failed + (url to r.message) else it.failed) }
        }
    }
}

private val spanishWords = Regex("""español|espanol|spanish|castellano|latino|latam|películas|subtítulos""", RegexOption.IGNORE_CASE)

private enum class Offer(val es: String, val en: String, val has: (SourceConfig) -> Boolean) {
    SPANISH("En español", "In Spanish", { spanishWords.containsMatchIn(it.name + " " + it.description) }),
    LISTS("Listas", "Lists", { it.catalogs.isNotEmpty() }),
    SUBTITLES("Subtítulos", "Subtitles", { it.hasSubtitles }),
    LINKS("Enlaces", "Links", { it.hasStreams });

    val label: String get() = tr(es, en)
}

private val marks = Regex("\\p{M}+")
private fun String.plain() = Normalizer.normalize(this, Normalizer.Form.NFD).replace(marks, "").lowercase()

/** Addons publicados por la comunidad, para añadirlos sin escribir su dirección. */
@Composable
fun DirectoryScreen(back: () -> Unit) {
    val container = LocalContainer.current
    val vm: DirectoryViewModel = viewModel { DirectoryViewModel(container) }
    val state by vm.state.collectAsStateWithLifecycle()
    val mine by container.sources.sources.collectAsStateWithLifecycle()
    val p = LocalPalette.current
    var query by rememberSaveable { mutableStateOf("") }
    var offer by rememberSaveable { mutableStateOf<Offer?>(null) }
    val entries = state.entries
    val q = query.trim().plain()
    fun found(e: DirectoryEntry) = q.isEmpty() || q in e.source.name.plain() || q in e.source.description.plain()
    val spanish = remember { tr("es", "en") == "es" }
    val known = remember(spanish, q) { KnownSources.list(spanish).filter(::found) }
    val shown = remember(entries, q, offer) { entries.orEmpty().filter { e -> (offer == null || offer!!.has(e.source)) && found(e) } }
    val counts = remember(entries) { Offer.entries.associateWith { o -> entries.orEmpty().count { o.has(it.source) } } }
    val whole: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

    @Composable
    fun Card(e: DirectoryEntry, added: Boolean) =
        EntryCard(e, added, busy = e.source.url in state.adding, error = state.failed[e.source.url]) { vm.add(e.source.url) }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("Explorar fuentes", "Browse sources"), back)
        LazyVerticalGrid(
            GridCells.Adaptive(320.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "buscar", span = whole) { CineField(query, { query = it }, tr("Buscar, por ejemplo: español", "Search, e.g. subtitles"), action = ImeAction.Search) }
            if (known.isNotEmpty()) {
                item(key = "conocidas", span = whole) {
                    Heading(
                        tr("Para encontrar películas y series", "To find movies and series"),
                        tr("Buscan en webs públicas de torrents. Úsalas solo para lo que tengas derecho a ver. No son de CinePR y a veces se caen.", "They search public torrent sites. Only use them for content you have the right to watch. They aren't part of CinePR and sometimes go down."),
                    )
                }
                // Con otra configuración sigue siendo el mismo buscador: basta con que coincida el dominio.
                items(known, key = { it.source.url }) { e -> Card(e, added = mine.any { it.host == e.source.host }) }
            }
            item(key = "comunidad", span = whole) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Heading(
                        tr("Listas, subtítulos y más", "Lists, subtitles and more"),
                        tr("Salen de stremio-addons.net y del directorio de Stremio; CinePR no las revisa. Las de Enlaces a veces solo llevan a páginas web, que aquí no se abren.", "From stremio-addons.net and Stremio's own directory; CinePR doesn't review them. Links ones sometimes only point to web pages, which aren't opened here."),
                    )
                    if (entries != null) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { Choice("${tr("Todas", "All")}  ${entries.size}", offer == null) { offer = null } }
                        items(Offer.entries) { o -> Choice("${o.label}  ${counts[o] ?: 0}", offer == o) { offer = o } }
                    }
                }
            }
            when {
                state.error != null -> item(span = whole) { Notice(tr("No se pudo abrir el directorio", "Couldn't open the directory"), state.error.orEmpty(), action = tr("Reintentar", "Retry"), onAction = vm::load) }
                entries == null -> item(span = whole) { Loading() }
                shown.isEmpty() -> item(span = whole) { Notice(tr("Sin resultados", "No results"), tr("Prueba con otra palabra.", "Try another word.")) }
                else -> items(shown, key = { it.source.url }) { e -> Card(e, added = mine.any { it.url == e.source.url }) }
            }
        }
    }
}

@Composable
private fun Heading(title: String, about: String) {
    val p = LocalPalette.current
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = Type.section, color = p.text)
        Text(about, style = Type.small, color = p.muted)
    }
}

@Composable
private fun EntryCard(e: DirectoryEntry, added: Boolean, busy: Boolean, error: String?, onAdd: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    fun setup() {
        // Muchas teles no traen navegador.
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(e.setupUrl))) }.onFailure {
            Toast.makeText(context, tr("Este equipo no tiene navegador. Configúrala en el móvil y pásala con Ajustes > Pasar a la TV", "This device has no browser. Set it up on your phone and use Settings > Send to TV"), Toast.LENGTH_LONG).show()
        }
    }
    Panel {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            var broken by remember(e.logo) { mutableStateOf(e.logo == null) }
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(p.quiet), contentAlignment = Alignment.Center) {
                if (broken) Text(e.source.name.first().uppercase(), style = Type.section, color = p.text)
                else AsyncImage(e.logo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, onError = { broken = true })
            }
            Column(Modifier.weight(1f)) {
                Text(e.source.name, style = Type.section, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val offers = Offer.entries.filter { it != Offer.SPANISH && it.has(e.source) }.joinToString(", ") { it.label }
                Text(offers.ifEmpty { tr("Según lo configures", "Depends on setup") }, style = Type.small, color = p.muted, maxLines = 1)
            }
        }
        Text(e.source.description.replace(Regex("\\s+"), " ").trim(), style = Type.small, color = p.text, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!e.needsSetup) {
                CineButton(
                    when { added -> tr("Añadida", "Added"); busy -> tr("Añadiendo", "Adding"); else -> tr("Añadir", "Add") },
                    icon = if (added || busy) null else Icons.Filled.Add,
                    // No se desactiva: con el mando se perdería la selección justo al pulsarlo.
                    style = if (added || busy) ButtonStyle.QUIET else ButtonStyle.MAIN,
                    onClick = { if (!added && !busy) onAdd() },
                )
            }
            if (e.configurable) CineButton(tr("Configurar", "Set up"), style = if (e.needsSetup) ButtonStyle.PAPER else ButtonStyle.QUIET, onClick = ::setup)
        }
        if (error != null) Text(error, style = Type.small, color = p.accent)
        else if (e.needsSetup) Text(tr("Rellena su página y pulsa Install: vuelve sola a CinePR.", "Fill in its page and press Install: it comes back to CinePR."), style = Type.small, color = p.muted)
    }
}

/** La dirección que trae un enlace stremio://, si es la de un addon. */
fun addonLink(l: Uri): String? = l.toString().takeIf { l.scheme == "stremio" && !l.host.isNullOrBlank() && l.path.orEmpty().endsWith("/manifest.json") }

/** Llega una fuente desde una web: nunca se añade sin preguntar. */
@Composable
fun AddLinkDialog(url: String, onClose: () -> Unit) {
    val repo = LocalContainer.current.sources
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<String?>(null) }
    val host = remember(url) { Uri.parse(url).host.orEmpty() }
    LaunchedEffect(url) { done = null }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = p.roomRaised,
        title = { Text(tr("¿Añadir esta fuente?", "Add this source?"), style = Type.section, color = p.text) },
        text = { Text(done ?: tr("Viene de $host. Añádela solo si la acabas de pedir tú.", "It comes from $host. Only add it if you just requested it."), style = Type.body, color = p.text, modifier = Modifier.padding(top = 4.dp)) },
        confirmButton = {
            if (done != null) CineButton(tr("Listo", "Done"), onClick = onClose)
            else CineButton(if (busy) tr("Añadiendo", "Adding") else tr("Añadir", "Add"), enabled = !busy) {
                busy = true
                scope.launch {
                    done = when (val r = repo.add(url)) {
                        is Outcome.Ok -> tr("${r.value.name} ya está en Fuentes.", "${r.value.name} is now in Sources.")
                        is Outcome.Err -> r.message
                    }
                    busy = false
                }
            }
        },
        dismissButton = { if (done == null) CineButton(tr("No", "No"), style = ButtonStyle.QUIET, onClick = onClose) },
    )
}
