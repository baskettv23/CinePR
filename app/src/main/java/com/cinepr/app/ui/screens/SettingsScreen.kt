package com.cinepr.app.ui.screens

import androidx.compose.material3.AlertDialog
import com.cinepr.core.SubtitleLook
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import com.cinepr.app.BuildConfig
import com.cinepr.app.ui.ButtonStyle
import com.cinepr.app.ui.Choice
import com.cinepr.app.ui.CineButton
import com.cinepr.app.ui.CineField
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.LocalSettings
import com.cinepr.app.ui.Palette
import com.cinepr.app.ui.Palettes
import com.cinepr.app.ui.Panel
import com.cinepr.app.ui.ProgressLine
import com.cinepr.app.ui.Routes
import com.cinepr.app.ui.ScreenHeader
import com.cinepr.app.ui.TicketShape
import com.cinepr.app.ui.PuertoRicoFlag
import com.cinepr.app.ui.Scene
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import com.cinepr.app.ui.Signature
import com.cinepr.app.ui.Type
import com.cinepr.app.ui.isWide
import com.cinepr.app.ui.perforation
import com.cinepr.app.ui.press
import com.cinepr.core.AppSettings
import com.cinepr.core.Format
import com.cinepr.core.Outcome
import com.cinepr.core.tr
import com.cinepr.debrid.DebridAccount
import com.cinepr.debrid.DebridManager
import com.cinepr.debrid.DebridService
import com.cinepr.debrid.RdDeviceCode
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private enum class Section(val id: String) {
    LOOK("look"), DEBRID("debrid"), SOURCES("sources"), PLAYBACK("playback"), KEYS("keys"), TRANSFER("transfer"), CACHE("cache"), ABOUT("about");

    val label: String
        get() = when (this) {
            LOOK -> tr("Aspecto", "Look")
            DEBRID -> "Debrid"
            SOURCES -> tr("Fuentes", "Sources")
            PLAYBACK -> tr("Reproducción", "Playback")
            KEYS -> tr("Claves", "Keys")
            TRANSFER -> tr("Pasar a la TV", "Move to TV")
            CACHE -> tr("Caché", "Cache")
            ABOUT -> tr("Acerca de", "About")
        }
}

@Composable
fun SettingsScreen(initial: String?, go: (String) -> Unit, back: () -> Unit, update: @Composable () -> Unit) {
    var section by rememberSaveable { mutableStateOf(Section.entries.firstOrNull { it.id == initial } ?: Section.LOOK) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("Ajustes", "Settings"), back, update)
        if (isWide()) {
            // En tablet y TV las secciones quedan fijas a la izquierda.
            Row(Modifier.fillMaxSize().padding(start = 24.dp, end = 8.dp)) {
                Column(Modifier.width(230.dp).verticalScroll(rememberScrollState()).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Section.entries.forEach { s -> Choice(s.label, section == s, Modifier.fillMaxWidth()) { section = s } }
                }
                Box(Modifier.weight(1f)) { SectionContent(section, go) }
            }
        } else {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Section.entries) { s -> Choice(s.label, section == s) { section = s } }
            }
            SectionContent(section, go)
        }
    }
}

@Composable
private fun SectionContent(section: Section, go: (String) -> Unit) {
    if (section == Section.SOURCES) return SourcesList(go)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).widthIn(max = 720.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when (section) {
            Section.LOOK -> Look()
            Section.DEBRID -> Debrid()
            Section.PLAYBACK -> Playback()
            Section.KEYS -> Keys()
            Section.TRANSFER -> Transfer(go)
            Section.CACHE -> CacheOptions()
            Section.ABOUT -> About()
            Section.SOURCES -> Unit
        }
    }
}

@Composable
private fun rememberUpdate(): ((AppSettings) -> AppSettings) -> Unit {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    return { change -> scope.launch { container.settings.update(change) } }
}

// ---------- Pasar a otro equipo ----------

@Composable
private fun Transfer(go: (String) -> Unit) {
    val p = LocalPalette.current
    Panel {
        Text(tr("Lleva tus claves, fuentes y lista a otro equipo", "Take your keys, sources and list to another device"), style = Type.section, color = p.text)
        Text(
            tr(
                "1. En la TV, abre esta misma pantalla y pulsa «Recibir aquí».\n2. Con este móvil, apunta la cámara al código QR.\n3. Toca «Abrir CinePR» y confirma.",
                "1. On the TV, open this same screen and press “Receive here”.\n2. Point this phone's camera at the QR code.\n3. Tap “Open CinePR” and confirm.",
            ),
            style = Type.body, color = p.text,
        )
        CineButton(tr("Recibir aquí", "Receive here")) { go(Routes.RECEIVE) }
    }
}

// ---------- Aspecto ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Look() {
    val settings = LocalSettings.current
    val update = rememberUpdate()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Palettes.all.forEach { t -> ThemeTicket(t, settings.theme == t.id) { update { it.copy(theme = t.id) } } }
    }
    Panel {
        Toggle(
            tr("Animaciones", "Animations"),
            tr("Giro de la rueda, profundidad y transiciones. Apágalas si la TV va lenta.", "Wheel spin, depth and transitions. Turn them off if your TV feels slow."),
            settings.animations,
        ) { on -> update { it.copy(animations = on) } }
        if (settings.animations) Toggle(
            tr("Entrada animada", "Animated intro"),
            tr("El video de cine al abrir. Cualquier botón lo salta.", "The cinematic opening. Any button skips it."),
            settings.intro,
        ) { on -> update { it.copy(intro = on) } }
        if (settings.animations && settings.intro) Toggle(
            tr("Sonido de la entrada", "Intro sound"),
            tr("La música de orquesta del video.", "The video's orchestral music."),
            settings.introSound,
        ) { on -> update { it.copy(introSound = on) } }
        if (settings.animations && settings.intro) Toggle(
            tr("Entradas de temporada", "Holiday intros"),
            tr("Una distinta en Navidad, Año Nuevo, Reyes y Halloween.", "A different one for Christmas, New Year, Three Kings Day and Halloween."),
            settings.seasonalIntro,
        ) { on -> update { it.copy(seasonalIntro = on) } }
        Toggle(
            tr("Función de cine", "Movie theater mode"),
            tr("El telón se abre antes de cada película. Cualquier botón lo salta.", "The curtain opens before each movie. Any button skips it."),
            settings.cinemaMode,
        ) { on -> update { it.copy(cinemaMode = on) } }
        Toggle(
            tr("Pausa de cine", "Movie pause screen"),
            tr("Al dejarla en pausa: póster, reparto y a qué hora termina.", "While paused: poster, cast and when it will end."),
            settings.pauseCard,
        ) { on -> update { it.copy(pauseCard = on) } }
        Toggle(
            tr("Fichas con vida", "Living title pages"),
            tr("Colores del póster e imagen en movimiento. Apágalas si la TV va lenta.", "Poster colors and moving artwork. Turn them off if your TV feels slow."),
            settings.livingDetails,
        ) { on -> update { it.copy(livingDetails = on) } }
        Toggle(
            tr("Protector de pantalla", "Screensaver"),
            tr("Escenas y la hora tras 3 minutos sin tocar nada.", "Scenes and the time after 3 idle minutes."),
            settings.screensaver,
        ) { on -> update { it.copy(screensaver = on) } }
        Toggle(
            tr("Fondo con imágenes", "Image background"),
            tr("Cambian cada 8 segundos. Son de tendencias o, con el tema Puerto Rico, de la isla.", "They change every 8 seconds: trending titles or, with the Puerto Rico theme, the island."),
            settings.posterBackground,
        ) { on -> update { it.copy(posterBackground = on) } }
        Toggle(
            tr("Pósters con género y nota", "Posters with genre and rating"),
            tr("Los de BetterPosters. Si tardan en cargar, apágalos y verás los de TMDb.", "From BetterPosters. If they load slowly, turn this off to use TMDb's."),
            settings.richPosters,
        ) { on -> update { it.copy(richPosters = on) } }
    }
}

/** Cada tema se enseña con sus propios colores, en un boleto en miniatura. */
@Composable
private fun ThemeTicket(t: Palette, selected: Boolean, onClick: () -> Unit) {
    val shape = remember { TicketShape(0.66f, notch = 8.dp) }
    Column(
        Modifier.width(152.dp).height(190.dp)
            .press(shape, onClick = onClick)
            .semantics { contentDescription = t.name + if (selected) tr(", elegido", ", selected") else "" }
            .background(t.paper)
            .border(1.dp, LocalPalette.current.muted.copy(alpha = 0.5f), shape)
            .perforation(0.66f, t.ink.copy(alpha = 0.5f), 18.dp),
    ) {
        Box(Modifier.fillMaxWidth().weight(0.66f).background(t.room), contentAlignment = Alignment.Center) {
            if (t.scenes) Image(painterResource(Scene.SAN_JUAN.image(true)), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Row(horizontalArrangement = Arrangement.spacedBy((-10).dp)) {
                t.reel.take(4).forEach { Box(Modifier.size(36.dp).background(it, CircleShape)) }
            }
        }
        Row(
            Modifier.fillMaxWidth().weight(0.34f).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(t.name, style = Type.strong, color = t.ink)
            if (selected) Icon(Icons.Filled.Check, null, tint = t.ink, modifier = Modifier.size(22.dp))
        }
    }
}

// ---------- Debrid ----------

@Composable
private fun LocalTorrentsPanel(on: Boolean, onAsk: () -> Unit, onOff: () -> Unit) {
    Panel {
        Toggle(
            tr("Torrents sin servicio", "Torrents without a service"),
            tr("Los descarga este equipo mientras los ves. Se usa si no tienes ningún servicio conectado o si lo eliges en «Usar primero».", "This device downloads them as you watch. Used when no service is connected or when you pick it under “Use first”."),
            on,
        ) { if (it) onAsk() else onOff() }
    }
}

@Composable
private fun LocalTorrentsWarning(onClose: () -> Unit, onAccept: () -> Unit) {
    val p = LocalPalette.current
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = p.roomRaised,
        title = { Text(tr("Antes de activarlo", "Before you turn it on"), style = Type.section, color = p.text) },
        text = {
            Text(
                tr(
                    "Tu IP será visible para quienes comparten el mismo torrent, y tú también compartirás mientras lo ves. Úsalo solo con contenido que tengas derecho a descargar.\n\nOcupa espacio en este equipo mientras lo ves y gasta datos si no estás en Wi-Fi.",
                    "Your IP will be visible to everyone sharing the same torrent, and you'll share it too while you watch. Only use it with content you have the right to download.\n\nIt takes up space on this device while you watch and uses mobile data if you're not on Wi-Fi.",
                ),
                style = Type.body, color = p.text,
            )
        },
        confirmButton = { CineButton(tr("Activar", "Turn on")) { onClose(); onAccept() } },
        dismissButton = { CineButton(tr("Cancelar", "Cancel"), style = ButtonStyle.QUIET, onClick = onClose) },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Debrid() {
    val container = LocalContainer.current
    val settings = LocalSettings.current
    val update = rememberUpdate()
    var changes by remember { mutableStateOf(0) }
    DebridCard(
        container.debrid.realDebrid,
        tr("Token de real-debrid.com/apitoken", "Token from real-debrid.com/apitoken"),
        withCode = true,
    ) { changes++ }
    DebridCard(
        container.debrid.torBox,
        tr("API key de torbox.app, en Settings", "API key from torbox.app, under Settings"),
        withCode = false,
    ) { changes++ }
    // Qué quedará en "usar primero" si se acepta el aviso.
    var asking by remember { mutableStateOf<String?>(null) }
    LocalTorrentsPanel(settings.localTorrents, onAsk = { asking = settings.preferredDebrid }) {
        update { it.copy(localTorrents = false, preferredDebrid = if (it.preferredDebrid == DebridManager.LOCAL) container.debrid.realDebrid.id else it.preferredDebrid) }
    }
    asking?.let { choice ->
        LocalTorrentsWarning(onClose = { asking = null }) { update { it.copy(localTorrents = true, preferredDebrid = choice) } }
    }
    val connected = remember(changes) { container.debrid.configured() }
    if (connected.isNotEmpty()) Panel {
        Text(tr("Usar primero", "Use first"), style = Type.section, color = LocalPalette.current.text)
        val own = container.directTorrents(settings)
        val first = container.debrid.active(settings.preferredDebrid)?.id
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            connected.forEach { s ->
                Choice(s.name, !own && first == s.id) { update { it.copy(preferredDebrid = s.id) } }
            }
            Choice(tr("Torrents directos", "Direct torrents"), own) {
                if (settings.localTorrents) update { it.copy(preferredDebrid = DebridManager.LOCAL) } else asking = DebridManager.LOCAL
            }
        }
    }
}

@Composable
private fun DebridCard(service: DebridService, hint: String, withCode: Boolean, onChange: () -> Unit) {
    val container = LocalContainer.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var connected by remember { mutableStateOf(service.isConfigured()) }
    var account by remember { mutableStateOf<DebridAccount?>(null) }
    var token by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf<RdDeviceCode?>(null) }
    var codeJob by remember { mutableStateOf<Job?>(null) }

    fun show(result: Outcome<DebridAccount>) {
        busy = false
        code = null
        when (result) {
            is Outcome.Ok -> { account = result.value; error = null; token = "" }
            is Outcome.Err -> error = result.message
        }
        connected = service.isConfigured()
        onChange()
    }

    LaunchedEffect(Unit) {
        if (connected) {
            busy = true
            show(service.account())
        }
    }

    Panel {
        Text(service.name, style = Type.title, color = p.text)
        val a = account
        val waiting = code
        when {
            connected -> {
                if (a != null) {
                    Text(a.name, style = Type.strong, color = p.text)
                    Text(tr("Plan ${a.plan}", "${a.plan} plan") + (a.expires?.let { tr(", hasta $it", ", until $it") } ?: ""), style = Type.body, color = p.muted)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CineButton(tr("Comprobar", "Check"), style = ButtonStyle.PAPER, enabled = !busy) { busy = true; scope.launch { show(service.account()) } }
                    CineButton(tr("Desconectar", "Disconnect"), style = ButtonStyle.QUIET) {
                        service.disconnect(); connected = false; account = null; error = null; onChange()
                    }
                }
            }
            waiting != null -> {
                Text(tr("Entra en ${waiting.verificationUrl} y escribe este código:", "Go to ${waiting.verificationUrl} and enter this code:"), style = Type.body, color = p.text)
                Text(waiting.userCode, style = Type.marquee, color = p.accent)
                CineButton(tr("Cancelar", "Cancel"), style = ButtonStyle.QUIET) { codeJob?.cancel(); code = null; busy = false }
            }
            else -> {
                if (withCode) {
                    CineButton(tr("Conectar con un código", "Connect with a code"), enabled = !busy) {
                        busy = true
                        error = null
                        codeJob = scope.launch {
                            when (val r = container.debrid.realDebrid.startDeviceLogin()) {
                                is Outcome.Ok -> { code = r.value; show(container.debrid.realDebrid.finishDeviceLogin(r.value)) }
                                is Outcome.Err -> show(r)
                            }
                        }
                    }
                }
                CineField(token, { token = it }, hint, secret = true)
                CineButton(tr("Guardar y validar", "Save and validate"), style = if (withCode) ButtonStyle.PAPER else ButtonStyle.MAIN, enabled = token.isNotBlank() && !busy) {
                    busy = true
                    scope.launch { show(service.connect(token)) }
                }
            }
        }
        if (busy) ProgressLine(null)
        error?.let { Text(it, style = Type.body, color = p.accent) }
    }
}

// ---------- Idioma y calidad ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Options(title: String, note: String?, values: List<Pair<T, String>>, current: T, onPick: (T) -> Unit) {
    val p = LocalPalette.current
    Panel {
        Text(title, style = Type.section, color = p.text)
        if (note != null) Text(note, style = Type.small, color = p.muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            values.forEach { (v, name) -> Choice(name, current == v) { onPick(v) } }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Look(names: List<String>, current: Int, onPick: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        names.forEachIndexed { i, name -> Choice(name, current == i) { onPick(i) } }
    }
}

@Composable
private fun Playback() {
    val p = LocalPalette.current
    val s = LocalSettings.current
    val update = rememberUpdate()
    Options(
        tr("Idioma", "Language"), tr("Cambia la app, las fichas y las pistas de audio preferidas.", "Changes the app, title details and preferred audio tracks."),
        listOf("es-MX" to "Español latino", "es-ES" to "Español de España", "en-US" to "English"), s.language,
    ) { v -> update { it.copy(language = v) } }
    Panel {
        Toggle(
            tr("Siguiente episodio automático", "Play the next episode"),
            tr("Al terminar uno, busca el siguiente y lo pone.", "When one ends, it finds and plays the next."), s.autoNext,
        ) { on -> update { it.copy(autoNext = on) } }
        Toggle(
            tr("Cambiar de enlace si falla", "Switch links on failure"),
            tr("Prueba otros resultados hasta dar con uno que funcione.", "Tries other results until one works."), s.autoFallback,
        ) { on -> update { it.copy(autoFallback = on) } }
        Toggle(
            tr("Subtítulos automáticos", "Automatic subtitles"),
            tr("En tu idioma, cuando el audio esté en otro. Vienen de OpenSubtitles y de tus addons.", "In your language, when the audio isn't. From OpenSubtitles and your addons."), s.autoSubtitles,
        ) { on -> update { it.copy(autoSubtitles = on) } }
    }
    Panel {
        Text(tr("Aspecto de los subtítulos", "Subtitle look"), style = Type.section, color = p.text)
        val color = SubtitleLook.colors.getOrElse(s.subtitleColor) { SubtitleLook.colors[0] }.first
        val box = SubtitleLook.backgrounds.getOrElse(s.subtitleBox) { SubtitleLook.backgrounds[0] }.first
        val size = SubtitleLook.sizes.getOrElse(s.subtitleSize) { SubtitleLook.sizes[1] }.first
        Box(Modifier.fillMaxWidth().background(Color(0xFF3D4F5C), RoundedCornerShape(8.dp)).padding(16.dp), contentAlignment = Alignment.Center) {
            Text(
                tr("Así se verán", "This is how they look"), color = Color(color), fontSize = (18 * size).sp, lineHeight = (24 * size).sp,
                modifier = Modifier.background(Color(box)).padding(horizontal = 6.dp),
                style = Type.strong.copy(shadow = Shadow(Color.Black, blurRadius = 6f)),
            )
        }
        Look(SubtitleLook.sizes.map { it.second }, s.subtitleSize) { v -> update { it.copy(subtitleSize = v) } }
        Look(SubtitleLook.colors.map { it.second }, s.subtitleColor) { v -> update { it.copy(subtitleColor = v) } }
        Look(SubtitleLook.backgrounds.map { it.second }, s.subtitleBox) { v -> update { it.copy(subtitleBox = v) } }
        Text(tr("El tiempo se ajusta mientras ves el vídeo, en el botón «Subtítulos».", "Timing is adjusted while watching, from the “Subtitles” button."), style = Type.small, color = p.muted)
    }
    Options(
        tr("Calidad preferida", "Preferred quality"), tr("Los resultados más cercanos a ella salen primero.", "Results closest to it come first."),
        listOf(0 to tr("La más alta", "Highest"), 2160 to "4K", 1080 to "1080p", 720 to "720p", 480 to "480p"), s.quality,
    ) { v -> update { it.copy(quality = v) } }
    Options(
        tr("Tamaño máximo", "Maximum size"), tr("Oculta los archivos que pasen de aquí.", "Hides files larger than this."),
        listOf(0 to tr("Sin límite", "No limit"), 2 to "2 GB", 5 to "5 GB", 10 to "10 GB", 20 to "20 GB"), s.maxSizeGb,
    ) { v -> update { it.copy(maxSizeGb = v) } }
}

// ---------- Claves ----------

@Composable
private fun Keys() {
    val container = LocalContainer.current
    val m = container.metadata
    KeyCard("TMDb", tr("Catálogos, pósters, fichas y episodios. Se pide en themoviedb.org/settings/api.", "Catalogs, posters, details and episodes. Get it at themoviedb.org/settings/api."), m::hasTmdbKey, m::saveTmdbKey, m::validateTmdb, container::reloadMetadata)
    KeyCard("OMDb", tr("Notas de IMDb, Rotten Tomatoes y Metacritic. Se pide en omdbapi.com.", "IMDb, Rotten Tomatoes and Metacritic scores. Get it at omdbapi.com."), m::hasOmdbKey, m::saveOmdbKey, m::validateOmdb, container::reloadMetadata)
}

@Composable
private fun KeyCard(name: String, about: String, hasKey: () -> Boolean, save: (String?) -> Unit, validate: suspend () -> Outcome<Unit>, onSaved: () -> Unit) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var value by remember { mutableStateOf("") }
    var ready by remember { mutableStateOf(hasKey()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun check(removeIfBad: Boolean) {
        busy = true
        message = null
        scope.launch {
            message = when (val r = validate()) {
                is Outcome.Ok -> { value = ""; onSaved(); tr("La clave funciona", "The key works") }
                is Outcome.Err -> { if (removeIfBad) save(null); r.message }
            }
            ready = hasKey()
            busy = false
        }
    }

    Panel {
        Text(name, style = Type.title, color = p.text)
        Text(about, style = Type.small, color = p.muted)
        CineField(value, { value = it }, if (ready) tr("Hay una clave guardada. Escribe otra para cambiarla", "A key is saved. Type another to replace it") else tr("Tu clave", "Your key"), secret = true)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CineButton(tr("Guardar", "Save"), enabled = value.isNotBlank() && !busy) { save(value); check(removeIfBad = true) }
            if (ready) CineButton(tr("Comprobar", "Check"), style = ButtonStyle.QUIET, enabled = !busy) { check(removeIfBad = false) }
        }
        if (busy) ProgressLine(null)
        message?.let { Text(it, style = Type.body, color = p.text) }
    }
}

// ---------- Caché ----------

@OptIn(ExperimentalCoilApi::class)
@Composable
private fun CacheOptions() {
    val container = LocalContainer.current
    val context = LocalContext.current
    val s = LocalSettings.current
    val p = LocalPalette.current
    val update = rememberUpdate()
    val scope = rememberCoroutineScope()
    var size by remember { mutableStateOf<Long?>(null) }
    suspend fun measure() { size = container.metadata.cacheSize() + (context.imageLoader.diskCache?.size ?: 0L) }
    LaunchedEffect(Unit) { measure() }

    Panel {
        Text(tr("Ocupado: ", "In use: ") + (size?.let(Format::bytes) ?: "…"), style = Type.section, color = p.text)
        Text(tr("Fichas y pósters ya vistos, para que abran al instante.", "Details and posters you've already seen, so they open instantly."), style = Type.small, color = p.muted)
        CineButton(tr("Vaciar caché", "Clear cache"), style = ButtonStyle.PAPER) {
            scope.launch {
                container.metadata.clearCache()
                context.imageLoader.memoryCache?.clear()
                context.imageLoader.diskCache?.clear()
                measure()
            }
        }
    }
    Options(
        tr("Conservar las fichas", "Keep details for"), null,
        listOf(6 to tr("6 horas", "6 hours"), 24 to tr("1 día", "1 day"), 72 to tr("3 días", "3 days"), 168 to tr("7 días", "7 days")), s.cacheHours,
    ) { v -> update { it.copy(cacheHours = v) } }
    Options(
        tr("Espacio para fichas", "Space for details"), tr("Se aplica la próxima vez que abras la app.", "Applies the next time you open the app."),
        listOf(50 to "50 MB", 100 to "100 MB", 250 to "250 MB"), s.cacheMb,
    ) { v -> update { it.copy(cacheMb = v) } }
}

// ---------- Acerca de ----------

@Composable
private fun About() {
    val context = LocalContext.current
    val s = LocalSettings.current
    val p = LocalPalette.current
    val update = rememberUpdate()
    Panel {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("CinePR ${BuildConfig.VERSION_NAME}", style = Type.title, color = p.text)
            PuertoRicoFlag(20.dp)
        }
        Signature()
        Text(BuildConfig.APPLICATION_ID, style = Type.small, color = p.muted)
        CineButton(tr("Ver en GitHub", "View on GitHub"), style = ButtonStyle.PAPER) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${BuildConfig.GITHUB_REPO}"))) }
        }
        Toggle(
            tr("Buscar versiones al abrir", "Check for new versions on launch"),
            tr("Solo avisa. Nunca instala nada sin preguntarte.", "It only tells you. Nothing is installed without asking."),
            s.checkUpdates,
        ) { on -> update { it.copy(checkUpdates = on) } }
    }
    Panel {
        Text(tr("Datos y marcas", "Data and trademarks"), style = Type.section, color = p.text)
        // Aviso exigido por TMDb; debe aparecer con este texto literal en inglés.
        Text("This product uses the TMDB API but is not endorsed or certified by TMDB.", style = Type.body, color = p.text)
        Text(tr("Puntuaciones de OMDb API (omdbapi.com).", "Ratings from the OMDb API (omdbapi.com)."), style = Type.body, color = p.text)
        Text(
            tr("CinePR no está afiliada a TMDb, OMDb, Real-Debrid, TorBox, Stremio ni Cloudstream.", "CinePR is not affiliated with TMDb, OMDb, Real-Debrid, TorBox, Stremio or Cloudstream."),
            style = Type.body, color = p.text,
        )
    }
    Panel {
        Text(tr("Contenido", "Content"), style = Type.section, color = p.text)
        Text(
            tr(
                "CinePR es un reproductor: no aloja, no enlaza ni recomienda contenido, y no trae fuentes instaladas. Tú decides qué añades, y debes tener derecho a ver lo que reproduces.",
                "CinePR is a player: it doesn't host, link to or recommend content, and ships with no sources. You choose what to add, and you must have the right to watch what you play.",
            ),
            style = Type.body, color = p.text,
        )
    }
}

@Composable
internal fun Toggle(title: String, note: String, value: Boolean, onChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.strong, color = p.text)
            Text(note, style = Type.small, color = p.muted)
        }
        Switch(
            value, onChange, Modifier.semantics { contentDescription = title },
            colors = SwitchDefaults.colors(
                checkedThumbColor = p.onAccent, checkedTrackColor = p.accent,
                uncheckedThumbColor = p.muted, uncheckedTrackColor = p.room, uncheckedBorderColor = p.muted,
            ),
        )
    }
}
