package com.cinepr.player

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import coil.load
import coil.transform.CircleCropTransformation
import coil.transform.RoundedCornersTransformation
import com.cinepr.core.tr
import java.io.Serializable
import java.util.Date
import kotlin.math.roundToInt

data class CastFace(val name: String, val role: String, val photo: String?) : Serializable

/** Lo que se enseña de un título al dejarlo en pausa. */
data class TitleCard(
    val name: String,
    /** «T1 E3» en una serie. */
    val episode: String?,
    val facts: String,
    val overview: String,
    val poster: String?,
    val backdrop: String?,
    val cast: List<CastFace>,
) : Serializable

/** Pantalla de pausa: el póster, de qué va, quién sale, cuánto falta y a qué hora acabaría. */
@SuppressLint("ViewConstructor", "SetTextI18n")
class PauseCard(context: Context, private val font: Typeface?) : FrameLayout(context) {
    private val backdrop = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0.55f }
    private val poster = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val title = label(30f, Color.WHITE).apply { typeface = font ?: Typeface.DEFAULT_BOLD; maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
    private val facts = label(15f, SOFT)
    private val overview = label(15f, SOFT).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.12f) }
    private val cast = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val left = label(16f, Color.WHITE).apply { typeface = Typeface.DEFAULT_BOLD }
    private val clock = label(38f, Color.WHITE)
    private val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
    private var shown: TitleCard? = null

    init {
        setBackgroundColor(Color.BLACK)
        visibility = GONE
        addView(backdrop, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val shade = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xF2000000.toInt(), 0xC8000000.toInt(), 0x66000000))
        addView(FrameLayout(context).apply { background = shade }, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(poster, LinearLayout.LayoutParams(dp(176), dp(264)).apply { marginEnd = dp(30) })
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        column.addView(label(13f, Color.rgb(255, 224, 138)).apply { text = tr("EN PAUSA", "PAUSED"); letterSpacing = 0.22f; typeface = Typeface.DEFAULT_BOLD })
        column.addView(title, gap(6))
        column.addView(facts, gap(6))
        column.addView(overview, gap(10))
        column.addView(cast, gap(16))
        column.addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, dp(4)).apply { topMargin = dp(18) })
        column.addView(left, gap(9))
        row.addView(column, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(row, LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { setMargins(dp(48), dp(24), dp(96), dp(24)) })
        addView(clock, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(22), dp(40), 0) })
    }

    fun show(card: TitleCard, accent: Int, positionMs: Long, durationMs: Long) {
        if (shown != card) fill(card, accent)
        update(positionMs, durationMs)
        alpha = 0f
        visibility = VISIBLE
        animate().alpha(1f).setDuration(500).start()
    }

    fun hide() {
        animate().cancel()
        visibility = GONE
    }

    /** La hora avanza aunque la película esté parada: también la de terminar. */
    fun update(positionMs: Long, durationMs: Long) {
        val format = android.text.format.DateFormat.getTimeFormat(context)
        val now = System.currentTimeMillis()
        clock.text = format.format(Date(now))
        val rest = (durationMs - positionMs).coerceAtLeast(0)
        val minutes = (rest / 60_000f).roundToInt().coerceAtLeast(1)
        val time = if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "$minutes min"
        val end = format.format(Date(now + rest))
        left.text = if (durationMs > 0) tr("Quedan $time. Si sigues ahora, termina a las $end", "$time left. If you resume now, it ends at $end") else ""
        bar.visibility = if (durationMs > 0) VISIBLE else GONE
        if (durationMs > 0) bar.progress = (positionMs * 1000 / durationMs).toInt()
    }

    private fun fill(card: TitleCard, accent: Int) {
        shown = card
        title.text = card.name
        facts.text = listOfNotNull(card.episode, card.facts.ifBlank { null }).joinToString("  ·  ")
        overview.text = card.overview
        overview.visibility = if (card.overview.isBlank()) GONE else VISIBLE
        bar.progressTintList = android.content.res.ColorStateList.valueOf(accent)
        backdrop.load(card.backdrop) { crossfade(true) }
        poster.visibility = if (card.poster == null) GONE else VISIBLE
        poster.load(card.poster) { crossfade(true); transformations(RoundedCornersTransformation(dp(8).toFloat())) }
        cast.removeAllViews()
        for (c in card.cast.take(5)) {
            val person = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            person.addView(
                ImageView(context).apply { load(c.photo) { transformations(CircleCropTransformation()) } },
                LinearLayout.LayoutParams(dp(54), dp(54)),
            )
            person.addView(small(c.name, Color.WHITE), LinearLayout.LayoutParams(dp(92), WRAP_CONTENT).apply { topMargin = dp(5) })
            person.addView(small(c.role, SOFT), LinearLayout.LayoutParams(dp(92), WRAP_CONTENT))
            cast.addView(person, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(8) })
        }
        cast.visibility = if (card.cast.isEmpty()) GONE else VISIBLE
    }

    private fun small(value: String, color: Int) = label(12f, color).apply { text = value; gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }

    private fun gap(top: Int) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(top) }

    private fun label(size: Float, color: Int) = TextView(context).apply {
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    private companion object {
        val SOFT = Color.rgb(214, 218, 224)
    }
}
