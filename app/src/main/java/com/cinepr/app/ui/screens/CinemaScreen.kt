package com.cinepr.app.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.cinepr.app.cinema.CinemaEntry
import com.cinepr.app.ui.ButtonStyle
import com.cinepr.app.ui.Choice
import com.cinepr.app.ui.CineButton
import com.cinepr.app.ui.IconButtonBox
import com.cinepr.app.ui.Loading
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.Notice
import com.cinepr.app.ui.Panel
import com.cinepr.app.ui.PosterTicket
import com.cinepr.app.ui.Routes
import com.cinepr.app.ui.ScreenHeader
import com.cinepr.app.ui.Type
import com.cinepr.app.ui.poster
import com.cinepr.core.MediaType
import com.cinepr.core.Title
import com.cinepr.core.tr
import com.cinepr.metadata.CinemaFilm
import com.cinepr.metadata.CinemaRow

private fun genre(g: String): String = when (g.lowercase()) {
    "action" -> tr("Acción", g)
    "adventure" -> tr("Aventura", g)
    "animation" -> tr("Animación", g)
    "comedy" -> tr("Comedia", g)
    "crime" -> tr("Crimen", g)
    "documentary" -> tr("Documental", g)
    "family" -> tr("Familiar", g)
    "fantasy" -> tr("Fantasía", g)
    "horror" -> tr("Terror", g)
    "music", "musical" -> tr("Musical", g)
    "mystery" -> tr("Misterio", g)
    "science fiction" -> tr("Ciencia ficción", g)
    "thriller" -> tr("Suspenso", g)
    "war" -> tr("Guerra", g)
    else -> g
}

private fun facts(f: CinemaFilm) = listOfNotNull(
    genre(f.genre).ifEmpty { null }, f.minutes.takeIf { it > 0 }?.let { if (it < 60) "$it min" else "${it / 60} h ${it % 60} min" }, f.rating.ifEmpty { null },
).joinToString(", ")

/** Para dibujar el boleto: la de TMDb, o la foto del cine si allí no está. */
private fun CinemaEntry?.card(name: String) = this?.title ?: Title(id = 0, type = MediaType.MOVIE, name = this?.film?.name ?: name, poster = this?.film?.image)

private fun open(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure {
        Toast.makeText(context, tr("Este equipo no tiene navegador. Ábrelo en el móvil", "This device has no browser. Open it on your phone"), Toast.LENGTH_LONG).show()
    }
}

/** Qué hay y qué viene en Caribbean Cinemas de Barceloneta. */
@Composable
fun CinemaScreen(go: (String) -> Unit, back: () -> Unit) {
    val store = LocalContainer.current.cinema
    val state by store.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val p = LocalPalette.current
    var today by rememberSaveable { mutableStateOf(false) }
    var info by remember { mutableStateOf<CinemaEntry?>(null) }
    LaunchedEffect(Unit) { store.load() }

    val data = state.data
    val soon = remember(data) { data.soon }
    val whole: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    fun details(e: CinemaEntry?, name: String) {
        val t = e?.title
        if (t != null) go(Routes.detail(t)) else info = e ?: CinemaEntry(CinemaFilm("", name))
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("Cartelera", "At the movies"), back) {
            IconButtonBox(Icons.Filled.Refresh, tr("Actualizar", "Update")) { store.load(force = true) }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(132.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "cine", span = whole) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Caribbean Cinemas Barceloneta", style = Type.section, color = p.text)
                    Text(
                        tr("Datos de la web del cine; confirma allí antes de ir. Las tandas nuevas salen los jueves.", "From the theater's website; check there before you go. New showtimes come out on Thursdays."),
                        style = Type.small, color = p.muted,
                    )
                    FlowChoices {
                        Choice(tr("Próximamente", "Coming soon") + "  ${soon.size}", !today) { today = false }
                        Choice(tr("Tandas", "Showtimes") + "  ${data.board.days.sumOf { it.rows.size }}", today) { today = true }
                        CineButton(tr("Web del cine", "Theater site"), style = ButtonStyle.QUIET) { open(context, store.page) }
                    }
                    if (state.error != null && data.updatedAt > 0) Text(tr("No se pudo actualizar: esto es de la última vez.", "Couldn't update: this is from last time."), style = Type.small, color = p.accent)
                }
            }
            when {
                data.updatedAt == 0L && state.error != null -> item(span = whole) {
                    Notice(tr("No se pudo leer la cartelera", "Couldn't read the listings"), state.error.orEmpty(), action = tr("Reintentar", "Retry"), onAction = { store.load(force = true) })
                }
                data.updatedAt == 0L -> item(span = whole) { Loading() }
                today -> {
                    if (data.board.days.isEmpty()) item(span = whole) { Notice(tr("Sin tandas publicadas", "No showtimes yet"), tr("El cine las publica los jueves.", "The theater posts them on Thursdays.")) }
                    data.board.days.forEach { day ->
                        item(key = "d${day.date}", span = whole) { Text(dayName(day.date), style = Type.section, color = p.text) }
                        items(day.rows, key = { day.date + it.slug }, span = { GridItemSpan(maxLineSpan) }) { row ->
                            ShowingsRow(row, data.films[row.slug], onInfo = { details(data.films[row.slug], row.name) }) { open(context, it) }
                        }
                    }
                }
                soon.isEmpty() -> item(span = whole) { Notice(tr("Nada anunciado", "Nothing announced"), tr("Vuelve a mirar en unos días.", "Check again in a few days.")) }
                else -> soon.groupBy { data.films[it.slug]?.film?.release }.forEach { (date, films) ->
                    item(key = "s$date", span = whole) {
                        Text(date?.let(::dayName) ?: if (state.loading) tr("Buscando fechas", "Looking up dates") else tr("Sin fecha", "No date yet"), style = Type.section, color = p.text)
                    }
                    items(films, key = { "s" + it.slug }) { f ->
                        val e = data.films[f.slug]
                        PosterTicket(e.card(f.name), note = e?.film?.genre?.let(::genre).orEmpty()) { details(e, f.name) }
                    }
                }
            }
        }
    }
    info?.let { e ->
        AlertDialog(
            onDismissRequest = { info = null },
            containerColor = p.roomRaised,
            title = { Text(e.film.name, style = Type.section, color = p.text) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    facts(e.film).takeIf { it.isNotEmpty() }?.let { Text(it, style = Type.strong, color = p.text) }
                    Text(e.film.about.ifEmpty { tr("El cine aún no ha publicado su ficha.", "The theater hasn't posted its details yet.") }, style = Type.body, color = p.text)
                    if (e.film.cast.isNotEmpty()) Text(e.film.cast.joinToString(", "), style = Type.small, color = p.muted)
                }
            },
            confirmButton = { CineButton(tr("Cerrar", "Close")) { info = null } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowChoices(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

@Composable
private fun ShowingsRow(row: CinemaRow, entry: CinemaEntry?, onInfo: () -> Unit, onBuy: (String) -> Unit) {
    val p = LocalPalette.current
    val card = entry.card(row.name)
    Panel {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.width(72.dp).height(108.dp).clip(RoundedCornerShape(8.dp)).background(p.quiet)) {
                AsyncImage(poster(card.poster), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(card.name, style = Type.section, color = p.text)
                entry?.film?.let(::facts)?.takeIf { it.isNotEmpty() }?.let { Text(it, style = Type.small, color = p.muted) }
                FlowChoices {
                    row.showings.forEach { s -> Choice(s.time, false) { onBuy(s.url) } }
                    CineButton(tr("Ver ficha", "Details"), style = ButtonStyle.PAPER, onClick = onInfo)
                }
            }
        }
    }
}
