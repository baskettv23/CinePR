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

/** Lee directorios públicos de addons: objetos con «transportUrl» y «manifest», en una lista suelta o dentro de «addons». */
object SourceDirectory {
    // No todos los de adultos lo declaran.
    private val adult = Regex("""\b(nsfw|\w*porn\w*|pimp\w*|xxx|hentai|jav|hub18|erotic\w*|er[oó]tic\w*|sex|sexy|sexual\w*|adult content|adults? only|cat iii|onlyfans)\b|\b18\s?\+|\+18\b""", RegexOption.IGNORE_CASE)

    /** Junta varios directorios. El primero manda si un addon sale en más de uno. */
    fun merge(lists: List<List<DirectoryEntry>>): List<DirectoryEntry> {
        val known = KnownSources.list(false).map { it.source }
        val hosts = known.mapTo(HashSet()) { it.host }
        val names = known.mapTo(HashSet()) { it.name.lowercase() }
        return lists.flatten().filter { it.source.host !in hosts && it.source.name.trim().lowercase() !in names }.distinctBy { it.source.url }.distinctBy { it.source.name.trim().lowercase() }
            .sortedWith(compareBy<DirectoryEntry> { it.needsSetup }.thenBy { it.source.name.trim().lowercase() })
    }

    fun parse(text: String): List<DirectoryEntry> {
        val json = Network.json.parseToJsonElement(text)
        val root = json as? JsonArray ?: (json as? JsonObject)?.get("addons") as? JsonArray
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
        if (source.name.isBlank() || !watchable(manifest) || adult.containsMatchIn(source.name + " " + source.description)) return null
        val setup = hints?.str("configurationRequired") == "true"
        // Sin configurar, muchos no declaran aún sus listas: a esos no se les puede exigir que ya sirvan.
        if (!setup && !source.isUseful) return null
        return DirectoryEntry(source, manifest.str("logo")?.takeIf { it.startsWith("http") }, setup || hints?.str("configurable") == "true", setup)
    }

    /** Radios, canales y demás no tienen sitio en CinePR. */
    private fun watchable(m: JsonObject): Boolean = m.strings("types").orEmpty().let { it.isEmpty() || "movie" in it || "series" in it }
}
