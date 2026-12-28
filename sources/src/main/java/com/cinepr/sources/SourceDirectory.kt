package com.cinepr.sources

import com.cinepr.core.Network
import com.cinepr.core.UserFacingException
import com.cinepr.core.tr
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** Un addon publicado. [source] sale de su manifiesto, tal como lo dio el directorio. */
data class DirectoryEntry(
    val source: SourceConfig,
    val logo: String?,
    val configurable: Boolean,
    /** No funciona hasta rellenar su página: no se puede añadir tal cual. */
    val needsSetup: Boolean,
) {
    val setupUrl: String get() = AddonProtocol.baseUrl(source.url) + "/configure"
}

/** Lee el directorio público de addons: una lista de objetos con «transportUrl» y «manifest». */
object SourceDirectory {
    fun parse(text: String): List<DirectoryEntry> {
        val root = Network.json.parseToJsonElement(text) as? JsonArray
            ?: throw UserFacingException(tr("El directorio cambió de formato", "The directory changed its format"))
        return root.filterIsInstance<JsonObject>().mapNotNull(::entry).distinctBy { it.source.url }
            .sortedWith(compareBy<DirectoryEntry> { it.needsSetup }.thenBy { it.source.name.lowercase() })
    }

    private fun entry(e: JsonObject): DirectoryEntry? {
        val url = e.str("transportUrl")?.takeIf { it.startsWith("https://") || it.startsWith("http://") }?.takeIf { it.endsWith("/manifest.json") } ?: return null
        val manifest = e["manifest"] as? JsonObject ?: return null
        val hints = manifest["behaviorHints"] as? JsonObject
        if (hints?.str("adult") == "true") return null
        val source = runCatching { AddonProtocol.fromManifest(url, manifest) }.getOrNull() ?: return null
        if (source.name.isBlank() || !watchable(manifest)) return null
        val setup = hints?.str("configurationRequired") == "true"
        // Sin configurar, muchos no declaran aún sus listas: a esos no se les puede exigir que ya sirvan.
        if (!setup && !source.isUseful) return null
        return DirectoryEntry(source, manifest.str("logo")?.takeIf { it.startsWith("http") }, setup || hints?.str("configurable") == "true", setup)
    }

    /** Radios, canales y demás no tienen sitio en CinePR. */
    private fun watchable(m: JsonObject): Boolean = m.strings("types").orEmpty().let { it.isEmpty() || "movie" in it || "series" in it }
}
