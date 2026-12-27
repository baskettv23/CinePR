package com.cinepr.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Colores (0xAARRGGBB) sacados de un póster para vestir su ficha, siempre con contraste para leer. */
object Tones {
    data class Scheme(val room: Int, val raised: Int, val accent: Int, val onAccent: Int)

    private const val BINS = 24

    /** El color vivo que más pesa en la imagen, o null si es casi gris. */
    fun dominant(pixels: IntArray): Int? {
        val weight = FloatArray(BINS)
        val sums = Array(BINS) { FloatArray(3) }
        for (c in pixels) {
            val (h, s, v) = hsv(c)
            // Ni negros ni grises ni blancos: no dan carácter.
            if (s < 0.22f || v < 0.18f) continue
            val w = s * s * v
            val bin = (h / 360f * BINS).toInt().coerceIn(0, BINS - 1)
            weight[bin] += w
            sums[bin][0] += w * (c shr 16 and 255)
            sums[bin][1] += w * (c shr 8 and 255)
            sums[bin][2] += w * (c and 255)
        }
        val best = weight.indices.maxBy { weight[it] }
        val w = weight[best]
        if (pixels.isEmpty() || w / pixels.size < 0.006f) return null
        return rgb(sums[best][0] / w, sums[best][1] / w, sums[best][2] / w)
    }

    fun scheme(color: Int, light: Boolean, black: Boolean): Scheme {
        val (h, s, _) = hsv(color)
        val room = when {
            black -> rgb(0f, 0f, 0f)
            light -> fromHsv(h, min(s, 0.12f), 0.93f)
            else -> fromHsv(h, min(s, 0.62f), 0.15f)
        }
        val raised = when {
            black -> fromHsv(h, min(s, 0.45f), 0.14f)
            light -> fromHsv(h, min(s, 0.04f), 0.985f)
            else -> fromHsv(h, min(s, 0.52f), 0.25f)
        }
        var sat = s.coerceIn(0.5f, 0.8f)
        var value = if (light) 0.8f else 1f
        var accent = fromHsv(h, sat, value)
        // Azules y morados vivos son oscuros para el ojo: se aclaran (u oscurecen) hasta que destaquen.
        while (contrast(accent, raised) < 4.6f) {
            if (light) value -= 0.04f else sat -= 0.04f
            if (value <= 0.1f || sat <= 0f) break
            accent = fromHsv(h, sat, value)
        }
        val dark = fromHsv(h, 0.6f, 0.10f)
        val white = rgb(255f, 255f, 255f)
        return Scheme(room, raised, accent, if (contrast(accent, dark) >= contrast(accent, white)) dark else white)
    }

    /** Relación de contraste de WCAG, de 1 a 21. */
    fun contrast(a: Int, b: Int): Float {
        val x = luminance(a)
        val y = luminance(b)
        return (max(x, y) + 0.05f) / (min(x, y) + 0.05f)
    }

    private fun luminance(c: Int): Float {
        fun channel(v: Int): Float = (v / 255f).let { if (it <= 0.03928f) it / 12.92f else ((it + 0.055f) / 1.055f).pow(2.4f) }
        return 0.2126f * channel(c shr 16 and 255) + 0.7152f * channel(c shr 8 and 255) + 0.0722f * channel(c and 255)
    }

    private fun hsv(c: Int): FloatArray {
        val r = (c shr 16 and 255) / 255f
        val g = (c shr 8 and 255) / 255f
        val b = (c and 255) / 255f
        val hi = max(r, max(g, b))
        val d = hi - min(r, min(g, b))
        val h = when {
            d == 0f -> 0f
            hi == r -> 60f * (((g - b) / d) % 6f)
            hi == g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        return floatArrayOf(if (h < 0) h + 360f else h, if (hi == 0f) 0f else d / hi, hi)
    }

    private fun fromHsv(h: Float, s: Float, v: Float): Int {
        val c = v * s
        val x = c * (1 - abs((h / 60f) % 2f - 1))
        val m = v - c
        val (r, g, b) = when ((h / 60f).toInt() % 6) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return rgb((r + m) * 255, (g + m) * 255, (b + m) * 255)
    }

    private fun rgb(r: Float, g: Float, b: Float): Int =
        (255 shl 24) or (r.roundToInt().coerceIn(0, 255) shl 16) or (g.roundToInt().coerceIn(0, 255) shl 8) or b.roundToInt().coerceIn(0, 255)
}
