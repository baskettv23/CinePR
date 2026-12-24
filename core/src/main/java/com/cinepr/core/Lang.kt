package com.cinepr.core

/**
 * Idioma de la interfaz. Los textos van junto a su traducción con [tr] en lugar de en strings.xml
 * porque también los módulos sin interfaz (debrid, fuentes, actualizador) producen mensajes
 * visibles y no tienen acceso a un Context con el idioma elegido.
 */
object Lang {
    /** Código que se envía a TMDb: "es-MX", "es-ES" o "en-US". */
    @Volatile
    var tag: String = "es-MX"

    val isEnglish: Boolean get() = tag.startsWith("en")
}

fun tr(es: String, en: String): String = if (Lang.isEnglish) en else es
