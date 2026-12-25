package com.cinepr.app.ui.screens

import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cinepr.app.AppContainer
import com.cinepr.app.playback.TitleSession
import com.cinepr.app.playback.Watching
import com.cinepr.app.ui.ButtonStyle
import com.cinepr.app.ui.Choice
import com.cinepr.app.ui.CineButton
import com.cinepr.app.ui.Loading
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.LocalSettings
import com.cinepr.app.ui.Notice
import com.cinepr.app.ui.ProgressLine
import com.cinepr.app.ui.Routes
import com.cinepr.app.ui.ScreenHeader
import com.cinepr.app.ui.Type
import com.cinepr.app.ui.launchSession
import com.cinepr.app.ui.press
import com.cinepr.core.AppSettings
import com.cinepr.core.Format
import com.cinepr.core.MediaType
import com.cinepr.core.Outcome
import com.cinepr.core.tr
import com.cinepr.debrid.MagnetResolver
import com.cinepr.debrid.FileHint
import com.cinepr.debrid.ResolveState
import com.cinepr.metadata.TitleDetail
import com.cinepr.sources.SourceBatch
import com.cinepr.sources.StreamItem
import com.cinepr.sources.StreamRanker
import com.cinepr.sources.StreamSort
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StreamsState(
    val detail: TitleDetail? = null,
    val error: String? = null,
    val batches: List<SourceBatch> = emptyList(),
    /** Cuántas fuentes se están consultando. */
    val asked: Int = 0,
    val searching: Boolean = true,
    /** Hashes que el servicio debrid ya tiene listos. */
    val ready: Set<String> = emptySet(),
)

class StreamsViewModel(
    private val container: AppContainer,
    private val type: MediaType,
    private val id: Int,
    private val season: Int?,
    private val episode: Int?,
) : ViewModel() {
    private val _state = MutableStateFlow(StreamsState())
    val state = _state.asStateFlow()
    private var job: Job? = null

    init {
        search()
    }

    fun search() {
        job?.cancel()
        _state.value = StreamsState()
        job = viewModelScope.launch {
            val d = when (val r = container.metadata.detail(type, id)) {
                is Outcome.Ok -> r.value
                is Outcome.Err -> {
                    _state.value = StreamsState(error = r.message, searching = false)
                    return@launch
                }
            }
            _state.update { it.copy(detail = d, asked = container.sources.sources.value.count { s -> s.enabled && s.canPlay }) }
            val query = Watching(d, season, episode).query
            // Se adelantan mientras se elige; así al reproducir ya están.
            d.imdbId?.let { imdb -> launch { container.subtitles.warm(type, imdb, season, episode) } }
            container.sources.streams(query).collect { batch ->
                _state.update { it.copy(batches = it.batches + batch) }
                launch {
                    val ready = container.playback.ready(batch.items)
                    if (ready.isNotEmpty()) _state.update { it.copy(ready = it.ready + ready) }
                }
            }
            _state.update { it.copy(searching = false) }
        }
    }
}

/** Resuelve un magnet con el servicio debrid. Lo comparten la lista de fuentes y la Bóveda. */
class ResolveViewModel : ViewModel() {
    private val _state = MutableStateFlow<ResolveState?>(null)
    val state = _state.asStateFlow()
    private var job: Job? = null

    /** Resultado que acabó funcionando; puede no ser el que se tocó. */
    var opened: StreamItem? = null
        private set
    private var skip = false

    /**
     * Abre [chosen] y, si falla, sigue solo con los demás de [list]. El elegido puede quedarse
     * descargando el tiempo que haga falta; los demás solo valen si están listos.
     */
    fun start(container: AppContainer, w: Watching, list: List<StreamItem>, chosen: StreamItem, settings: AppSettings) {
        job?.cancel()
        skip = false
        opened = chosen
        val service = container.debrid.resolvers(settings.preferredDebrid, settings.localTorrents).firstOrNull() ?: return
        _state.value = ResolveState.Working(tr("Conectando con ${service.name}", "Connecting to ${service.name}"))
        job = viewModelScope.launch {
            var failure = ""
            service.resolve(chosen.magnet.orEmpty(), w.hint(chosen)).takeWhile { !skip }.collect {
                if (it is ResolveState.Failed) failure = it.message else _state.value = it
            }
            if (_state.value is ResolveState.Ready) return@launch
            if (!settings.autoFallback && !skip) {
                _state.value = ResolveState.Failed(failure)
                return@launch
            }
            val others = list.filter { it.key != chosen.key }.take(6)
            others.forEachIndexed { i, item ->
                _state.value = ResolveState.Working(tr("Ese no salió. Probando otro (${i + 1} de ${others.size})", "That one didn't work. Trying another (${i + 1} of ${others.size})"))
                val url = container.playback.openIfReady(w, item, settings)
                if (url != null) {
                    opened = item
                    _state.value = ResolveState.Ready(url, item.title)
                    return@launch
                }
            }
            _state.value = ResolveState.Failed(failure.ifEmpty { tr("Ninguno de los siguientes está listo. Elige otro de la lista", "None of the next ones are ready. Pick another from the list") })
        }
    }

    /** Deja de esperar por el elegido y pasa al siguiente. */
    fun tryAnother() {
        skip = true
    }

    fun start(service: MagnetResolver, magnet: String, hint: FileHint = FileHint()) {
        job?.cancel()
        _state.value = ResolveState.Working(tr("Conectando con ${service.name}", "Connecting to ${service.name}"))
        job = viewModelScope.launch { service.resolve(magnet, hint).collect { _state.value = it } }
    }

    fun close() {
        job?.cancel()
        _state.value = null
    }
}

@Composable
fun StreamsScreen(type: MediaType, id: Int, season: Int?, episode: Int?, auto: Boolean, go: (String) -> Unit, back: () -> Unit) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val settings = LocalSettings.current
    val p = LocalPalette.current
    val vm: StreamsViewModel = viewModel { StreamsViewModel(container, type, id, season, episode) }
    val resolver: ResolveViewModel = viewModel { ResolveViewModel() }
    val state by vm.state.collectAsStateWithLifecycle()
    val resolving by resolver.state.collectAsStateWithLifecycle()
    var sort by rememberSaveable { mutableStateOf(StreamSort.BEST) }
    var quality by rememberSaveable { mutableStateOf<Int?>(null) }
    var needsService by remember { mutableStateOf<StreamItem?>(null) }
    var starting by rememberSaveable { mutableStateOf(auto) }

    val all = remember(state.batches) { state.batches.flatMap { it.items } }
    val qualities = remember(all) { all.map { it.quality }.distinct().sortedDescending() }
    val direct = container.directTorrents(settings)
    // Lo que el servicio ya tiene listo no cuenta si el torrent lo baja este equipo.
    val ready = if (direct) emptySet() else state.ready
    val shown = remember(all, sort, quality, settings.quality, settings.maxSizeGb, settings.language, ready, direct) {
        StreamRanker.arrange(all, sort, settings.quality, settings.maxSizeGb, quality, settings.language, ready, container.torrentRoom(settings))
    }
    val d = state.detail
    val label = d?.title?.name.orEmpty() + if (season != null) " T$season E$episode" else ""

    val scope = rememberCoroutineScope()
    var opening by remember { mutableStateOf(false) }

    fun play(item: StreamItem, url: String) {
        val detail = d ?: return
        if (opening) return
        opening = true
        val w = Watching(detail, season, episode)
        scope.launch {
            val first = container.playback.item(w, item, url, settings)
            launchSession(context, container, p, TitleSession(container, settings, w, shown, item, first), w.entry)
            opening = false
            // Se llegó desde «Continuar»: al cerrar el vídeo se vuelve al menú, no a esta lista.
            if (auto) back()
        }
    }

    fun open(item: StreamItem) {
        val detail = d ?: return
        val url = item.url
        when {
            url != null -> play(item, url)
            item.magnet != null && container.debrid.resolvers(settings.preferredDebrid, settings.localTorrents).isNotEmpty() -> resolver.start(container, Watching(detail, season, episode), shown, item, settings)
            else -> needsService = item
        }
    }

    val startFirst by rememberUpdatedState { shown.firstOrNull()?.let { open(it) } }
    val playable = shown.firstOrNull()?.let { it.isDirect || it.infoHash in ready } == true
    LaunchedEffect(starting, state.searching, playable, shown.isEmpty()) {
        if (!starting || shown.isEmpty() || (state.searching && !playable)) return@LaunchedEffect
        // Un margen corto para las demás fuentes, o para saber qué tiene listo el servicio debrid.
        delay(if (state.searching) 3_000 else 800)
        starting = false
        startFirst()
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(label.ifEmpty { tr("Fuentes", "Sources") }, back)
        when {
            state.error != null -> Notice(tr("No se pudo buscar", "Couldn't search"), state.error.orEmpty(), action = tr("Reintentar", "Retry"), onAction = vm::search)
            d == null -> Loading()
            state.asked == 0 -> Notice(
                tr("No tienes fuentes activas", "You have no active sources"),
                tr("CinePR no trae ninguna. Añade un addon o un plugin con la URL de su manifiesto.", "CinePR ships with none. Add an addon or plugin using its manifest URL."),
                action = tr("Ir a Fuentes", "Go to Sources"), onAction = { go(Routes.SOURCES) },
            )
            else -> LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item { SearchStatus(state, shown.size, opening, starting) }
                if (all.isNotEmpty()) {
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(StreamSort.entries) { s -> Choice(s.label, sort == s) { sort = s } }
                        }
                    }
                    if (qualities.size > 1) item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item { Choice(tr("Toda calidad", "Any quality"), quality == null) { quality = null } }
                            items(qualities) { q -> Choice(qualityName(q), quality == q) { quality = q } }
                        }
                    }
                }
                items(shown, key = { it.key }) { StreamRow(it, it.infoHash in ready) { open(it) } }
                if (!state.searching && shown.isEmpty()) item {
                    Notice(
                        tr("Ninguna fuente lo tiene", "No source has it"),
                        if (all.isEmpty()) tr("Prueba a añadir otra fuente o a actualizar las que tienes.", "Try adding another source or updating the ones you have.")
                        else tr("Los filtros o el tamaño máximo de Ajustes ocultan los resultados.", "Your filters or the maximum size in Settings are hiding the results."),
                        action = tr("Buscar otra vez", "Search again"), onAction = vm::search,
                    )
                }
            }
        }
    }

    ResolveDialog(resolving, resolver::close, resolver::tryAnother) { url -> resolver.opened?.let { play(it, url) } }

    needsService?.let { item ->
        val none = tr("No hay ninguna app que abra magnets", "No app can open magnets")
        AlertDialog(
            onDismissRequest = { needsService = null },
            containerColor = p.roomRaised,
            title = { Text(tr("Esto es un torrent", "This is a torrent"), style = Type.section, color = p.text) },
            text = {
                Text(
                    tr("Para reproducirlo aquí, conecta Real-Debrid o TorBox, o activa «Torrents sin servicio» en Ajustes. También puedes abrirlo en otra app.", "To play it here, connect Real-Debrid or TorBox, or turn on “Torrents without a service” in Settings. You can also open it in another app."),
                    style = Type.body, color = p.text,
                )
            },
            confirmButton = { CineButton(tr("Conectar", "Connect")) { needsService = null; go(Routes.settings("debrid")) } },
            dismissButton = {
                CineButton(tr("Otra app", "Other app"), style = ButtonStyle.QUIET) {
                    needsService = null
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.magnet))) }
                        .onFailure { Toast.makeText(context, none, Toast.LENGTH_LONG).show() }
                }
            },
        )
    }
}

private fun qualityName(q: Int) = when (q) {
    0 -> tr("Sin indicar", "Unknown")
    2160 -> "4K"
    else -> "${q}p"
}

@Composable
private fun SearchStatus(state: StreamsState, count: Int, opening: Boolean, starting: Boolean) {
    val p = LocalPalette.current
    val failed = state.batches.filter { it.error != null }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            if (opening) tr("Preparando subtítulos y vídeo", "Preparing subtitles and video")
            else if (starting && (state.searching || count > 0)) tr("Buscando el mejor enlace para seguir", "Finding the best link to continue")
            else if (state.searching) tr("Respondieron ${state.batches.size} de ${state.asked} fuentes", "${state.batches.size} of ${state.asked} sources responded")
            else if (count == 1) tr("1 resultado", "1 result") else tr("$count resultados", "$count results"),
            style = Type.strong, color = p.text,
        )
        if (state.searching || opening) ProgressLine(null)
        failed.forEach { Text("${it.source.name}: ${it.error}", style = Type.small, color = p.muted) }
    }
}

/** Fila con forma de boleto: calidad en el talón de color; tamaño, seeds y fuente en el cuerpo. */
@Composable
private fun StreamRow(s: StreamItem, ready: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().press(RoundedCornerShape(10.dp), focusScale = 1.02f, onClick = onClick).background(p.roomRaised).heightIn(min = 84.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.padding(start = 12.dp).width(74.dp).background(if (s.quality >= 1080) p.accent else p.paper, RoundedCornerShape(6.dp)).padding(vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(s.qualityLabel, style = Type.section, color = if (s.quality >= 1080) p.onAccent else p.ink, maxLines = 1)
        }
        Column(Modifier.weight(1f).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(s.title, style = Type.strong, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val facts = listOfNotNull(
                s.sizeBytes?.let(Format::bytes),
                s.seeds?.let { "$it seeds" },
                when {
                    s.isDirect -> tr("Enlace directo", "Direct link")
                    ready -> tr("Listo para ver", "Ready to watch")
                    else -> "Torrent"
                },
            )
            Text(facts.joinToString("   "), style = Type.small, color = p.text)
            Text((listOf(s.sourceName) + s.tags).joinToString(", "), style = Type.small, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun ResolveDialog(state: ResolveState?, onClose: () -> Unit, onAnother: (() -> Unit)? = null, onReady: (String) -> Unit) {
    val p = LocalPalette.current
    LaunchedEffect(state) {
        if (state is ResolveState.Ready) {
            onClose()
            onReady(state.url)
        }
    }
    if (state == null || state is ResolveState.Ready) return
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = p.roomRaised,
        title = {
            Text(
                if (state is ResolveState.Failed) tr("No se pudo preparar", "Couldn't prepare it") else tr("Preparando el vídeo", "Preparing the video"),
                style = Type.section, color = p.text,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                val container = LocalContainer.current
                val settings = LocalSettings.current
                val local = container.directTorrents(settings)
                when (state) {
                    is ResolveState.Working -> {
                        Text(state.message + (state.progress?.let { ": ${(it * 100).toInt()} %" } ?: ""), style = Type.body, color = p.text)
                        ProgressLine(state.progress)
                        if (state.progress != null) Text(
                            if (local) tr("Lo descarga este equipo: depende de cuánta gente lo comparta.", "This device is downloading it: speed depends on how many people share it.")
                            else tr("Si aún no lo tenía descargado puede tardar. Cierra sin miedo: seguirá en la Bóveda.", "If it wasn't already downloaded this can take a while. You can close this: it stays in the Vault."),
                            style = Type.small, color = p.muted,
                        )
                    }
                    is ResolveState.Failed -> Text(state.message, style = Type.body, color = p.text)
                    is ResolveState.Ready -> Unit
                }
            }
        },
        confirmButton = { CineButton(tr("Cerrar", "Close"), style = ButtonStyle.PAPER, onClick = onClose) },
        dismissButton = {
            // Con porcentaje a la vista, el servicio lo está descargando y puede tardar.
            if (onAnother != null && state is ResolveState.Working && state.progress != null) {
                CineButton(tr("Probar otro", "Try another"), style = ButtonStyle.QUIET, onClick = onAnother)
            }
        },
    )
}
