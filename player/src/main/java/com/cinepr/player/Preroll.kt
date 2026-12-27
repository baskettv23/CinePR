package com.cinepr.player

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * «Función de cine»: el telón se abre y aparece el título, mientras la película se carga detrás.
 * El título sigue la posición del vídeo, no un reloj aparte.
 */
@SuppressLint("ViewConstructor")
class Preroll(context: Context, video: Int, title: String, font: Typeface?, onEnd: () -> Unit) : FrameLayout(context) {
    private val film = FilmView(context, video, sound = true, onEnd = onEnd)
    private val name = TextView(context).apply {
        text = title
        gravity = Gravity.CENTER
        maxLines = 3
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(Color.rgb(255, 238, 205))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (title.length > 26) 34f else 46f)
        typeface = font ?: Typeface.DEFAULT_BOLD
        setShadowLayer(28f, 0f, 0f, Color.argb(150, 255, 170, 70))
        alpha = 0f
    }

    init {
        setBackgroundColor(Color.BLACK)
        isClickable = true
        addView(film, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val side = (resources.displayMetrics.widthPixels * 0.14f).roundToInt()
        addView(name, LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER).apply { setMargins(side, 0, side, 0) })
    }

    private val tick = object : Runnable {
        override fun run() {
            val t = film.position / 1000f
            name.alpha = (part(t, SHOW, SHOW + 0.7f) * (1f - part(t, HIDE, HIDE + 0.5f)))
            name.scaleX = 0.94f + 0.08f * part(t, SHOW, HIDE + 0.5f)
            name.scaleY = name.scaleX
            postOnAnimation(this)
        }
    }

    private fun part(t: Float, from: Float, to: Float) = ((t - from) / (to - from)).coerceIn(0f, 1f)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        postOnAnimation(tick)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        film.release()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val SHOW = 3.9f
        const val HIDE = 5.8f
    }
}
