package com.cinepr.player

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.FocusFinder
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import com.cinepr.core.AppSettings
import com.cinepr.core.SubtitleLook
import com.cinepr.core.tr
import kotlin.math.roundToInt

/** Ajustes de subtítulos a un lado del vídeo, para ver cada cambio mientras se hace. */
@SuppressLint("ViewConstructor")
class SubtitlePanel(
    context: Context,
    private val focusable: (Int) -> Drawable,
    private val onTrack: () -> Unit,
    private val onLook: ((AppSettings) -> AppSettings) -> Unit,
    private val onOffset: (Long) -> Unit,
    private val onClose: () -> Unit,
) : LinearLayout(context) {
    private var look = AppSettings()
    private var offsetMs = 0L
    private val track = control("") { onTrack() }
    private val first: View
    private val size = value()
    private val color = value()
    private val box = value()
    private val time = value()

    init {
        orientation = VERTICAL
        setPadding(dp(18), dp(14), dp(18), dp(14))
        background = GradientDrawable().apply { setColor(0xF0181818.toInt()); cornerRadius = dp(12).toFloat() }
        // Un toque en el panel no debe llegar al vídeo.
        isClickable = true
        visibility = GONE
        addView(text(tr("Subtítulos", "Subtitles"), 17f))
        addView(track, LayoutParams(LayoutParams.MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        first = row(tr("Tiempo", "Timing"), time, "−", "+", tr("Antes", "Earlier"), tr("Después", "Later")) { onOffset((offsetMs + it * STEP_MS).coerceIn(-MAX_MS, MAX_MS)) }
        row(tr("Tamaño", "Size"), size, "−", "+", tr("Más pequeño", "Smaller"), tr("Más grande", "Larger")) { d ->
            onLook { it.copy(subtitleSize = (it.subtitleSize + d).coerceIn(0, SubtitleLook.sizes.lastIndex)) }
        }
        row(tr("Color", "Color"), color, "‹", "›", tr("Color anterior", "Previous color"), tr("Color siguiente", "Next color")) { d ->
            onLook { it.copy(subtitleColor = Math.floorMod(it.subtitleColor + d, SubtitleLook.colors.size)) }
        }
        row(tr("Fondo", "Background"), box, "‹", "›", tr("Fondo anterior", "Previous background"), tr("Fondo siguiente", "Next background")) { d ->
            onLook { it.copy(subtitleBox = Math.floorMod(it.subtitleBox + d, SubtitleLook.backgrounds.size)) }
        }
        addView(control(tr("Listo", "Done")) { onClose() }, LayoutParams(LayoutParams.MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
    }

    fun show(look: AppSettings, offsetMs: Long, trackName: String) {
        this.look = look
        this.offsetMs = offsetMs
        track.text = trackName
        size.text = SubtitleLook.sizes.name(look.subtitleSize)
        color.text = SubtitleLook.colors.name(look.subtitleColor)
        box.text = SubtitleLook.backgrounds.name(look.subtitleBox)
        time.text = SubtitleLook.offsetText(offsetMs)
        if (visibility != VISIBLE) {
            visibility = VISIBLE
            takeFocus()
        }
    }

    /** Si se abrió tocando la pantalla, el foco no entra hasta que se usa el mando. */
    fun takeFocus() {
        first.requestFocus()
    }

    private fun <T> List<Pair<T, String>>.name(i: Int) = this[i.coerceIn(0, lastIndex)].second

    /** Mientras está abierto, el mando no se sale del panel. */
    override fun focusSearch(focused: View?, direction: Int): View? =
        FocusFinder.getInstance().findNextFocus(this, focused, direction) ?: focused

    /** Devuelve el botón de aumentar, que es donde empieza el foco. */
    private fun row(name: String, value: TextView, less: String, more: String, lessLabel: String, moreLabel: String, onChange: (Int) -> Unit): View {
        val plus = control(more) { onChange(1) }.apply { contentDescription = moreLabel }
        val line = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(text(name, 14f), LayoutParams(0, WRAP_CONTENT, 1f))
            addView(control(less) { onChange(-1) }.apply { contentDescription = lessLabel }, LayoutParams(dp(46), WRAP_CONTENT))
            addView(value, LayoutParams(dp(104), WRAP_CONTENT))
            addView(plus, LayoutParams(dp(46), WRAP_CONTENT))
        }
        addView(line, LayoutParams(LayoutParams.MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        return plus
    }

    private fun value() = text("", 14f).apply { gravity = Gravity.CENTER; maxLines = 1 }

    private fun control(label: String, onClick: () -> Unit) = text(label, 15f).apply {
        gravity = Gravity.CENTER
        setPadding(dp(8), dp(9), dp(8), dp(9))
        background = this@SubtitlePanel.focusable.invoke(0x33FFFFFF)
        isFocusable = true
        maxLines = 1
        setOnClickListener { onClick() }
    }

    private fun text(value: String, sp: Float) = TextView(context).apply {
        text = value
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    private companion object {
        const val STEP_MS = 250L
        const val MAX_MS = 60_000L
    }
}
