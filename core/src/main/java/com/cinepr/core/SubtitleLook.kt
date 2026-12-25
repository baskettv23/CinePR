package com.cinepr.core

/** Opciones de aspecto de los subtítulos. En los ajustes se guarda la posición en cada lista. */
object SubtitleLook {
    val sizes: List<Pair<Float, String>>
        get() = listOf(
            0.75f to tr("Pequeño", "Small"), 1f to tr("Normal", "Normal"), 1.3f to tr("Grande", "Large"),
            1.65f to tr("Muy grande", "Very large"), 2f to tr("Enorme", "Huge"),
        )

    /** ARGB. */
    val colors: List<Pair<Long, String>>
        get() = listOf(
            0xFFFFFFFF to tr("Blanco", "White"), 0xFFFFE14D to tr("Amarillo", "Yellow"),
            0xFF7FE3FF to tr("Celeste", "Light blue"), 0xFF8CF29A to tr("Verde", "Green"),
        )

    /** ARGB de la caja de detrás. Sin caja, las letras llevan contorno negro. */
    val backgrounds: List<Pair<Long, String>>
        get() = listOf(
            0x00000000L to tr("Solo contorno", "Outline only"), 0x99000000 to tr("Suave", "Soft"), 0xFF000000 to tr("Negro", "Black"),
        )

    /** "0 s", "+0.5 s" o "-1.25 s". */
    fun offsetText(ms: Long): String {
        if (ms == 0L) return "0 s"
        val number = "%.2f".format(java.util.Locale.US, kotlin.math.abs(ms) / 1000.0).trimEnd('0').trimEnd('.')
        return (if (ms > 0) "+" else "-") + number + " s"
    }
}
