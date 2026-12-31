package com.cinepr.app.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.cinepr.app.AppContainer
import com.cinepr.app.ui.screens.CalendarScreen
import com.cinepr.app.ui.screens.DetailScreen
import com.cinepr.app.ui.screens.ExploreScreen
import com.cinepr.app.ui.screens.LibraryScreen
import com.cinepr.app.ui.screens.ListScreen
import com.cinepr.app.ui.screens.ListsScreen
import com.cinepr.app.ui.screens.PersonScreen
import com.cinepr.app.ui.screens.ProfilesScreen
import com.cinepr.app.ui.screens.ReceiveScreen
import com.cinepr.app.ui.screens.RouletteScreen
import com.cinepr.app.ui.screens.SagaScreen
import com.cinepr.app.ui.screens.SagasScreen
import com.cinepr.app.ui.screens.SearchScreen
import com.cinepr.app.ui.screens.SendScreen
import com.cinepr.app.ui.screens.SettingsScreen
import com.cinepr.app.ui.screens.AddLinkDialog
import com.cinepr.app.ui.screens.ChannelsScreen
import com.cinepr.app.ui.screens.DirectoryScreen
import com.cinepr.app.ui.screens.addonLink
import com.cinepr.app.ui.screens.CollectionsImportScreen
import com.cinepr.app.ui.screens.CinemaScreen
import com.cinepr.app.ui.screens.CollectionsScreen
import com.cinepr.app.ui.screens.FolderScreen
import com.cinepr.app.ui.screens.ShelfScreen
import com.cinepr.app.ui.screens.SportsListScreen
import com.cinepr.app.ui.screens.SportsScreen
import com.cinepr.app.playback.ChannelSession
import com.cinepr.sources.sports.Channel
import com.cinepr.sources.sports.Sport
import com.cinepr.app.ui.screens.SourcesScreen
import com.cinepr.app.ui.screens.StreamsScreen
import com.cinepr.app.ui.screens.VaultScreen
import com.cinepr.app.ui.screens.WheelScreen
import com.cinepr.app.ui.screens.YearScreen
import com.cinepr.core.MediaType
import com.cinepr.core.Title
import com.cinepr.core.tr
import com.cinepr.core.WatchEntry
import com.cinepr.app.R
import com.cinepr.player.PlayItem
import com.cinepr.player.PlaySession
import com.cinepr.player.PlayerActivity
import com.cinepr.player.PlayerBridge
import kotlinx.coroutines.flow.first

object Routes {
    const val WHEEL = "wheel"
    const val MOVIES = "movies"
    const val SHOWS = "shows"
    const val SEARCH = "search"
    const val LISTS = "lists"
    const val SAGAS = "sagas"
    fun saga(key: String) = "saga/$key"
    fun saga(id: Int) = "saga/id:$id"
    const val LIBRARY = "library"
    const val SOURCES = "sources"
    const val VAULT = "vault"
    const val SETTINGS = "settings"
    fun settings(section: String) = "settings?section=$section"
    fun list(source: String, type: String, id: String) = "list?source=${Uri.encode(source)}&type=$type&id=${Uri.encode(id)}"
    fun detail(type: MediaType, id: Int) = "detail/${type.name}/$id"
    fun detail(t: Title) = "detail/${t.type.name}/${t.id}"
    const val ROULETTE = "roulette"
    const val CALENDAR = "calendar"
    const val PROFILES = "profiles"
    const val RECEIVE = "receive"
    const val YEAR = "year"
    const val SPORTS = "sports"
    const val CINEMA = "cinema"
    const val DIRECTORY = "directory"
    const val COLLECTIONS = "collections"
    const val COLLECTIONS_IMPORT = "collectionsimport"
    fun shelf(i: Int) = "shelf/$i"
    fun folder(shelf: Int, i: Int) = "folder/$shelf/$i"
    const val SPORTS_LIST = "sportslist"
    fun channels(sport: Sport?) = "channels/${sport?.name ?: "ALL"}"
    fun send(link: Uri) = "send?h=${link.getQueryParameter("h")}&p=${link.getQueryParameter("p")}&k=${link.getQueryParameter("k")}"

    /** Lo único que se puede abrir desde el perfil de niños. */
    fun allowedForKids(route: String) =
        route in setOf(MOVIES, SHOWS, LIBRARY, ROULETTE, PROFILES) || route.startsWith("detail/") || route.startsWith("streams/")

    fun person(id: Int) = "person/$id"
    /** Con [auto] pone el mejor resultado en cuanto lo hay, sin esperar a que se elija. */
    fun streams(type: MediaType, id: Int, season: Int?, episode: Int?, auto: Boolean = false) =
        "streams/${type.name}/$id?s=${season ?: -1}&e=${episode ?: -1}&auto=$auto"
}

@Composable
fun AppRoot() {
    val nav = rememberNavController()
    val container = LocalContainer.current
    val settings = LocalSettings.current
    val p = LocalPalette.current
    val context = LocalContext.current
    val updates: UpdateViewModel = viewModel { UpdateViewModel(container) }
    var showUpdates by rememberSaveable { mutableStateOf(false) }

    val curtain = LocalCurtain.current
    LaunchedEffect(Unit) {
        // El aviso no debe salir encima de la entrada.
        snapshotFlow { curtain.intro }.first { !it }
        if (settings.checkUpdates) {
            updates.checkQuietly { version ->
                Toast.makeText(context, tr("Hay una versión nueva: $version", "New version available: $version"), Toast.LENGTH_LONG).show()
            }
        }
    }

    val go: (String) -> Unit = {
        if (container.profiles.current.kids && !Routes.allowedForKids(it)) {
            Toast.makeText(context, tr("No está disponible en el perfil de niños", "Not available in the kids profile"), Toast.LENGTH_SHORT).show()
        } else {
            nav.navigate(it) { launchSingleTop = true }
        }
    }
    var newSource by rememberSaveable { mutableStateOf<String?>(null) }
    val link by container.pendingLink.collectAsStateWithLifecycle()
    LaunchedEffect(link) {
        val l = link ?: return@LaunchedEffect
        container.pendingLink.value = null
        if (l.scheme == "cinepr" && l.host == "enviar") go(Routes.send(l))
        // En el perfil de niños no se añaden fuentes.
        addonLink(l)?.let { if (container.profiles.current.kids) go(Routes.SOURCES) else newSource = it }
    }
    val back: () -> Unit = { nav.goBack() }
    val update: @Composable () -> Unit = {
        IconButtonBox(Icons.Filled.Refresh, tr("Actualizar", "Update")) { showUpdates = true }
    }

    val route = nav.currentBackStackEntryAsState().value?.destination?.route
    val veil = when {
        !settings.posterBackground || route == null -> 1f
        route == Routes.WHEEL -> if (p.scenes) 0.34f else 0.5f
        // Las fichas ya tienen su propia imagen, y el QR necesita un fondo liso.
        route.startsWith("detail/") || route.startsWith("saga/") || route == Routes.RECEIVE || route == Routes.YEAR -> 1f
        else -> 0.86f
    }
    val tint = LocalRoomTint.current
    val room by animateColorAsState(tint.value ?: p.room, tween(if (settings.animations) 600 else 0), label = "sala")
    Box(Modifier.fillMaxSize().drawBehind { drawRect(room) }) { PosterBackdrop(veil) }
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        NavHost(
            nav,
            startDestination = Routes.WHEEL,
            enterTransition = { enter(settings.animations) },
            exitTransition = { exit(settings.animations) },
            popEnterTransition = { popEnter(settings.animations) },
            popExitTransition = { popExit(settings.animations) },
        ) {
            composable(Routes.WHEEL) { WheelScreen(go) { showUpdates = true } }
            composable(Routes.MOVIES) { ExploreScreen(MediaType.MOVIE, go, back, update) }
            composable(Routes.SHOWS) { ExploreScreen(MediaType.TV, go, back, update) }
            composable(Routes.SAGAS) { SagasScreen(go, back, update) }
            composable("saga/{key}", arguments = listOf(navArgument("key") { type = NavType.StringType })) { e ->
                SagaScreen(e.arguments?.getString("key").orEmpty(), go, back)
            }
            composable(Routes.LISTS) { ListsScreen(go, back, update) }
            composable(
                "list?source={source}&type={type}&id={id}",
                arguments = listOf("source", "type", "id").map { navArgument(it) { type = NavType.StringType; defaultValue = "" } },
            ) { e ->
                val a = e.arguments
                ListScreen(a?.getString("source").orEmpty(), a?.getString("type").orEmpty(), a?.getString("id").orEmpty(), go, back)
            }
            composable(Routes.SEARCH) { SearchScreen(go, back) }
            composable(Routes.LIBRARY) { LibraryScreen(go, back) }
            composable(Routes.SOURCES) { SourcesScreen(go, back, update) }
            composable(Routes.VAULT) { VaultScreen(go, back) }
            composable(
                "settings?section={section}",
                arguments = listOf(navArgument("section") { type = NavType.StringType; nullable = true; defaultValue = null }),
            ) { e -> SettingsScreen(e.arguments?.getString("section"), go, back, update) }
            composable("detail/{type}/{id}", arguments = titleArgs) { e -> DetailScreen(e.mediaType(), e.titleId(), go, back) }
            composable(Routes.ROULETTE) { RouletteScreen(go, back) }
            composable(Routes.CALENDAR) { CalendarScreen(go, back) }
            composable(Routes.COLLECTIONS) { CollectionsScreen(go, back) }
            composable(Routes.COLLECTIONS_IMPORT) { CollectionsImportScreen(back) }
            composable("shelf/{i}", arguments = listOf(navArgument("i") { type = NavType.IntType })) { e -> ShelfScreen(e.arguments?.getInt("i") ?: 0, go, back) }
            composable("folder/{s}/{i}", arguments = listOf(navArgument("s") { type = NavType.IntType }, navArgument("i") { type = NavType.IntType })) { e ->
                FolderScreen(e.arguments?.getInt("s") ?: 0, e.arguments?.getInt("i") ?: 0, go, back)
            }
            composable(Routes.DIRECTORY) { DirectoryScreen(back) }
            composable(Routes.CINEMA) { CinemaScreen(go, back) }
            composable(Routes.SPORTS) { SportsScreen(go, back) }
            composable(Routes.SPORTS_LIST) { SportsListScreen(back) }
            composable("channels/{sport}", arguments = listOf(navArgument("sport") { type = NavType.StringType })) { e ->
                ChannelsScreen(Sport.entries.firstOrNull { it.name == e.arguments?.getString("sport") }, back)
            }
            composable(Routes.YEAR) { YearScreen(go, back) }
            composable(Routes.PROFILES) { ProfilesScreen(back) }
            composable(Routes.RECEIVE) { ReceiveScreen(back) }
            composable(
                "send?h={h}&p={p}&k={k}",
                arguments = listOf("h", "p", "k").map { navArgument(it) { type = NavType.StringType; nullable = true; defaultValue = null } },
            ) { e -> SendScreen(e.arguments?.getString("h"), e.arguments?.getString("p"), e.arguments?.getString("k"), back) }
            composable("person/{id}", arguments = listOf(navArgument("id") { type = NavType.IntType })) { e -> PersonScreen(e.titleId(), go, back) }
            composable(
                "streams/{type}/{id}?s={s}&e={e}&auto={auto}",
                arguments = titleArgs + listOf(
                    navArgument("s") { type = NavType.IntType; defaultValue = -1 },
                    navArgument("e") { type = NavType.IntType; defaultValue = -1 },
                    navArgument("auto") { type = NavType.BoolType; defaultValue = false },
                ),
            ) { e ->
                StreamsScreen(
                    e.mediaType(), e.titleId(),
                    e.arguments?.getInt("s")?.takeIf { it >= 0 },
                    e.arguments?.getInt("e")?.takeIf { it >= 0 },
                    e.arguments?.getBoolean("auto") ?: false,
                    go, back,
                )
            }
        }
        newSource?.let { AddLinkDialog(it) { newSource = null } }
        if (showUpdates) UpdateDialog(updates) { showUpdates = false }
    }
    // El QR se lee con otro equipo, y la búsqueda de fuentes puede tardar: ahí no se tapa nada.
    WatchIdle(curtain, paused = !settings.screensaver || route == null || route == Routes.RECEIVE || route.startsWith("streams/") || route.startsWith("send"))
    if (curtain.saver) Screensaver(curtain::open)
    if (curtain.intro) Intro(curtain.season, curtain::open)
}

private val titleArgs = listOf(
    navArgument("type") { type = NavType.StringType },
    navArgument("id") { type = NavType.IntType },
)

private fun NavBackStackEntry.mediaType() = MediaType.valueOf(arguments?.getString("type") ?: MediaType.MOVIE.name)
private fun NavBackStackEntry.titleId() = arguments?.getInt("id") ?: 0

/** Un doble toque en "volver" no debe vaciar la pila y dejar la pantalla en blanco. */
private fun NavHostController.goBack() {
    if (previousBackStackEntry != null) popBackStack()
}

/*
 * Transición de profundidad: la pantalla nueva llega desde el fondo y la anterior pasa por
 * delante de la cámara, como si se entrara en el boleto elegido. Al volver ocurre al revés.
 */
private typealias Scope = AnimatedContentTransitionScope<NavBackStackEntry>

private fun Scope.enter(on: Boolean): EnterTransition =
    if (on) fadeIn(tween(260, 80)) + scaleIn(tween(340), initialScale = 0.88f) else EnterTransition.None

private fun Scope.exit(on: Boolean): ExitTransition =
    if (on) fadeOut(tween(200)) + scaleOut(tween(340), targetScale = 1.18f) else ExitTransition.None

private fun Scope.popEnter(on: Boolean): EnterTransition =
    if (on) fadeIn(tween(260, 80)) + scaleIn(tween(340), initialScale = 1.18f) else EnterTransition.None

private fun Scope.popExit(on: Boolean): ExitTransition =
    if (on) fadeOut(tween(200)) + scaleOut(tween(340), targetScale = 0.88f) else ExitTransition.None

/** Abre un vídeo suelto (Bóveda): sin título conocido no hay progreso, alternativas ni siguiente. */
fun launchPlayer(context: Context, palette: Palette, url: String, label: String) {
    PlayerBridge.session = null
    context.startActivity(PlayerActivity.intent(context, PlayItem(url, label), palette.accent.toArgb()))
}

/** Abre un canal en directo; si se cae, prueba con [others]. */
fun launchChannel(context: Context, palette: Palette, channel: Channel, others: List<Channel> = emptyList()) {
    val session = ChannelSession(channel, others)
    PlayerBridge.session = session
    context.startActivity(PlayerActivity.intent(context, session.current, palette.accent.toArgb()))
}

/** Abre un título con todo: progreso, otro enlace si falla y episodio siguiente. */
fun launchSession(context: Context, container: AppContainer, palette: Palette, session: PlaySession, entry: WatchEntry) {
    container.library.startWatching(entry)
    PlayerBridge.session = session
    // La función de cine, solo al empezar una película: ni al reanudar ni entre episodios.
    val fresh = entry.title.type == MediaType.MOVIE && container.library.resumePosition(entry.playKey) == 0L
    val curtain = if (fresh && container.cinemaMode) R.raw.telon else 0
    context.startActivity(PlayerActivity.intent(context, session.current, palette.accent.toArgb(), curtain, R.font.bungee))
}
