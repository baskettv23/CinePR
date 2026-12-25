package com.cinepr.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.cinepr.app.ui.ButtonStyle
import com.cinepr.app.ui.Choice
import com.cinepr.app.ui.CineButton
import com.cinepr.app.ui.CineField
import com.cinepr.app.ui.IconButtonBox
import com.cinepr.app.ui.Loading
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.LocalSettings
import com.cinepr.app.ui.Notice
import com.cinepr.app.ui.Panel
import com.cinepr.app.ui.ProgressLine
import com.cinepr.app.ui.Routes
import com.cinepr.app.ui.ScreenHeader
import com.cinepr.app.ui.Type
import com.cinepr.app.ui.launchPlayer
import com.cinepr.core.Format
import com.cinepr.core.Outcome
import com.cinepr.core.tr
import com.cinepr.debrid.CloudFile
import com.cinepr.debrid.CloudItem
import com.cinepr.debrid.DebridService
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VaultState(
    val service: DebridService? = null,
    val items: List<CloudItem>? = null,
    val error: String? = null,
    val openItem: String? = null,
    val files: List<CloudFile>? = null,
    val message: String? = null,
)

class VaultViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(VaultState())
    val state = _state.asStateFlow()
    private var job: Job? = null

    fun select(service: DebridService) {
        job?.cancel()
        _state.value = VaultState(service = service)
        job = viewModelScope.launch {
            when (val r = service.cloud()) {
                is Outcome.Ok -> _state.update { it.copy(items = r.value) }
                is Outcome.Err -> _state.update { it.copy(error = r.message) }
            }
        }
    }

    fun toggle(item: CloudItem) {
        val service = _state.value.service ?: return
        if (_state.value.openItem == item.id) {
            _state.update { it.copy(openItem = null, files = null) }
            return
        }
        _state.update { it.copy(openItem = item.id, files = null, message = null) }
        viewModelScope.launch {
            when (val r = service.files(item.id)) {
                is Outcome.Ok -> _state.update { if (it.openItem == item.id) it.copy(files = r.value) else it }
                is Outcome.Err -> _state.update { it.copy(openItem = null, message = r.message) }
            }
        }
    }

    fun play(item: CloudItem, file: CloudFile, onReady: (String) -> Unit) {
        val service = _state.value.service ?: return
        viewModelScope.launch {
            when (val r = service.link(item.id, file.id)) {
                is Outcome.Ok -> onReady(r.value)
                is Outcome.Err -> _state.update { it.copy(message = r.message) }
            }
        }
    }

    fun delete(item: CloudItem) {
        val service = _state.value.service ?: return
        viewModelScope.launch {
            when (val r = service.delete(item.id)) {
                is Outcome.Ok -> _state.update { it.copy(items = it.items?.filter { i -> i.id != item.id }) }
                is Outcome.Err -> _state.update { it.copy(message = r.message) }
            }
        }
    }
}

/** Bóveda: pegar un magnet o un enlace, y ver lo que ya hay en la cuenta debrid. */
@Composable
fun VaultScreen(go: (String) -> Unit, back: () -> Unit) {
    val container = LocalContainer.current
    val settings = LocalSettings.current
    val context = LocalContext.current
    val p = LocalPalette.current
    val vm: VaultViewModel = viewModel { VaultViewModel(container) }
    val resolver: ResolveViewModel = viewModel { ResolveViewModel() }
    val state by vm.state.collectAsStateWithLifecycle()
    val resolving by resolver.state.collectAsStateWithLifecycle()
    val services = container.debrid.configured()
    var link by rememberSaveable { mutableStateOf("") }
    var linkError by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<CloudItem?>(null) }

    androidx.compose.runtime.LaunchedEffect(services.size) {
        if (state.service == null) container.debrid.active(settings.preferredDebrid)?.let(vm::select)
    }

    fun open() {
        val text = link.trim()
        val service = state.service.takeIf { !container.directTorrents(settings) } ?: container.debrid.resolvers(settings.preferredDebrid, settings.localTorrents).firstOrNull()
        linkError = null
        when {
            text.startsWith("magnet:?") && service != null -> resolver.start(service, text)
            text.startsWith("magnet:?") -> linkError = tr("Para abrir un magnet, conecta antes un servicio debrid.", "To open a magnet, connect a debrid service first.")
            text.startsWith("http://") || text.startsWith("https://") ->
                launchPlayer(context, p, text, text.substringBefore('?').substringAfterLast('/').ifBlank { "CinePR" })
            else -> linkError = tr("Pega un magnet (magnet:?…) o un enlace de vídeo (https://…).", "Paste a magnet (magnet:?…) or a video link (https://…).")
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("Bóveda", "Vault"), back) {
            state.service?.let { s -> IconButtonBox(Icons.Filled.Refresh, tr("Recargar", "Reload")) { vm.select(s) } }
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Panel {
                    CineField(link, { link = it }, tr("Magnet, MP4 o m3u8", "Magnet, MP4 or m3u8"), uri = true, onSubmit = ::open)
                    CineButton(tr("Reproducir", "Play"), Modifier.fillMaxWidth(), Icons.Filled.PlayArrow, enabled = link.isNotBlank(), onClick = ::open)
                    linkError?.let { Text(it, style = Type.small, color = p.text) }
                }
            }
            if (services.isEmpty()) {
                item {
                    Notice(
                        tr("Sin servicio debrid", "No debrid service"),
                        tr("Con Real-Debrid o TorBox, CinePR convierte magnets en vídeo y muestra aquí tus descargas.", "With Real-Debrid or TorBox, CinePR turns magnets into video and lists your downloads here."),
                        action = tr("Conectar servicio", "Connect a service"), onAction = { go(Routes.settings("debrid")) },
                    )
                }
                return@LazyColumn
            }
            if (services.size > 1) item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    services.forEach { s -> Choice(s.name, state.service?.id == s.id) { vm.select(s) } }
                }
            }
            state.message?.let { item { Text(it, style = Type.body, color = p.accent) } }
            val list = state.items
            when {
                state.error != null -> item {
                    Notice(tr("No se pudo abrir", "Couldn't open"), state.error.orEmpty(), action = tr("Reintentar", "Retry"), onAction = { state.service?.let(vm::select) })
                }
                list == null -> item { Loading() }
                list.isEmpty() -> item { Notice(tr("Tu cuenta está vacía", "Your account is empty"), tr("Los torrents que abras desde CinePR aparecerán aquí.", "Torrents you open from CinePR will show up here.")) }
                else -> items(list, key = { it.id }) { item ->
                    Panel {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(item.name, style = Type.strong, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    Format.bytes(item.sizeBytes) + if (item.ready) "" else tr(", descargando ${(item.progress * 100).toInt()} %", ", downloading ${(item.progress * 100).toInt()}%"),
                                    style = Type.small, color = p.muted,
                                )
                            }
                            IconButtonBox(Icons.Filled.Delete, tr("Eliminar", "Delete")) { deleting = item }
                        }
                        if (!item.ready) {
                            ProgressLine(item.progress)
                        } else {
                            CineButton(if (state.openItem == item.id) tr("Ocultar vídeos", "Hide videos") else tr("Ver vídeos", "Show videos"), style = ButtonStyle.PAPER) { vm.toggle(item) }
                        }
                        if (state.openItem == item.id) {
                            val files = state.files
                            when {
                                files == null -> ProgressLine(null)
                                files.isEmpty() -> Text(tr("No hay vídeos en este torrent.", "This torrent has no videos."), style = Type.small, color = p.muted)
                                else -> files.forEach { f ->
                                    CineButton(f.name, Modifier.fillMaxWidth(), Icons.Filled.PlayArrow, ButtonStyle.QUIET) {
                                        vm.play(item, f) { url -> launchPlayer(context, p, url, f.name) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    ResolveDialog(resolving, resolver::close) { launchPlayer(context, p, it, "CinePR") }

    deleting?.let { item ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = p.roomRaised,
            title = { Text(tr("¿Eliminar de ${state.service?.name}?", "Delete from ${state.service?.name}?"), style = Type.section, color = p.text) },
            text = { Text(tr("Se borrará de tu cuenta: ${item.name}", "It will be deleted from your account: ${item.name}"), style = Type.body, color = p.text) },
            confirmButton = { CineButton(tr("Eliminar", "Delete")) { vm.delete(item); deleting = null } },
            dismissButton = { CineButton(tr("Conservar", "Keep"), style = ButtonStyle.QUIET) { deleting = null } },
        )
    }
}
