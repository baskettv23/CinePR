package com.cinepr.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cinepr.app.ui.ButtonStyle
import com.cinepr.app.ui.Choice
import com.cinepr.app.ui.CineButton
import com.cinepr.app.ui.CineField
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.Panel
import com.cinepr.app.ui.ScreenHeader
import com.cinepr.app.ui.Type
import com.cinepr.app.ui.press
import com.cinepr.core.Profile
import com.cinepr.core.SecureStore
import com.cinepr.core.tr

private sealed interface Ask {
    /** Salir del perfil de niños hacia [to]. */
    data class Unlock(val to: Profile) : Ask
    data object NewPin : Ask
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfilesScreen(back: () -> Unit) {
    val container = LocalContainer.current
    val p = LocalPalette.current
    val data by container.profiles.data.collectAsStateWithLifecycle()
    var ask by remember { mutableStateOf<Ask?>(null) }
    var name by remember { mutableStateOf("") }
    var kids by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Profile?>(null) }
    val pin = container.secure.get(SecureStore.Keys.PIN)

    fun enter(profile: Profile) {
        container.switchProfile(profile)
        back()
    }

    fun create() {
        container.profiles.add(name.ifBlank { tr("Niños", "Kids") }, kids)
        name = ""
        kids = false
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("Perfiles", "Profiles"), back)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                data.list.forEach { profile ->
                    val active = profile.id == data.current.id
                    Column(
                        Modifier.width(132.dp).press(RoundedCornerShape(12.dp)) {
                            when {
                                active -> back()
                                data.current.kids && !profile.kids && pin != null -> ask = Ask.Unlock(profile)
                                else -> enter(profile)
                            }
                        }.background(p.roomRaised).padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ProfileBadge(profile, 72)
                        Text(profile.name, style = Type.strong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (active) tr("En uso", "In use") else if (profile.kids) tr("Niños", "Kids") else " ",
                            style = Type.small, color = if (active) p.second else p.muted,
                        )
                    }
                }
            }
            if (!data.current.kids) {
                Panel {
                    Text(tr("Perfil nuevo", "New profile"), style = Type.section, color = p.text)
                    CineField(name, { name = it }, tr("Nombre", "Name"))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Choice(tr("Normal", "Regular"), !kids) { kids = false }
                        Choice(tr("Para niños", "For kids"), kids) { kids = true }
                    }
                    if (kids) Text(
                        tr(
                            "Solo enseña películas clasificadas G o PG en Estados Unidos y series infantiles o familiares, sin búsqueda ni ajustes. Para salir pide un PIN.",
                            "Only shows movies rated G or PG in the US and kids or family series, with no search or settings. Leaving it asks for a PIN.",
                        ),
                        style = Type.small, color = p.muted,
                    )
                    CineButton(tr("Crear perfil", "Create profile"), enabled = name.isNotBlank() || kids) {
                        if (kids && pin == null) ask = Ask.NewPin else create()
                    }
                }
                val others = data.list.filter { it.id != data.current.id && it.id != com.cinepr.core.Profiles.MAIN }
                if (others.isNotEmpty() || pin != null) Panel {
                    others.forEach { o ->
                        CineButton(tr("Borrar «${o.name}»", "Delete “${o.name}”"), style = ButtonStyle.QUIET) { deleting = o }
                    }
                    if (pin != null) CineButton(tr("Cambiar el PIN", "Change the PIN"), style = ButtonStyle.QUIET) { ask = Ask.NewPin }
                }
            }
        }
    }

    when (val a = ask) {
        null -> Unit
        is Ask.Unlock -> PinDialog(tr("PIN para salir", "PIN to leave"), { ask = null }) { typed ->
            if (typed != pin) false else {
                ask = null
                enter(a.to)
                true
            }
        }
        Ask.NewPin -> PinDialog(tr("Elige un PIN de 4 cifras", "Choose a 4-digit PIN"), { ask = null }) { typed ->
            container.secure.put(SecureStore.Keys.PIN, typed)
            ask = null
            if (kids) create()
            true
        }
    }

    deleting?.let { d ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = p.roomRaised,
            title = { Text(tr("¿Borrar «${d.name}»?", "Delete “${d.name}”?"), style = Type.section, color = p.text) },
            text = { Text(tr("También se borra su lista y lo que tenía a medias.", "Its list and progress will be deleted too."), style = Type.body, color = p.text) },
            confirmButton = {
                CineButton(tr("Borrar", "Delete")) {
                    container.profiles.remove(d.id)
                    container.library.delete(d.id)
                    deleting = null
                }
            },
            dismissButton = { CineButton(tr("Cancelar", "Cancel"), style = ButtonStyle.QUIET) { deleting = null } },
        )
    }
}

@Composable
fun ProfileBadge(profile: Profile, sizeDp: Int) {
    val p = LocalPalette.current
    Box(Modifier.size(sizeDp.dp).background(p.reel[profile.color % p.reel.size], CircleShape), contentAlignment = Alignment.Center) {
        Text(profile.name.take(1).uppercase(), style = if (sizeDp > 40) Type.title else Type.strong, color = Color(0xFF1B1B1B))
    }
}

/** Teclado numérico en pantalla: con el mando es más rápido que el teclado de la TV. */
@Composable
private fun PinDialog(title: String, onClose: () -> Unit, onPin: (String) -> Boolean) {
    val p = LocalPalette.current
    var typed by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }

    fun press(d: String) {
        wrong = false
        typed = (typed + d).take(4)
        if (typed.length == 4) {
            wrong = !onPin(typed)
            typed = ""
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = p.roomRaised,
        title = { Text(title, style = Type.section, color = p.text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (wrong) tr("Ese no es el PIN", "That's not the PIN") else "●".repeat(typed.length) + "○".repeat(4 - typed.length),
                    style = Type.title, color = if (wrong) p.accent else p.text, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                )
                listOf("123", "456", "789", "0").forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                        row.forEach { d -> CineButton(d.toString(), style = ButtonStyle.PAPER) { press(d.toString()) } }
                    }
                }
            }
        },
        confirmButton = { CineButton(tr("Cancelar", "Cancel"), style = ButtonStyle.QUIET, onClick = onClose) },
    )
}
