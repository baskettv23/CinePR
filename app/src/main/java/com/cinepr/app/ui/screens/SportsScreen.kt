package com.cinepr.app.ui.screens

import android.content.Context
import android.text.format.DateFormat
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.cinepr.app.AppContainer
import com.cinepr.app.ui.ButtonStyle
import com.cinepr.app.ui.Choice
import com.cinepr.app.ui.CineButton
import com.cinepr.app.ui.IconButtonBox
import com.cinepr.app.ui.Loading
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.LocalSettings
import com.cinepr.app.ui.Notice
import com.cinepr.app.ui.ProgressLine
import com.cinepr.app.ui.Routes
import com.cinepr.app.ui.ScreenHeader
import com.cinepr.app.ui.TicketShape
import com.cinepr.app.ui.Type
import com.cinepr.app.ui.isWide
import com.cinepr.app.ui.launchChannel
import com.cinepr.app.ui.perforation
import com.cinepr.app.ui.press
import com.cinepr.app.ui.usingKeys
import com.cinepr.core.Lang
import com.cinepr.core.Outcome
import com.cinepr.core.outcome
import com.cinepr.core.tr
import com.cinepr.player.LivePreview
import com.cinepr.sources.sports.Channel
import com.cinepr.sources.sports.Game
import com.cinepr.sources.sports.GameState
import com.cinepr.sources.sports.League
import com.cinepr.sources.sports.Matcher
import com.cinepr.sources.sports.Pick
import com.cinepr.sources.sports.Side
import com.cinepr.sources.sports.Sport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** [games] es null hasta la primera respuesta. */
data class SportsState(val games: List<Game>? = null, val error: String? = null)

class SportsViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(SportsState())
    val state = _state.asStateFlow()

    /** Canales de la lista del usuario que pueden dar cada partido. */
    private val _picks = MutableStateFlow<Map<String, List<Pick>>>(emptyMap())
    val picks = _picks.asStateFlow()
    private var boards = emptyMap<League, List<Game>>()
    private var fullAt = 0L

    init {
        reloadList(force = false)
        viewModelScope.launch {
            val channels = container.sports.state.map { it.list.channels }.distinctUntilChanged()
            combine(_state, channels) { s, c -> s.games.orEmpty() to c }.collectLatest { (games, list) ->
                _picks.value = withContext(Dispatchers.Default) {
                    if (list.isEmpty()) emptyMap() else games.filter { it.state != GameState.FINAL }.associate { it.id to Matcher.find(it, list) }
                }
            }
        }
    }

    fun reloadList(force: Boolean) {
        viewModelScope.launch { container.sports.open(force) }
    }

    /** Mientras la pantalla se ve: todo cada cinco minutos y las ligas con partidos en juego cada medio. */
    suspend fun watch() {
        while (true) {
            refresh()
            delay(LIVE_MS)
        }
    }

    suspend fun refresh(force: Boolean = false) {
        val now = System.currentTimeMillis()
        val full = force || boards.isEmpty() || now - fullAt > FULL_MS
        val leagues = if (full) League.all else boards.filterValues { list -> list.any { it.state == GameState.LIVE || (it.state == GameState.UPCOMING && it.startsAt < now) } }.keys.toList()
        if (leagues.isEmpty()) return
        when (val r = outcome { container.scoreboard.load(leagues) }) {
            is Outcome.Ok -> {
                if (full) fullAt = now
                boards = boards + r.value
                _state.value = SportsState(League.all.flatMap { boards[it].orEmpty() })
            }
            // Con marcadores en pantalla, un fallo suelto no los quita.
            is Outcome.Err -> _state.update { it.copy(error = r.message) }
        }
    }

    private companion object {
        const val LIVE_MS = 30_000L
        const val FULL_MS = 300_000L
    }
}

/** Marcadores del día y, si el usuario puso su lista, los canales para verlos. */
@Composable
fun SportsScreen(go: (String) -> Unit, back: () -> Unit) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val p = LocalPalette.current
    val settings = LocalSettings.current
    val owner = LocalLifecycleOwner.current
    val vm: SportsViewModel = viewModel { SportsViewModel(container) }
    val state by vm.state.collectAsStateWithLifecycle()
    val picks by vm.picks.collectAsStateWithLifecycle()
    val mine by container.sports.state.collectAsStateWithLifecycle()
    var sport by rememberSaveable { mutableStateOf<Sport?>(null) }
    var open by remember { mutableStateOf<Game?>(null) }
    var heroId by rememberSaveable { mutableStateOf<String?>(null) }
    val preview = remember { LivePreview(context) }
    val side = 16.dp

    LaunchedEffect(Unit) { owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.watch() } }

    fun watch(channel: Channel, others: List<Channel>) {
        preview.stop()
        open = null
        launchChannel(context, p, channel, others)
    }

    val channels = remember(mine.list) { mine.list.channels.filter { !it.network } }
    val games = state.games
    val shown = games.orEmpty().filter { sport == null || it.league.sport == sport }
    val live = shown.filter { it.state == GameState.LIVE }.sortedByDescending { picks[it.id]?.firstOrNull()?.sure == true }
    val soon = shown.filter { it.state == GameState.UPCOMING }.sortedBy { it.startsAt }
    val done = shown.filter { it.state == GameState.FINAL }.sortedByDescending { it.startsAt }
    // El destacado no cambia de un refresco a otro mientras siga en juego.
    val hero = live.firstOrNull { it.id == heroId && it.away != null }
        ?: live.firstOrNull { it.away != null } ?: soon.firstOrNull { it.away != null }
    LaunchedEffect(hero?.id) { heroId = hero?.id }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("Deportes", "Sports"), back) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButtonBox(Icons.Filled.Refresh, tr("Actualizar deportes", "Refresh sports")) {
                    vm.viewModelScope.launch { vm.refresh(force = true) }
                    vm.reloadList(force = true)
                }
                CineButton(if (isWide()) tr("Mi lista de canales", "My channel list") else tr("Canales", "Channels"), style = ButtonStyle.QUIET) { go(Routes.SPORTS_LIST) }
            }
        }
        LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Un solo elemento que siempre está: si el destacado se insertara después, la lista se quedaría por debajo de él.
            item(key = "arriba") {
                Column(Modifier.fillMaxWidth().heightIn(min = 1.dp).padding(horizontal = side), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (mine.loading) {
                        Text(tr("Leyendo tu lista y quedándome solo con los deportes", "Reading your list and keeping only sports"), style = Type.small, color = p.muted)
                        ProgressLine(null)
                    }
                    mine.error?.let { e -> Text(tr("Tu lista no se pudo actualizar: ", "Your list couldn't be updated: ") + e, style = Type.small, color = p.text) }
                    if (hero != null) Hero(hero, picks[hero.id].orEmpty(), preview.takeIf { settings.sportsPreview && mine.list.connections != 1 }, Modifier, onWatch = ::watch) { open = hero }
                    if (games == null && state.error == null) Loading()
                }
            }
            item(key = "deportes") {
                val present = Sport.entries.filter { s -> games.orEmpty().any { it.league.sport == s } || channels.any { it.sport == s } }
                LazyRow(contentPadding = PaddingValues(horizontal = side, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Choice(count(tr("Todos", "All"), games.orEmpty().size), sport == null) { sport = null } }
                    items(present) { s -> Choice(count(s.label, games.orEmpty().count { it.league.sport == s }), sport == s) { sport = s } }
                }
            }
            when {
                games == null && state.error != null -> item(key = "fallo") {
                    Notice(tr("No hay marcadores ahora", "No scores right now"), state.error.orEmpty(), action = tr("Reintentar", "Retry"), onAction = { vm.viewModelScope.launch { vm.refresh(force = true) } })
                }
                games == null -> Unit
                shown.isEmpty() -> item(key = "nada") { Text(tr("Hoy no hay partidos aquí.", "No games here today."), style = Type.body, color = p.muted, modifier = Modifier.padding(horizontal = side)) }
            }
            gameRow("live", tr("En vivo ahora", "Live now"), live, picks) { open = it }
            gameRow("soon", tr("Próximos", "Coming up"), soon, picks) { open = it }
            gameRow("done", tr("Resultados", "Results"), done, picks) { open = it }
            if (!mine.configured) item(key = "sin-lista") {
                Notice(
                    tr("Ponle tus canales", "Add your channels"),
                    tr("Añade tu lista M3U o tu cuenta de canales. CinePR se queda solo con los deportes: las películas y series no aparecen.", "Add your M3U list or channel account. CinePR keeps only the sports: movies and shows don't appear."),
                    action = tr("Añadir mi lista", "Add my list"), onAction = { go(Routes.SPORTS_LIST) },
                )
            }
            val groups = Sport.entries.filter { sport == null || it == sport }.map { s -> s to channels.filter { it.sport == s } }.filter { it.second.isNotEmpty() }
            groups.forEach { (s, list) ->
                item(key = "canales-${s.name}") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        RowTitle(tr("Canales: ", "Channels: ") + s.label, list.size)
                        LazyRow(contentPadding = PaddingValues(horizontal = side, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(list.take(ROW), key = { it.url }) { c -> ChannelTile(c, Modifier.width(230.dp)) { watch(c, emptyList()) } }
                            if (list.size > ROW) item(key = "todos") { CineButton(tr("Ver los ${list.size}", "See all ${list.size}"), Modifier.height(64.dp), style = ButtonStyle.PAPER) { go(Routes.channels(s)) } }
                        }
                    }
                }
            }
            if (channels.isNotEmpty()) item(key = "buscar") {
                CineButton(tr("Buscar en mis canales", "Search my channels"), Modifier.padding(horizontal = side), style = ButtonStyle.QUIET) { go(Routes.channels(sport)) }
            }
            item(key = "fuente") {
                Text(tr("Marcadores: servicio público de ESPN, no oficial para otras apps. Pueden tardar o faltar.", "Scores: ESPN's public feed, not official for other apps. They may lag or be missing."), style = Type.small, color = p.muted, modifier = Modifier.padding(horizontal = side))
            }
        }
    }

    open?.let { g ->
        GameDialog(
            g, picks[g.id].orEmpty(), channels.filter { it.sport == g.league.sport || it.sport == Sport.GENERAL }.sortedBy { it.sport == Sport.GENERAL }, mine.configured,
            onWatch = ::watch, onList = { open = null; go(Routes.SPORTS_LIST) }, onClose = { open = null },
        )
    }
}

private const val ROW = 20

private fun count(name: String, n: Int) = if (n > 0) "$name  $n" else name

@Composable
private fun RowTitle(text: String, n: Int) {
    val p = LocalPalette.current
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = Type.section, color = p.text)
        Text("$n", style = Type.strong, color = p.muted)
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.gameRow(key: String, title: String, games: List<Game>, picks: Map<String, List<Pick>>, onOpen: (Game) -> Unit) {
    if (games.isEmpty()) return
    item(key = key) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            RowTitle(title, games.size)
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(games, key = { it.id }) { g -> GameTicket(g, picks[g.id]?.firstOrNull()?.takeIf { it.sure }) { onOpen(g) } }
            }
        }
    }
}

// ---------- Textos ----------

/** En el fútbol se nombra primero al de casa; en las ligas de Estados Unidos, al visitante. */
private fun Game.sides(): Pair<Side, Side>? {
    val h = home ?: return null
    val a = away ?: return null
    return if (league.sport == Sport.SOCCER) h to a else a to h
}

private fun Game.label(): String = sides()?.let { (a, b) -> if (state == GameState.UPCOMING) "${a.short} - ${b.short}" else "${a.short} ${a.score} - ${b.score} ${b.short}" } ?: title

private val period = Regex("""^(.+) - (\d)(?:st|nd|rd|th)$""")
private val inning = Regex("""^(Top|Mid|Bot|End) (\d+)(?:st|nd|rd|th)$""")

/** «3:55 - 4th» pasa a «4º 3:55». Lo que no se reconoce se deja como viene. */
internal fun clockText(s: String): String {
    if (Lang.isEnglish) return s
    period.matchEntire(s)?.let { return "${it.groupValues[2]}º ${it.groupValues[1].replace("End of", "fin")}" }
    inning.matchEntire(s)?.let { m ->
        val half = mapOf("Top" to "Alta", "Mid" to "Mitad", "Bot" to "Baja", "End" to "Fin")[m.groupValues[1]]
        return "$half ${m.groupValues[2]}ª"
    }
    return when (s) {
        "Halftime", "HT" -> "Medio tiempo"
        "FT", "Final" -> "Final"
        "Postponed" -> "Aplazado"
        "Canceled" -> "Cancelado"
        "Delayed" -> "Retrasado"
        else -> s
    }
}

private fun whenText(context: Context, at: Long): String {
    if (at == 0L) return tr("Por confirmar", "To be confirmed")
    fun day(ms: Long) = Calendar.getInstance().apply { timeInMillis = ms }.let { it.get(Calendar.YEAR) * 400 + it.get(Calendar.DAY_OF_YEAR) }
    val now = System.currentTimeMillis()
    val name = when (day(at)) {
        day(now) -> tr("Hoy", "Today")
        day(now + 86_400_000) -> tr("Mañana", "Tomorrow")
        else -> SimpleDateFormat("EEE d MMM", Locale.forLanguageTag(Lang.tag)).format(Date(at))
    }
    return "$name ${DateFormat.getTimeFormat(context).format(Date(at))}"
}

@Composable
private fun Game.status(): String = when (state) {
    GameState.LIVE -> tr("En vivo", "Live") + clockText(clock).let { if (it.isBlank()) "" else "  $it" }
    GameState.UPCOMING -> whenText(LocalContext.current, startsAt)
    GameState.FINAL -> clockText(clock).ifBlank { "Final" }
}

// ---------- Piezas ----------

@Composable
private fun StatusTag(game: Game) {
    val p = LocalPalette.current
    val live = game.state == GameState.LIVE
    Text(
        game.status(), style = Type.small.copy(fontWeight = Type.section.fontWeight),
        color = if (live) Color.White else p.ink, maxLines = 1,
        modifier = Modifier.background(if (live) LiveRed else p.ink.copy(alpha = 0.12f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

private val LiveRed = Color(0xFFC4161C)

/** Partido como boleto: el marcador arriba y, en el talón, la liga y dónde se ve. */
@Composable
private fun GameTicket(game: Game, pick: Pick?, onClick: () -> Unit) {
    val p = LocalPalette.current
    val cut = 0.74f
    val shape = remember { TicketShape(cut, notch = 7.dp, corner = 10.dp) }
    val label = game.label()
    Column(
        Modifier.width(272.dp).height(168.dp)
            .press(shape, onClick = onClick)
            .semantics { contentDescription = label }
            .background(p.paper)
            .perforation(cut, p.ink.copy(alpha = 0.35f)),
    ) {
        Column(
            Modifier.fillMaxWidth().weight(cut).padding(horizontal = 14.dp, vertical = 8.dp).clearAndSetSemantics { },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween,
        ) {
            StatusTag(game)
            val s = game.sides()
            if (s == null) {
                Text(game.title, style = Type.section, color = p.ink, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 8.dp))
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TeamMark(s.first, p.ink, 46)
                    if (game.state == GameState.UPCOMING) {
                        Text("vs", style = Type.section, color = p.ink.copy(alpha = 0.7f))
                    } else {
                        Text("${s.first.score} - ${s.second.score}", style = Type.title, color = p.ink, maxLines = 1)
                    }
                    TeamMark(s.second, p.ink, 46)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().weight(1 - cut).padding(horizontal = 16.dp).clearAndSetSemantics { },
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(game.league.name, style = Type.small.copy(fontWeight = Type.section.fontWeight), color = p.ink, maxLines = 1)
            val where = pick?.channel?.name ?: game.broadcasts.firstOrNull().orEmpty()
            Text(where, style = Type.small, color = p.ink.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.weight(1f).padding(start = 12.dp))
        }
    }
}

@Composable
private fun RowScope.TeamMark(side: Side, color: Color, size: Int) {
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (side.logo != null) AsyncImage(side.logo, null, Modifier.size(size.dp), contentScale = ContentScale.Fit)
        Text(side.short, style = Type.small.copy(fontWeight = Type.section.fontWeight), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** El partido destacado, con los colores de los equipos y el canal en pequeño al lado. */
@Composable
private fun Hero(game: Game, picks: List<Pick>, preview: LivePreview?, modifier: Modifier, onWatch: (Channel, List<Channel>) -> Unit, onOpen: () -> Unit) {
    val s = game.sides() ?: return
    val wide = isWide()
    val best = picks.firstOrNull()?.takeIf { it.sure && game.state == GameState.LIVE }?.channel
    val shape = RoundedCornerShape(14.dp)
    fun shade(side: Side) = lerp(side.color?.let { Color(it) } ?: Color(0xFF3A4A55), Color.Black, 0.5f)
    val colors = Brush.horizontalGradient(listOf(shade(s.first), Color(0xFF0B0F12), shade(s.second)))
    val board: @Composable (Modifier) -> Unit = { m ->
        Column(m.padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(game.league.name, style = Type.section, color = Color.White)
                Text(
                    game.status(), style = Type.small.copy(fontWeight = Type.section.fontWeight), color = Color.White,
                    modifier = Modifier.background(if (game.state == GameState.LIVE) LiveRed else Color.White.copy(alpha = 0.18f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            val label = game.label()
            Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = label }, verticalAlignment = Alignment.CenterVertically) {
                TeamMark(s.first, Color.White, 64)
                Text(if (game.state == GameState.UPCOMING) "vs" else "${s.first.score} - ${s.second.score}", style = Type.marquee, color = Color.White, maxLines = 1)
                TeamMark(s.second, Color.White, 64)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (best != null) {
                    CineButton(tr("Ver en vivo", "Watch live"), icon = Icons.Filled.PlayArrow) { onWatch(best, picks.drop(1).filter { it.sure }.map { it.channel }) }
                    Text(best.name, style = Type.small, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else {
                    CineButton(tr("Dónde verlo", "Where to watch"), onClick = onOpen)
                    Text(game.broadcasts.take(2).joinToString(", "), style = Type.small, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    if (wide) {
        Row(modifier.fillMaxWidth().height(228.dp).clip(shape).background(colors), verticalAlignment = Alignment.CenterVertically) {
            board(Modifier.weight(1f).fillMaxHeight())
            if (best != null && preview != null) Preview(best, preview, Modifier.padding(14.dp).fillMaxHeight().aspectRatio(16f / 9f, matchHeightConstraintsFirst = true).clip(RoundedCornerShape(10.dp)))
        }
    } else {
        Column(modifier.fillMaxWidth().clip(shape).background(colors)) {
            if (best != null && preview != null) Preview(best, preview, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            board(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Preview(channel: Channel, view: LivePreview, modifier: Modifier) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(channel.url) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                // Quien solo pasa por aquí no llega a gastar una conexión.
                delay(1_200)
                view.play(channel.url, channel.headers)
                awaitCancellation()
            } finally {
                view.stop()
            }
        }
    }
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        Text(channel.name, style = Type.small, color = Color.White.copy(alpha = 0.7f), textAlign = TextAlign.Center, modifier = Modifier.padding(12.dp))
        AndroidView({ (view.parent as? ViewGroup)?.removeView(view); view }, Modifier.fillMaxSize())
    }
}

@Composable
internal fun ChannelTile(channel: Channel, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        modifier.height(64.dp).press(RoundedCornerShape(10.dp), onClick = onClick).background(p.roomRaised).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        var broken by remember(channel.logo) { mutableStateOf(channel.logo == null) }
        Box(Modifier.size(40.dp).background(if (broken) p.quiet else Color.White.copy(alpha = 0.92f), CircleShape), contentAlignment = Alignment.Center) {
            if (broken) Text(channel.name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "", style = Type.section, color = p.text)
            else AsyncImage(channel.logo, null, Modifier.size(28.dp), contentScale = ContentScale.Fit, onError = { broken = true })
        }
        Text(channel.name, style = Type.strong, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

/** Dónde ver un partido: los canales de la lista que parecen darlo o, si no hay, los de ese deporte. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun GameDialog(
    game: Game, picks: List<Pick>, sameSport: List<Channel>, configured: Boolean,
    onWatch: (Channel, List<Channel>) -> Unit, onList: () -> Unit, onClose: () -> Unit,
) {
    val p = LocalPalette.current
    val first = remember { FocusRequester() }
    val over = game.state == GameState.FINAL
    val options = if (over) emptyList() else picks.map { it.channel }.ifEmpty { sameSport.take(40) }
    var marked by remember { mutableStateOf(false) }
    val start = Modifier.focusRequester(first).onFocusChanged { if (it.isFocused) marked = true }
    val keys = usingKeys()
    val grab: @Composable () -> Unit = {
        // La ventana nueva arranca en modo táctil, donde un botón no admite el foco, y tarda un poco en estar lista.
        val input = LocalInputModeManager.current
        LaunchedEffect(Unit) {
            repeat(12) {
                if (!keys || marked) return@LaunchedEffect
                delay(120)
                input.requestInputMode(InputMode.Keyboard)
                runCatching { first.requestFocus() }
            }
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = p.roomRaised,
        title = { Text(game.label(), style = Type.section, color = p.text) },
        text = {
            grab()
            LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(4.dp)) {
                item {
                    val where = game.broadcasts.take(4).joinToString(", ")
                    val lines = listOfNotNull(
                        "${game.league.name}  ${game.status()}",
                        if (where.isEmpty() || over) null else tr("Lo transmite: ", "On: ") + where,
                        when {
                            over -> null
                            !configured -> tr("Añade tu lista de canales para verlo desde aquí.", "Add your channel list to watch it here.")
                            picks.isEmpty() && options.isNotEmpty() -> tr("No encontré ese canal en tu lista. Estos son de deportes:", "I couldn't find that channel in your list. These are sports ones:")
                            picks.isEmpty() -> tr("No encontré ese canal en tu lista.", "I couldn't find that channel in your list.")
                            else -> tr("En tu lista, del más probable al menos:", "In your list, most likely first:")
                        },
                    )
                    Text(lines.joinToString("\n"), style = Type.body, color = p.text)
                }
                items(options.size) { i ->
                    val c = options[i]
                    CineButton(
                        c.name, Modifier.fillMaxWidth().then(if (i == 0) start else Modifier), Icons.Filled.PlayArrow,
                        if (i == 0 && picks.isNotEmpty()) ButtonStyle.MAIN else ButtonStyle.QUIET,
                    ) { onWatch(c, picks.filter { it.sure }.map { it.channel }) }
                }
                if (!configured && !over) item { CineButton(tr("Añadir mi lista", "Add my list"), start, onClick = onList) }
            }
        },
        confirmButton = { CineButton(tr("Cerrar", "Close"), style = ButtonStyle.QUIET, onClick = onClose) },
    )
}
