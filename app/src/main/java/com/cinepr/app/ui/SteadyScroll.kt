package com.cinepr.app.ui

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec

/**
 * Cómo se mueve una lista cuando el mando cambia de elemento. En una TV, Compose lleva siempre lo
 * enfocado a la misma altura y la pantalla salta en cada pulsación. Aquí la lista se queda quieta
 * mientras el elemento se vea entero, y si no, avanza lo justo y despacio.
 */
@OptIn(ExperimentalFoundationApi::class)
object SteadyScroll : BringIntoViewSpec {
    @Suppress("OVERRIDE_DEPRECATION")
    override val scrollAnimationSpec: AnimationSpec<Float> = tween(280, easing = FastOutSlowInEasing)

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        // Margen para que quepan el borde y el crecimiento del elemento enfocado.
        val margin = (containerSize * 0.04f).coerceAtMost(((containerSize - size) / 2).coerceAtLeast(0f))
        val before = offset - margin
        val after = offset + size + margin - containerSize
        return when {
            before < 0 && after > 0 -> 0f
            before < 0 -> before
            after > 0 -> minOf(before, after)
            else -> 0f
        }
    }
}
