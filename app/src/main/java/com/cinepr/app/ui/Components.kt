package com.cinepr.app.ui

import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.cinepr.core.Lang
import com.cinepr.core.Title
import com.cinepr.core.tr
import java.util.Locale

/** Boleto: rectángulo con dos muescas laterales a la altura [cut] (0 arriba, 1 abajo). */
class TicketShape(private val cut: Float, private val notch: Dp = 9.dp, private val corner: Dp = 10.dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val n = with(density) { notch.toPx() }
        val c = with(density) { corner.toPx() }
        val y = size.height * cut
        val body = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(c))) }
        val holes = Path().apply {
            addOval(Rect(Offset(0f, y), n))
            addOval(Rect(Offset(size.width, y), n))
        }
        return Outline.Generic(Path().apply { op(body, holes, PathOperation.Difference) })
    }
}

/** Línea perforada a la altura de las muescas. */
fun Modifier.perforation(cut: Float, color: Color, inset: Dp = 16.dp): Modifier = drawBehind {
    val y = size.height * cut
    drawLine(
        color,
        Offset(inset.toPx(), y),
        Offset(size.width - inset.toPx(), y),
        strokeWidth = 2.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())),
    )
}

/**
 * Pulsable con dedo o mando: crece al recibir el foco, se hunde al pulsar y dibuja un borde
 * bien visible para que en la TV siempre se sepa dónde se está.
 */
fun Modifier.press(shape: Shape, enabled: Boolean = true, focusScale: Float = 1.05f, label: String? = null, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val pressed by source.collectIsPressedAsState()
    val animate = LocalSettings.current.animations
    val target = when {
        !animate -> 1f
        pressed -> 0.96f
        focused -> focusScale
        else -> 1f
    }
    val scale by animateFloatAsState(target, spring(dampingRatio = 1f, stiffness = 500f), label = "press")
    // El toque y el foco van antes del crecimiento: la lista mide siempre el tamaño fijo del
    // elemento y no se mueve unos píxeles al enfocarlo.
    this
        .clickable(source, null, enabled, label, Role.Button, onClick)
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .border(3.dp, if (focused) LocalPalette.current.text else Color.Transparent, shape)
        .clip(shape)
}

val ButtonShape = RoundedCornerShape(8.dp)

enum class ButtonStyle { MAIN, PAPER, QUIET }

@Composable
fun CineButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    style: ButtonStyle = ButtonStyle.MAIN,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val (bg, fg) = when (style) {
        ButtonStyle.MAIN -> p.accent to p.onAccent
        ButtonStyle.PAPER -> p.pick to p.onPick
        ButtonStyle.QUIET -> p.quiet to p.text
    }
    Row(
        modifier
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .press(ButtonShape, enabled, onClick = onClick)
            .background(bg)
            .heightIn(min = 48.dp)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
        Text(text, style = Type.strong, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun IconButtonBox(icon: ImageVector, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        modifier
            .graphicsLayer { alpha = if (enabled) 1f else 0.3f }
            .press(ButtonShape, enabled, label = label, onClick = onClick)
            .semantics { contentDescription = label }
            .size(48.dp),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = p.text, modifier = Modifier.size(24.dp)) }
}

/** Se está usando un mando o un teclado, no los dedos. */
@Composable
fun usingKeys(): Boolean = LocalInputModeManager.current.inputMode == InputMode.Keyboard

/**
 * "Volver" sobre una portada. Flotando encima de una lista, el mando entra en ella y no sabe salir;
 * por eso, con mando, va dentro de la lista, y con los dedos flota para tenerla siempre a mano.
 */
@Composable
fun BackOverImage(onBack: () -> Unit) {
    IconButtonBox(
        Icons.AutoMirrored.Filled.ArrowBack, tr("Volver", "Back"),
        Modifier.padding(8.dp).background(LocalPalette.current.room.copy(alpha = 0.7f), ButtonShape), onClick = onBack,
    )
}

/** Opción que se marca: filtros, orden, temporadas, ajustes. */
@Composable
fun Choice(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        modifier
            .press(ButtonShape, onClick = onClick)
            .background(if (selected) p.pick else p.quiet)
            .semantics { this.contentDescription = if (selected) text + tr(", elegido", ", selected") else text }
            .heightIn(min = 44.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = Type.strong, color = if (selected) p.onPick else p.text, maxLines = 1) }
}

/**
 * Cuadro de texto. Con el mando, pasar por encima solo lo enfoca: el teclado, que en una TV tapa
 * media pantalla, sale al pulsar OK. Con [openAtOnce] sale también al llegar, para la búsqueda.
 */
@Composable
fun CineField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    secret: Boolean = false,
    uri: Boolean = false,
    action: ImeAction = ImeAction.Done,
    openAtOnce: Boolean = false,
    onSubmit: () -> Unit = {},
) {
    val p = LocalPalette.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val withKeys = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    var writing by remember { mutableStateOf(openAtOnce && value.isEmpty()) }
    var focused by remember { mutableStateOf(false) }
    // Si se tocó el cuadro, ya se está escribiendo, aunque se siga con un teclado físico.
    LaunchedEffect(withKeys, focused) { if (focused && !withKeys) writing = true }
    val waiting = withKeys && !writing
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        // En solo lectura, Compose enfoca el cuadro sin abrir el teclado.
        readOnly = waiting,
        modifier = modifier.fillMaxWidth()
            .onFocusChanged {
                if (focused && !it.isFocused) writing = false
                focused = it.isFocused
            }
            .onPreviewKeyEvent { e ->
                // Es de una sola línea: arriba y abajo siempre salen del cuadro.
                val move = when (e.key) {
                    Key.DirectionUp -> FocusDirection.Up
                    Key.DirectionDown -> FocusDirection.Down
                    else -> null
                }
                if (move != null) return@onPreviewKeyEvent e.type == KeyEventType.KeyDown && focusManager.moveFocus(move)
                val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                if (!ok || !waiting) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyUp) writing = true
                true
            },
        label = { Text(label, style = Type.small) },
        placeholder = if (waiting) ({ Text(tr("Pulsa OK para escribir", "Press OK to type"), style = Type.body, color = p.muted) }) else null,
        textStyle = Type.body,
        singleLine = true,
        shape = ButtonShape,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            autoCorrectEnabled = !secret && !uri,
            keyboardType = when {
                secret -> KeyboardType.Password
                uri -> KeyboardType.Uri
                else -> KeyboardType.Text
            },
            imeAction = action,
        ),
        keyboardActions = KeyboardActions(onAny = {
            writing = false
            keyboard?.hide()
            onSubmit()
        }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = p.accent,
            unfocusedBorderColor = p.muted.copy(alpha = 0.6f),
            focusedLabelColor = p.accent,
            unfocusedLabelColor = p.muted,
            focusedTextColor = p.text,
            unfocusedTextColor = p.text,
            cursorColor = p.accent,
        ),
    )
}

/** Póster montado como boleto: imagen arriba, talón con los datos abajo. */
@Composable
fun PosterTicket(title: Title, modifier: Modifier = Modifier, progress: Float? = null, note: String? = null, onClick: () -> Unit) {
    val p = LocalPalette.current
    val cut = 0.76f
    val shape = remember { TicketShape(cut, notch = 7.dp, corner = 8.dp) }
    Column(
        modifier
            .aspectRatio(0.52f)
            .press(shape, onClick = onClick)
            .background(p.paper),
    ) {
        Box(Modifier.fillMaxWidth().weight(cut).background(p.roomRaised)) {
            if (title.poster == null) {
                Text(title.name, style = Type.strong, color = p.muted, textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center).padding(8.dp))
            }
            PosterImage(title)
            if (progress != null) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.6f)))
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(progress).height(4.dp).background(p.accent))
            }
        }
        Column(
            Modifier.fillMaxWidth().weight(1 - cut).padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(title.name, style = Type.strong.copy(fontSize = Type.small.fontSize), color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(note ?: title.year.orEmpty(), style = Type.small, color = p.ink.copy(alpha = 0.75f), maxLines = 1)
                if (note == null && title.rating > 0) {
                    Text(String.format(Locale.US, "%.1f", title.rating), style = Type.small.copy(fontWeight = Type.section.fontWeight), color = p.ink)
                }
            }
        }
    }
}

/**
 * Póster de BetterPosters (con género y nota) si está activado y existe; si no, el de TMDb.
 * BetterPosters solo entiende IDs de IMDb, así que antes hay que averiguarlo.
 */
@Composable
private fun PosterImage(title: Title) {
    val metadata = LocalContainer.current.metadata
    val plain = poster(title.poster)
    val rich = LocalSettings.current.richPosters && title.id != 0
    var failed by remember(title.key) { mutableStateOf(false) }
    val url by produceState(if (rich) null else plain, title.key, rich, plain) {
        value = if (!rich) plain else metadata.imdbId(title.type, title.id)?.let { richPoster(title, it) } ?: plain
    }
    AsyncImage(if (failed) plain else url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onError = { failed = true })
}

private fun richPoster(title: Title, imdbId: String): String {
    val language = if (Lang.isEnglish) "en" else Lang.tag
    return "https://btttr.cc/poster/${title.type.addonType}/$imdbId/auto~gr.png?lang=$language"
}

@Composable
fun poster(path: String?): String? = LocalContainer.current.metadata.image(path, "w342")

@Composable
fun backdrop(path: String?): String? = LocalContainer.current.metadata.image(path, "w1280")

/** Cabecera de las pantallas interiores. [actions] suele llevar el botón de actualizar. */
@Composable
fun ScreenHeader(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButtonBox(Icons.AutoMirrored.Filled.ArrowBack, tr("Volver", "Back"), onClick = onBack)
        Spacer(Modifier.width(10.dp))
        Text(title, style = Type.title, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        actions()
    }
}

/** Mensaje centrado para listas vacías y errores, siempre con la salida al alcance. */
@Composable
fun Notice(title: String, text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    val p = LocalPalette.current
    Column(
        modifier.fillMaxWidth().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, style = Type.section, color = p.text, textAlign = TextAlign.Center)
        Text(text, style = Type.body, color = p.muted, textAlign = TextAlign.Center)
        if (action != null) CineButton(action, Modifier.padding(top = 8.dp), onClick = onAction)
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = LocalPalette.current.accent)
    }
}

@Composable
fun ProgressLine(fraction: Float?, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    if (fraction == null) {
        LinearProgressIndicator(modifier.fillMaxWidth(), color = p.accent, trackColor = p.muted.copy(alpha = 0.3f))
    } else {
        LinearProgressIndicator({ fraction }, modifier.fillMaxWidth(), color = p.accent, trackColor = p.muted.copy(alpha = 0.3f))
    }
}

/** Bloque de contenido sobre el fondo de la sala. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier.fillMaxWidth().background(LocalPalette.current.roomRaised, RoundedCornerShape(12.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

/** true en tablet y TV en horizontal. */
@Composable
fun isWide(): Boolean = LocalConfiguration.current.screenWidthDp >= 720

/** El tamaño del rótulo crece con el ancho para que en la TV se lea desde el sofá. */
@Composable
fun marqueeStyle(): TextStyle = LocalConfiguration.current.let {
    if (it.screenWidthDp >= 720 && it.screenHeightDp >= 480) Type.marquee.copy(fontSize = Type.marquee.fontSize * 1.5f, lineHeight = Type.marquee.lineHeight * 1.5f) else Type.marquee
}
