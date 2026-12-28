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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cinepr.app.ui.ButtonStyle
import com.cinepr.app.ui.CineButton
import com.cinepr.app.ui.CineField
import com.cinepr.app.ui.IconButtonBox
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.Notice
import com.cinepr.app.ui.Panel
import com.cinepr.app.ui.ProgressLine
import com.cinepr.app.ui.Routes
import com.cinepr.app.ui.ScreenHeader
import com.cinepr.app.ui.Type
import com.cinepr.core.Outcome
import com.cinepr.core.tr
import com.cinepr.sources.SourceConfig
import com.cinepr.sources.SourceKind
import kotlinx.coroutines.launch

@Composable
fun SourcesScreen(go: (String) -> Unit, back: () -> Unit, update: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("Fuentes", "Sources"), back, update)
        SourcesList(go)
    }
}

/** Gestión de fuentes. Se usa como pantalla propia y como sección de Ajustes. */
@Composable
fun SourcesList(go: (String) -> Unit, modifier: Modifier = Modifier) {
    val repo = LocalContainer.current.sources
    val p = LocalPalette.current
    val sources by repo.sources.collectAsStateWithLifecycle()
    var removing by remember { mutableStateOf<SourceConfig?>(null) }

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Panel {
                CineButton(tr("Explorar fuentes ya hechas", "Browse ready-made sources"), Modifier.fillMaxWidth(), Icons.Filled.Search) { go(Routes.DIRECTORY) }
                Text(tr("Listas y subtítulos publicados por la comunidad. Se añaden con un toque.", "Lists and subtitles published by the community. Add them with one tap."), style = Type.small, color = p.muted)
            }
        }
        item { AddSource() }
        if (sources.isEmpty()) item {
            Notice(
                tr("Todavía no hay fuentes", "No sources yet"),
                tr("Usa solo fuentes con contenido que tengas derecho a ver. El README explica cómo probar con Internet Archive.", "Only use sources with content you have the right to watch. The README explains how to try Internet Archive."),
            )
        }
        items(sources, key = { it.url }) { s ->
            val index = sources.indexOf(s)
            SourceCard(
                s,
                onToggle = { repo.setEnabled(s.url, it) },
                onUp = if (index > 0) ({ repo.move(s.url, -1) }) else null,
                onDown = if (index < sources.lastIndex) ({ repo.move(s.url, 1) }) else null,
                onRemove = { removing = s },
            )
        }
    }

    removing?.let { s ->
        AlertDialog(
            onDismissRequest = { removing = null },
            containerColor = p.roomRaised,
            title = { Text(tr("¿Eliminar ${s.name}?", "Remove ${s.name}?"), style = Type.section, color = p.text) },
            text = { Text(tr("Para volver a usarla tendrás que pegar su URL otra vez.", "To use it again you'll need to paste its URL."), style = Type.body, color = p.text) },
            confirmButton = { CineButton(tr("Eliminar", "Remove")) { repo.remove(s.url); removing = null } },
            dismissButton = { CineButton(tr("Conservar", "Keep"), style = ButtonStyle.QUIET) { removing = null } },
        )
    }
}

@Composable
private fun AddSource() {
    val repo = LocalContainer.current.sources
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var url by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }

    fun add() {
        if (busy || url.isBlank()) return
        busy = true
        message = null
        scope.launch {
            message = when (val r = repo.add(url)) {
                is Outcome.Ok -> {
                    url = ""
                    tr("${r.value.name} añadida (${r.value.kind.label})", "${r.value.name} added (${r.value.kind.label})")
                }
                is Outcome.Err -> r.message
            }
            busy = false
        }
    }

    Panel {
        CineField(url, { url = it }, tr("URL del manifiesto", "Manifest URL"), uri = true, onSubmit = ::add)
        CineButton(tr("Añadir fuente", "Add source"), Modifier.fillMaxWidth(), Icons.Filled.Add, enabled = !busy && url.isNotBlank(), onClick = ::add)
        if (busy) ProgressLine(null)
        Text(
            message ?: tr("Vale un addon, un plugin de CinePR o un repositorio de Cloudstream.", "An addon, a CinePR plugin or a Cloudstream repository will work."),
            style = Type.small, color = if (message != null) p.text else p.muted,
        )
    }
}

@Composable
private fun SourceCard(s: SourceConfig, onToggle: (Boolean) -> Unit, onUp: (() -> Unit)?, onDown: (() -> Unit)?, onRemove: () -> Unit) {
    val p = LocalPalette.current
    var open by rememberSaveable { mutableStateOf(false) }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(s.name, style = Type.section, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOf(s.kind.label, s.version, s.host).filter { it.isNotBlank() }.joinToString(", "), style = Type.small, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (s.isUseful) {
                Switch(
                    s.enabled, onToggle,
                    Modifier.semantics { contentDescription = s.name },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = p.onAccent, checkedTrackColor = p.accent,
                        uncheckedThumbColor = p.muted, uncheckedTrackColor = p.room, uncheckedBorderColor = p.muted,
                    ),
                )
            }
        }
        val note = when {
            s.kind == SourceKind.CLOUDSTREAM -> tr(
                "Repositorio con ${s.extensions.size} extensiones. CinePR muestra la lista, pero no ejecuta archivos .cs3.",
                "Repository with ${s.extensions.size} extensions. CinePR shows the list but doesn't run .cs3 files.",
            )
            !s.hasStreams && s.catalogs.isNotEmpty() -> tr(
                "Sus ${s.catalogs.size} listas están en Listas. No ofrece vídeos.",
                "Its ${s.catalogs.size} lists are under Lists. It offers no videos.",
            )
            !s.hasStreams && s.hasSubtitles -> tr("Da subtítulos. Se usan solos al reproducir.", "Provides subtitles. They're used automatically during playback.")
            !s.hasStreams -> tr("Este addon no ofrece vídeos ni listas, así que no se usa.", "This addon offers no videos or lists, so it isn't used.")
            else -> s.description
        }
        if (note.isNotBlank()) Text(note, style = Type.small, color = p.text, maxLines = 4, overflow = TextOverflow.Ellipsis)
        if (open) {
            s.extensions.take(60).forEach { e ->
                Text(
                    e.name + listOf(e.language, if (e.status == 0) tr("caída", "down") else "").filter { it.isNotBlank() }.joinToString(", ", " (", ")").replace(" ()", ""),
                    style = Type.small, color = p.muted,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (s.isUseful) {
                IconButtonBox(Icons.Filled.KeyboardArrowUp, tr("Más prioridad", "Higher priority"), enabled = onUp != null) { onUp?.invoke() }
                IconButtonBox(Icons.Filled.KeyboardArrowDown, tr("Menos prioridad", "Lower priority"), enabled = onDown != null) { onDown?.invoke() }
            }
            if (s.extensions.isNotEmpty()) {
                CineButton(if (open) tr("Ocultar", "Hide") else tr("Ver extensiones", "Show extensions"), style = ButtonStyle.QUIET) { open = !open }
            }
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            IconButtonBox(Icons.Filled.Delete, tr("Eliminar", "Remove"), onClick = onRemove)
        }
    }
}
