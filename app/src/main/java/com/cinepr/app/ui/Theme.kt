package com.cinepr.app.ui

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.cinepr.app.AppContainer
import com.cinepr.app.R
import com.cinepr.core.AppSettings
import com.cinepr.core.tr

/**
 * Colores de un tema. La app se organiza en tres materiales: la sala (fondo), el papel de los
 * boletos (paper) y la tinta. [reel] da un color propio a cada boleto de la rueda del menú.
 */
@Immutable
data class Palette(
    val id: String,
    val nameEs: String,
    val nameEn: String,
    val room: Color,
    val roomRaised: Color,
    val text: Color,
    val muted: Color,
    val paper: Color,
    val ink: Color,
    val accent: Color,
    val onAccent: Color,
    val second: Color,
    val reel: List<Color>,
    val light: Boolean = false,
    /** El fondo son las ilustraciones de [Scene] en vez de pósters. */
    val scenes: Boolean = false,
) {
    val name: String get() = tr(nameEs, nameEn)

    /** Lo elegido: papel sobre sala oscura y, en el tema claro, tinta sobre papel. */
    val pick: Color get() = if (light) ink else paper
    val onPick: Color get() = if (light) paper else ink

    /** Relleno discreto que se distingue tanto sobre la sala como dentro de un panel. */
    val quiet: Color get() = text.copy(alpha = 0.1f)
}

object Palettes {
    /** La flor del flamboyán contra el verde del monte de noche. */
    val flamboyan = Palette(
        "flamboyan", "Flamboyán", "Flame tree",
        room = Color(0xFF0C2527), roomRaised = Color(0xFF173638), text = Color(0xFFF7EFDF), muted = Color(0xFFA3BAB6),
        paper = Color(0xFFF7E6C4), ink = Color(0xFF1B2B2B), accent = Color(0xFFFF5B3A), onAccent = Color(0xFF240700), second = Color(0xFFFFC247),
        reel = listOf(0xFFFF5B3A, 0xFFFFC247, 0xFF3FB8A5, 0xFFF08CA0, 0xFF8CC26B, 0xFFE58A3C, 0xFF7FB4D6, 0xFFB79AD9, 0xFFD9CF8A).map { Color(it) },
    )

    /** La bahía bioluminiscente: casi todo negro azulado, con luz propia. */
    val bahia = Palette(
        "bahia", "Bahía", "Bio bay",
        room = Color(0xFF07131F), roomRaised = Color(0xFF10263A), text = Color(0xFFE6F6FA), muted = Color(0xFF8FAABC),
        paper = Color(0xFFD9F2EF), ink = Color(0xFF0B2230), accent = Color(0xFF39E0CF), onAccent = Color(0xFF00201D), second = Color(0xFF8FB8FF),
        reel = listOf(0xFF39E0CF, 0xFF6FA8FF, 0xFF9BE8A8, 0xFF5CC8F0, 0xFFB7A6FF, 0xFF4FD6A2, 0xFF8FD3FF, 0xFFD5F27B, 0xFFF0B6E0).map { Color(it) },
    )

    /** Verde de coquí y hoja de yagrumo. */
    val coqui = Palette(
        "coqui", "Coquí", "Coquí",
        room = Color(0xFF14210F), roomRaised = Color(0xFF233419), text = Color(0xFFF1F5E4), muted = Color(0xFFA9B898),
        paper = Color(0xFFEFF0CF), ink = Color(0xFF1D2A12), accent = Color(0xFFB4E04A), onAccent = Color(0xFF172200), second = Color(0xFFF2A65A),
        reel = listOf(0xFFB4E04A, 0xFFF2A65A, 0xFF7CCB8C, 0xFFE9D65A, 0xFF5FB59A, 0xFFE07A5F, 0xFFC9E58F, 0xFF8FB8D8, 0xFFE3B0C0).map { Color(it) },
    )

    /** La bandera: azul de noche, blanco y rojo, con las fachadas del Viejo San Juan en la rueda. */
    val puertoRico = Palette(
        "puertorico", "Puerto Rico", "Puerto Rico",
        room = Color(0xFF071A3D), roomRaised = Color(0xFF122C5C), text = Color(0xFFFFFFFF), muted = Color(0xFFB4C6E6),
        paper = Color(0xFFF7F8FC), ink = Color(0xFF0A1F44), accent = Color(0xFFFF4356), onAccent = Color(0xFF250006), second = Color(0xFFFFE08A),
        reel = listOf(0xFFFF4356, 0xFFF7F8FC, 0xFF6BA6FF, 0xFFF2B632, 0xFF45B8B0, 0xFFF08CA0, 0xFF9CC7FF, 0xFFEF8A3A, 0xFF8CC57A).map { Color(it) },
        scenes = true,
    )

    /** Tanda de la tarde: el único tema claro. */
    val matine = Palette(
        "matine", "Matiné", "Matinee",
        room = Color(0xFFDDE8E4), roomRaised = Color(0xFFF3F8F5), text = Color(0xFF15302F), muted = Color(0xFF4E6765),
        paper = Color(0xFFFFFFFF), ink = Color(0xFF15302F), accent = Color(0xFFC7351A), onAccent = Color(0xFFFFFFFF), second = Color(0xFF0E7C74),
        reel = listOf(0xFFF26B4E, 0xFFF3BC45, 0xFF45B3A4, 0xFFE98AA0, 0xFF8ABF69, 0xFFE8934A, 0xFF76AED2, 0xFFB195D6, 0xFFCFC47E).map { Color(it) },
        light = true,
    )

    /** Fondo negro puro para pantallas OLED. */
    val apagon = Palette(
        "apagon", "Apagón", "Blackout",
        room = Color(0xFF000000), roomRaised = Color(0xFF171717), text = Color(0xFFF5F5F5), muted = Color(0xFFA0A0A0),
        paper = Color(0xFFEDEDED), ink = Color(0xFF111111), accent = Color(0xFFFFD23F), onAccent = Color(0xFF1F1600), second = Color(0xFFFFFFFF),
        reel = listOf(0xFFFFD23F, 0xFFE8E8E8, 0xFFFF9F6B, 0xFFB9D7EA, 0xFFD6E8A0, 0xFFF2B5C4, 0xFFC9C2F0, 0xFF9FE0CF, 0xFFE3CDB0).map { Color(it) },
    )

    val all = listOf(puertoRico, flamboyan, bahia, coqui, matine, apagon)
    fun byId(id: String) = all.firstOrNull { it.id == id } ?: flamboyan
}

/** Bungee nació para rótulos de calle: solo se usa en nombres y títulos. Barlow, de señales de carretera, lleva el texto. */
val Bungee = FontFamily(Font(R.font.bungee))
val Barlow = FontFamily(
    Font(R.font.barlow_regular, FontWeight.Normal),
    Font(R.font.barlow_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_bold, FontWeight.Bold),
)

object Type {
    val marquee = TextStyle(fontFamily = Bungee, fontSize = 34.sp, lineHeight = 36.sp)
    val title = TextStyle(fontFamily = Bungee, fontSize = 22.sp, lineHeight = 26.sp)
    val section = TextStyle(fontFamily = Barlow, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 24.sp)
    val strong = TextStyle(fontFamily = Barlow, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp)
    val body = TextStyle(fontFamily = Barlow, fontSize = 16.sp, lineHeight = 23.sp)
    val small = TextStyle(fontFamily = Barlow, fontSize = 14.sp, lineHeight = 18.sp)
}

val LocalPalette = staticCompositionLocalOf { Palettes.flamboyan }
val LocalSettings = staticCompositionLocalOf { AppSettings() }
val LocalContainer = staticCompositionLocalOf<AppContainer> { error("Falta AppContainer") }

@Composable
fun CineTheme(themeId: String, content: @Composable () -> Unit) {
    val target = Palettes.byId(themeId)
    // El fondo se funde al cambiar de tema; el resto cambia de golpe para no recomponer todo en cada fotograma.
    val room by animateColorAsState(target.room, tween(500), label = "room")
    val p = target.copy(room = room)
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = target.light
            isAppearanceLightNavigationBars = target.light
        }
    }
    val scheme = (if (p.light) lightColorScheme() else darkColorScheme()).copy(
        primary = p.accent,
        onPrimary = p.onAccent,
        secondary = p.second,
        background = p.room,
        onBackground = p.text,
        surface = p.roomRaised,
        onSurface = p.text,
        surfaceContainerHigh = p.roomRaised,
        onSurfaceVariant = p.muted,
        outline = p.muted,
        outlineVariant = p.muted.copy(alpha = 0.4f),
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
