package com.cinepr.sources.sports

import com.cinepr.core.Network
import com.cinepr.core.Outcome
import com.cinepr.core.SecureFile
import com.cinepr.core.SecureStore
import com.cinepr.core.UserFacingException
import com.cinepr.core.httpMessage
import com.cinepr.core.outcome
import com.cinepr.core.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.decodeToSequence
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** Lista del usuario: una dirección M3U, o servidor, usuario y clave (Xtream). */
@Serializable
data class ListConfig(val m3u: String = "", val server: String = "", val user: String = "", val pass: String = "") {
    val isEmpty: Boolean get() = m3u.isBlank() && server.isBlank()
}

@Serializable
data class SportsList(
    val channels: List<Channel> = emptyList(), val total: Int = 0, val updatedAt: Long = 0,
    /** Conexiones a la vez que admite la cuenta; 0 si no se sabe y -1 si aún no se preguntó. */
    val connections: Int = -1,
)

data class ListState(val configured: Boolean = false, val loading: Boolean = false, val list: SportsList = SportsList(), val error: String? = null)

@Serializable
internal data class XtreamLogin(@SerialName("user_info") val user: XtreamUser? = null)

@Serializable
internal data class XtreamUser(val auth: String = "0", val status: String = "", @SerialName("max_connections") val connections: String = "", @SerialName("allowed_output_formats") val formats: List<String> = emptyList())

@Serializable
internal data class XtreamCategory(@SerialName("category_id") val id: String = "", @SerialName("category_name") val name: String = "")

@Serializable
internal data class XtreamStream(
    val name: String = "",
    @SerialName("stream_id") val id: String = "",
    @SerialName("stream_icon") val icon: String? = null,
    @SerialName("category_id") val category: String? = null,
)

/** Los canales de deportes de la lista del usuario. Lo demás que traiga la lista se descarta al leerla. */
class SportsRepository(private val secure: SecureStore, client: OkHttpClient, private val cache: SecureFile) {
    // Un servidor de listas puede tardar minutos en preparar un archivo grande.
    private val http = client.newBuilder().readTimeout(120, TimeUnit.SECONDS).build()
    private val _state = MutableStateFlow(ListState(configured = !config().isEmpty))
    val state = _state.asStateFlow()
    private val lock = Mutex()
    private var opened = false

    fun config(): ListConfig = secure.get(SecureStore.Keys.SPORTS_LIST)
        ?.let { runCatching { Network.json.decodeFromString(ListConfig.serializer(), it) }.getOrNull() } ?: ListConfig()

    /** Lee lo guardado y, si tiene más de un día o se pide, vuelve a bajar la lista. */
    suspend fun open(force: Boolean = false) = lock.withLock {
        val config = config()
        if (config.isEmpty) {
            _state.value = ListState()
            return@withLock
        }
        if (!opened) {
            opened = true
            val saved = withContext(Dispatchers.IO) {
                cache.read()?.let { runCatching { Network.json.decodeFromString(SportsList.serializer(), it.decodeToString()) }.getOrNull() }
            }
            _state.value = ListState(configured = true, list = saved ?: SportsList())
        }
        val old = _state.value.list.let { System.currentTimeMillis() - it.updatedAt > DAY || it.connections < 0 }
        if (!force && !old) return@withLock
        _state.update { it.copy(configured = true, loading = true, error = null) }
        try {
            when (val r = outcome { load(config) }) {
                is Outcome.Ok -> keep(r.value)
                is Outcome.Err -> _state.update { it.copy(error = r.message) }
            }
        } finally {
            _state.update { it.copy(loading = false) }
        }
    }

    /** Prueba la lista y solo la guarda si funciona. */
    suspend fun save(config: ListConfig): Outcome<SportsList> = outcome {
        val list = load(config)
        lock.withLock {
            secure.put(SecureStore.Keys.SPORTS_LIST, Network.json.encodeToString(ListConfig.serializer(), config))
            opened = true
            keep(list)
        }
        list
    }

    suspend fun remove() = lock.withLock {
        secure.put(SecureStore.Keys.SPORTS_LIST, null)
        withContext(Dispatchers.IO) { cache.delete() }
        _state.value = ListState()
    }

    /** La lista llegó de otro equipo: hay que bajarla otra vez. */
    suspend fun imported() {
        lock.withLock {
            withContext(Dispatchers.IO) { cache.delete() }
            opened = false
            _state.value = ListState(configured = !config().isEmpty)
        }
    }

    private suspend fun keep(list: SportsList) {
        _state.value = ListState(configured = true, list = list)
        withContext(Dispatchers.IO) { cache.write(Network.json.encodeToString(SportsList.serializer(), list).toByteArray()) }
    }

    private suspend fun load(config: ListConfig): SportsList = withContext(Dispatchers.IO) {
        val account = Xtream.account(config)
        val list = if (config.server.isNotBlank()) {
            xtream(account ?: throw UserFacingException(tr("Revisa el servidor, el usuario y la clave", "Check the server, user and password")))
        } else if (account != null) {
            // La misma cuenta, pedida solo por canales en vivo: así no se bajan películas ni series.
            try {
                xtream(account)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                m3u(config.m3u)
            }
        } else {
            m3u(config.m3u)
        }
        if (list.total == 0) throw UserFacingException(tr("Ahí no hay ninguna lista M3U", "There's no M3U list there"))
        if (list.channels.none { !it.network }) {
            throw UserFacingException(tr("La lista funciona, pero no encontré canales de deportes entre los ${list.total} que trae", "The list works, but none of its ${list.total} entries look like sports"))
        }
        list
    }

    private fun call(url: HttpUrl): Response {
        val r = http.newCall(Request.Builder().url(url).header("User-Agent", "CinePR").build()).execute()
        if (!r.isSuccessful) {
            r.close()
            throw UserFacingException(httpMessage(r.code))
        }
        return r
    }

    private suspend fun m3u(address: String): SportsList {
        val url = address.trim().toHttpUrlOrNull() ?: throw UserFacingException(tr("La dirección no es válida", "The address isn't valid"))
        return call(url).use { r ->
            val source = r.body?.source() ?: return SportsList()
            sift(M3u.parse(generateSequence { source.readUtf8Line() }))
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun xtream(a: XtreamAccount): SportsList {
        fun text(url: HttpUrl) = call(url).use { it.body?.string().orEmpty() }
        val user = Network.json.decodeFromString(XtreamLogin.serializer(), text(a.api(null))).user
        if (user == null || user.auth != "1") throw UserFacingException(tr("El servidor no acepta ese usuario o clave", "The server refused that user or password"))
        if (user.status.isNotEmpty() && !user.status.equals("Active", true)) {
            throw UserFacingException(tr("Tu cuenta de la lista no está activa (${user.status})", "Your list account isn't active (${user.status})"))
        }
        val groups = Network.json.decodeFromString(ListSerializer(XtreamCategory.serializer()), text(a.api("get_live_categories"))).associate { it.id to it.name }
        val extension = if ("m3u8" in user.formats) "m3u8" else "ts"
        return call(a.api("get_live_streams")).use { r ->
            val body = r.body ?: return SportsList()
            sift(
                Network.json.decodeToSequence(body.byteStream(), XtreamStream.serializer()).filter { it.id.isNotEmpty() }.map { s ->
                    RawChannel(s.name, a.live(s.id, extension), groups[s.category].orEmpty(), s.icon?.takeIf { it.startsWith("http") })
                },
            ).copy(connections = user.connections.toIntOrNull() ?: 0)
        }
    }

    private suspend fun sift(all: Sequence<RawChannel>): SportsList {
        val context = coroutineContext
        val seen = HashSet<String>()
        val out = mutableListOf<Channel>()
        var total = 0
        for (raw in all) {
            if (++total % 500 == 0) context.ensureActive()
            if (out.size >= MAX) continue
            SportsFilter.pick(raw)?.let { if (seen.add(it.url)) out += it }
        }
        return SportsList(out, total, System.currentTimeMillis(), connections = 0)
    }

    private companion object {
        const val DAY = 24 * 3_600_000L
        const val MAX = 15_000
    }
}

data class XtreamAccount(val base: HttpUrl, val user: String, val pass: String) {
    fun api(action: String?): HttpUrl = base.newBuilder().addPathSegment("player_api.php")
        .addQueryParameter("username", user).addQueryParameter("password", pass)
        .apply { if (action != null) addQueryParameter("action", action) }.build()

    fun live(id: String, extension: String): String = base.newBuilder()
        .addPathSegment("live").addPathSegment(user).addPathSegment(pass).addPathSegment("$id.$extension").build().toString()
}

object Xtream {
    private val stream = Regex("""^(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/(\d+)(\.ts|\.m3u8)?$""")

    /** Estos servidores dan cada canal en dos formatos, seguido (.ts) y por trozos (.m3u8); null si no parece de uno. */
    fun otherFormat(url: String): String? = stream.matchEntire(url)?.destructured?.let { (host, user, pass, id, ext) ->
        "$host/live/$user/$pass/$id" + if (ext == ".m3u8") ".ts" else ".m3u8"
    }

    /** La cuenta que hay en los datos, o null si es una lista M3U corriente. */
    fun account(c: ListConfig): XtreamAccount? {
        if (c.server.isNotBlank()) {
            val text = c.server.trim().trimEnd('/')
            val base = (if ("://" in text) text else "http://$text").toHttpUrlOrNull() ?: return null
            if (c.user.isBlank() || c.pass.isBlank()) return null
            return XtreamAccount(base.newBuilder().query(null).fragment(null).build(), c.user.trim(), c.pass.trim())
        }
        val url = c.m3u.trim().toHttpUrlOrNull() ?: return null
        if (url.pathSegments.last() != "get.php") return null
        val user = url.queryParameter("username") ?: return null
        val pass = url.queryParameter("password") ?: return null
        return XtreamAccount(url.newBuilder().query(null).fragment(null).removePathSegment(url.pathSize - 1).build(), user, pass)
    }
}
