package com.cinepr.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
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
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.LocalSettings
import com.cinepr.app.ui.Notice
import com.cinepr.app.ui.Panel
import com.cinepr.app.ui.ProgressLine
import com.cinepr.app.ui.ScreenHeader
import com.cinepr.app.ui.Type
import com.cinepr.app.ui.launchChannel
import com.cinepr.core.Outcome
import com.cinepr.core.tr
import com.cinepr.sources.sports.ListConfig
import com.cinepr.sources.sports.Sport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

data class ListForm(val busy: Boolean = false, val error: String? = null)

class SportsListViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(ListForm())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch { container.sports.open() }
    }

    fun save(config: ListConfig, onDone: () -> Unit) {
        if (_state.value.busy) return
        _state.value = ListForm(busy = true)
        viewModelScope.launch {
            val r = container.sports.save(config)
            _state.value = ListForm(error = (r as? Outcome.Err)?.message)
            if (r is Outcome.Ok) onDone()
        }
    }

    fun remove() {
        viewModelScope.launch { container.sports.remove() }
    }
}

private fun number(n: Int) = String.format(Locale.US, "%,d", n)

/** Donde el usuario pone su propia lista. CinePR no trae ninguna. */
@Composable
fun SportsListScreen(back: () -> Unit) {
    val container = LocalContainer.current
    val settings = LocalSettings.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val vm: SportsListViewModel = viewModel { SportsListViewModel(container) }
    val form by vm.state.collectAsStateWithLifecycle()
    val mine by container.sports.state.collectAsStateWithLifecycle()
    var byLink by rememberSaveable { mutableStateOf(true) }
    // La clave solo vive mientras se escribe: no se guarda en el estado de la pantalla.
    var m3u by remember { mutableStateOf("") }
    var server by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    val ready = if (byLink) m3u.isNotBlank() else server.isNotBlank() && user.isNotBlank() && pass.isNotBlank()

    fun save() {
        if (!ready) return
        vm.save(if (byLink) ListConfig(m3u = m3u.trim()) else ListConfig(server = server.trim(), user = user.trim(), pass = pass.trim())) {
            m3u = ""; server = ""; user = ""; pass = ""
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("Mi lista de canales", "My channel list"), back)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (mine.configured) Panel {
                val shown = mine.list.channels.filter { !it.network }
                Text(tr("${number(shown.size)} canales de deportes", "${number(shown.size)} sports channels"), style = Type.section, color = p.text)
                Text(tr("Tu lista trae ${number(mine.list.total)} canales y títulos. Todo lo que no es deporte se queda fuera.", "Your list has ${number(mine.list.total)} channels and titles. Everything that isn't sports is left out."), style = Type.body, color = p.muted)
                val counts = Sport.entries.mapNotNull { s -> shown.count { it.sport == s }.takeIf { it > 0 }?.let { "${s.label} ${number(it)}" } }
                if (counts.isNotEmpty()) Text(counts.joinToString("  ·  "), style = Type.small, color = p.text)
                if (mine.loading) ProgressLine(null)
                CineButton(tr("Quitar lista", "Remove list"), style = ButtonStyle.QUIET, onClick = vm::remove)
            }
            Panel {
                Text(if (mine.configured) tr("Cambiar por otra", "Replace it") else tr("Añade tu lista", "Add your list"), style = Type.section, color = p.text)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice(tr("Enlace M3U", "M3U link"), byLink) { byLink = true }
                    Choice(tr("Usuario y clave", "User and password"), !byLink) { byLink = false }
                }
                if (byLink) {
                    CineField(m3u, { m3u = it }, tr("Enlace de la lista", "List link"), uri = true, onSubmit = ::save)
                } else {
                    CineField(server, { server = it }, tr("Servidor, por ejemplo http://servidor:8080", "Server, e.g. http://server:8080"), uri = true, action = ImeAction.Next)
                    CineField(user, { user = it }, tr("Usuario", "User"), uri = true, action = ImeAction.Next)
                    CineField(pass, { pass = it }, tr("Clave", "Password"), secret = true, onSubmit = ::save)
                }
                CineButton(if (form.busy) tr("Leyendo la lista", "Reading the list") else tr("Guardar y sacar los deportes", "Save and pull the sports"), Modifier.fillMaxWidth(), enabled = ready && !form.busy, onClick = ::save)
                if (form.busy) {
                    ProgressLine(null)
                    Text(tr("Una lista grande puede tardar un par de minutos.", "A big list can take a couple of minutes."), style = Type.small, color = p.muted)
                }
                form.error?.let { Text(it, style = Type.body, color = p.accent) }
                Text(
                    tr(
                        "Se guarda cifrada en este equipo. Para no escribirla con el control, ponla en el móvil y pásala con Ajustes > Pasar a la TV. Usa solo listas a las que tengas derecho.",
                        "It's stored encrypted on this device. To avoid typing it with the remote, add it on your phone and send it with Settings > Send to TV. Only use lists you're entitled to.",
                    ),
                    style = Type.small, color = p.muted,
                )
            }
            Panel {
                Toggle(
                    tr("Ver el partido en pequeño", "Small live preview"),
                    tr("El destacado se ve sin sonido antes de abrirlo. Apágalo si los canales tardan en abrir. Si tu cuenta solo permite una conexión, no se usa.", "The featured game plays muted before you open it. Turn it off if channels are slow to open. It isn't used when your account allows a single connection."),
                    settings.sportsPreview,
                ) { on -> scope.launch { container.settings.update { it.copy(sportsPreview = on) } } }
            }
        }
    }
}

/** Todos los canales de deportes, con buscador. */
@Composable
fun ChannelsScreen(initial: Sport?, back: () -> Unit) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val p = LocalPalette.current
    val mine by container.sports.state.collectAsStateWithLifecycle()
    var sport by rememberSaveable { mutableStateOf(initial) }
    var query by rememberSaveable { mutableStateOf("") }
    val all = remember(mine.list) { mine.list.channels.filter { !it.network } }
    val shown = remember(all, sport, query) { all.filter { (sport == null || it.sport == sport) && (query.isBlank() || it.name.contains(query.trim(), ignoreCase = true)) } }
    LaunchedEffect(Unit) { container.sports.open() }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("Canales de deportes", "Sports channels"), back)
        CineField(query, { query = it }, tr("Buscar canal o equipo", "Search channel or team"), Modifier.padding(horizontal = 16.dp), action = ImeAction.Search)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Choice(tr("Todos", "All"), sport == null) { sport = null } }
            items(Sport.entries.filter { s -> all.any { it.sport == s } }) { s -> Choice(s.label, sport == s) { sport = s } }
        }
        if (shown.isEmpty()) {
            Notice(tr("Ningún canal", "No channels"), tr("Prueba con otra palabra u otro deporte.", "Try another word or sport."))
        } else {
            LazyVerticalGrid(
                GridCells.Adaptive(230.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            ) { items(shown, key = { it.url }) { c -> ChannelTile(c) { launchChannel(context, p, c) } } }
        }
    }
}
