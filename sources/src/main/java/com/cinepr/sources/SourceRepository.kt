package com.cinepr.sources

import com.cinepr.core.Network
import com.cinepr.core.Outcome
import com.cinepr.core.SecureStore
import com.cinepr.core.UserFacingException
import com.cinepr.core.friendlyMessage
import com.cinepr.core.outcome
import com.cinepr.core.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

data class SourceCheck(val source: SourceConfig, val error: String?)

/** Alta, baja, orden y consulta de las fuentes del usuario. CinePR no trae ninguna instalada. */
class SourceRepository(private val secure: SecureStore, client: OkHttpClient, private val directoryUrls: List<String>) {
    private val http = client.newBuilder().callTimeout(45, TimeUnit.SECONDS).build()
    private val state = MutableStateFlow(load())
    val sources: StateFlow<List<SourceConfig>> = state.asStateFlow()

    /** Descarga la URL, detecta de qué tipo de fuente se trata y la añade activada. */
    suspend fun add(rawUrl: String): Outcome<SourceConfig> = outcome {
        val url = normalizeUrl(rawUrl)
        if (state.value.any { it.url == url }) throw UserFacingException(tr("Esa fuente ya está añadida", "That source is already added"))
        val config = fetch(url)
        save(state.value + config)
        config
    }

    /** Addons publicados en los directorios de la comunidad de Stremio. Basta con que responda uno. */
    suspend fun directory(): Outcome<List<DirectoryEntry>> = withContext(Dispatchers.Default) { // son cientos: fuera del hilo de la pantalla
        outcome {
            val answers = coroutineScope { directoryUrls.map { async { outcome { SourceDirectory.parse(Network.getText(http, it)) } } }.awaitAll() }
            val lists = answers.filterIsInstance<Outcome.Ok<List<DirectoryEntry>>>().map { it.value }
            if (lists.isEmpty()) throw UserFacingException((answers.first() as Outcome.Err).message)
            SourceDirectory.merge(lists)
        }
    }

    fun setEnabled(url: String, enabled: Boolean) = save(state.value.map { if (it.url == url) it.copy(enabled = enabled) else it })

    fun remove(url: String) = save(state.value.filter { it.url != url })

    /** Sube o baja una fuente. La posición es su prioridad al ordenar y al quitar repetidos. */
    fun move(url: String, delta: Int) {
        val list = state.value.toMutableList()
        val from = list.indexOfFirst { it.url == url }
        val to = from + delta
        if (from < 0 || to !in list.indices) return
        list.add(to, list.removeAt(from))
        save(list)
    }

    /** Vuelve a leer todos los manifiestos y conserva el estado activado/desactivado y el orden. */
    suspend fun refreshAll(): List<SourceCheck> {
        val checks = coroutineScope {
            state.value.map { old ->
                async {
                    when (val r = outcome { fetch(old.url) }) {
                        is Outcome.Ok -> SourceCheck(r.value, null)
                        is Outcome.Err -> SourceCheck(old, r.message)
                    }
                }
            }.awaitAll()
        }
        // Se parte de la lista actual por si el usuario borró o cambió algo mientras tanto.
        val fresh = checks.associate { it.source.url to it.source }
        save(state.value.map { now -> fresh[now.url]?.copy(enabled = now.enabled) ?: now })
        return checks
    }

    /** Pregunta a todas las fuentes activas a la vez y emite cada respuesta en cuanto llega. */
    fun streams(query: StreamQuery): Flow<SourceBatch> = channelFlow {
        state.value.forEachIndexed { index, source ->
            if (source.enabled && source.canPlay) {
                launch {
                    val batch = try {
                        SourceBatch(source, request(source, index, query))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        SourceBatch(source, emptyList(), friendlyMessage(e))
                    }
                    send(batch)
                }
            }
        }
    }

    /** Títulos de una lista a partir de la posición [skip]. */
    suspend fun catalog(source: SourceConfig, catalog: AddonCatalog, skip: Int = 0): Outcome<List<CatalogItem>> = outcome {
        AddonProtocol.parseCatalog(Network.getText(http, AddonProtocol.catalogUrl(source, catalog, skip)), catalog.mediaType)
    }

    private suspend fun request(source: SourceConfig, priority: Int, q: StreamQuery): List<StreamItem> {
        if (source.types.isNotEmpty() && q.type.addonType !in source.types) return emptyList()
        val spec = source.plugin
        if (spec != null) {
            val url = PluginEngine.requestUrl(spec, q) ?: return emptyList()
            return PluginEngine.parse(spec, Network.getText(http, url, spec.headers), source.name, priority)
        }
        val id = AddonProtocol.streamId(source, q) ?: return emptyList()
        val url = "${AddonProtocol.baseUrl(source.url)}/stream/${q.type.addonType}/$id.json"
        return AddonProtocol.parse(Network.getText(http, url), source, priority)
    }

    private suspend fun fetch(url: String): SourceConfig {
        val root = Network.json.parseToJsonElement(Network.getText(http, url)) as? JsonObject
            ?: throw UserFacingException(tr("Esa URL no es un manifiesto", "That URL is not a manifest"))
        val config = detect(url, root)
        return if (config.kind == SourceKind.CLOUDSTREAM) config.copy(extensions = fetchExtensions(root)) else config
    }

    private suspend fun fetchExtensions(repo: JsonObject): List<CloudstreamExtension> {
        val out = mutableListOf<CloudstreamExtension>()
        for (listUrl in repo.strings("pluginLists").orEmpty()) {
            val list = Network.json.parseToJsonElement(Network.getText(http, listUrl)) as? JsonArray ?: continue
            for (p in list.filterIsInstance<JsonObject>()) {
                out += CloudstreamExtension(
                    name = p.str("name") ?: continue,
                    description = p.str("description").orEmpty(),
                    language = p.str("language").orEmpty(),
                    types = p.strings("tvTypes").orEmpty(),
                    status = (p["status"] as? JsonPrimitive)?.intOrNull ?: 1,
                )
            }
        }
        return out
    }

    /** Copia de las fuentes para pasarlas a otro equipo. */
    fun export(): String = Network.json.encodeToString(serializer, state.value)

    fun merge(exported: String) {
        val other = runCatching { Network.json.decodeFromString(serializer, exported) }.getOrDefault(emptyList())
        save((state.value + other).distinctBy { it.url })
    }

    private fun save(list: List<SourceConfig>) {
        state.value = list
        secure.put(SecureStore.Keys.SOURCES, Network.json.encodeToString(serializer, list))
    }

    private fun load(): List<SourceConfig> = runCatching {
        secure.get(SecureStore.Keys.SOURCES)?.let { Network.json.decodeFromString(serializer, it) }
    }.getOrNull().orEmpty()

    companion object {
        private val serializer = ListSerializer(SourceConfig.serializer())

        /** Acepta enlaces stremio:// y cloudstreamrepo://, que son https con otro nombre. */
        fun normalizeUrl(raw: String): String {
            val text = raw.trim()
            val url = when {
                text.startsWith("stremio://") -> "https://" + text.removePrefix("stremio://")
                text.startsWith("cloudstreamrepo://") ->
                    text.removePrefix("cloudstreamrepo://").let { if (it.startsWith("http")) it else "https://$it" }
                else -> text
            }
            if (!url.startsWith("https://") && !url.startsWith("http://")) {
                throw UserFacingException(tr("Pega una URL completa, empezando por https://", "Paste a full URL starting with https://"))
            }
            return url
        }

        /** Decide el tipo de fuente por los campos del JSON, no por la forma de la URL. */
        fun detect(url: String, root: JsonObject): SourceConfig = when {
            "cinepr" in root -> {
                val spec = Network.json.decodeFromJsonElement(PluginSpec.serializer(), root)
                if (spec.cinepr != 1) {
                    throw UserFacingException(tr("Este plugin necesita una versión más nueva de CinePR", "This plugin needs a newer version of CinePR"))
                }
                SourceConfig(
                    url = url,
                    kind = SourceKind.PLUGIN,
                    name = spec.name,
                    description = spec.description,
                    version = spec.version,
                    types = listOfNotNull("movie".takeIf { spec.movie != null }, "series".takeIf { spec.series != null }),
                    plugin = spec,
                )
            }
            "pluginLists" in root -> SourceConfig(
                url = url,
                kind = SourceKind.CLOUDSTREAM,
                name = root.str("name") ?: "Cloudstream",
                description = root.str("description").orEmpty(),
                version = (root["manifestVersion"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                hasStreams = false,
            )
            "resources" in root -> AddonProtocol.fromManifest(url, root)
            else -> throw UserFacingException(
                tr("No es un addon, un plugin de CinePR ni un repositorio de Cloudstream", "Not an addon, a CinePR plugin or a Cloudstream repository"),
            )
        }
    }
}
