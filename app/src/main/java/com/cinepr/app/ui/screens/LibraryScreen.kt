package com.cinepr.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cinepr.app.ui.ButtonStyle
import com.cinepr.app.ui.CineButton
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.Notice
import com.cinepr.app.ui.PosterTicket
import com.cinepr.app.ui.Routes
import com.cinepr.app.ui.ScreenHeader
import com.cinepr.app.ui.Type
import com.cinepr.core.tr

@Composable
fun LibraryScreen(go: (String) -> Unit, back: () -> Unit) {
    val kids = LocalContainer.current.profiles.current.kids
    val data by LocalContainer.current.library.data.collectAsStateWithLifecycle()
    val p = LocalPalette.current
    val watching = data.watching.filter { it.season != null || it.playKey !in data.seen }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("Mi lista", "My list"), back) {
            if (data.log.isNotEmpty() && !kids) CineButton(tr("Tu año", "Your year"), style = ButtonStyle.QUIET) { go(Routes.YEAR) }
        }
        if (data.saved.isEmpty() && watching.isEmpty()) {
            Notice(
                tr("Aquí irá lo tuyo", "Your titles go here"),
                tr("Guarda títulos desde su ficha. Lo que dejes a medias también aparecerá aquí.", "Save titles from their page. Anything you leave unfinished shows up here too."),
                action = tr("Ver películas", "Browse movies"), onAction = { go(Routes.MOVIES) },
            )
            return@Column
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(132.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (watching.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Text(tr("A medias", "In progress"), style = Type.section, color = p.text) }
                items(watching, key = { "w" + it.playKey }) { e ->
                    val note = if (e.season != null) "T${e.season} E${e.episode}" else tr("${(e.fraction * 100).toInt()} % visto", "${(e.fraction * 100).toInt()}% watched")
                    PosterTicket(e.title, progress = e.fraction, note = note) {
                        // Vuelve directo a las fuentes de ese episodio o película.
                        go(Routes.streams(e.title.type, e.title.id, e.season, e.episode))
                    }
                }
            }
            if (data.saved.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Text(tr("Guardadas", "Saved"), style = Type.section, color = p.text) }
                items(data.saved, key = { "s" + it.key }) { t -> PosterTicket(t) { go(Routes.detail(t)) } }
            }
        }
    }
}
