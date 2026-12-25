package com.cinepr.debrid

import com.cinepr.core.Network
import com.cinepr.core.Outcome
import com.cinepr.core.SecureStore
import com.cinepr.core.UserFacingException
import com.cinepr.core.friendlyMessage
import com.cinepr.core.outcome
import com.cinepr.core.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Query

@Serializable
internal data class TbResponse<T>(
    val success: Boolean = false,
    val detail: String? = null,
    val error: String? = null,
    val data: T? = null,
)

@Serializable
internal data class TbStatus(val detail: String? = null, val error: String? = null)

@Serializable
internal data class TbUser(
    val email: String = "",
    val plan: Int = 0,
    @SerialName("premium_expires_at") val expires: String? = null,
)

@Serializable
internal data class TbFile(
    val id: Long,
    val name: String = "",
    @SerialName("short_name") val shortName: String? = null,
    val size: Long = 0,
)

@Serializable
internal data class TbTorrent(
    val id: Long,
    val name: String = "",
    val size: Long = 0,
    /** Entre 0 y 1. */
    val progress: Double = 0.0,
    @SerialName("download_finished") val finished: Boolean = false,
    @SerialName("download_present") val present: Boolean = false,
    val files: List<TbFile> = emptyList(),
) {
    val ready: Boolean get() = finished && present
}

@Serializable
internal data class TbCreated(@SerialName("torrent_id") val torrentId: Long? = null)

@Serializable
internal data class TbControl(@SerialName("torrent_id") val torrentId: Long, val operation: String)

/** https://api-docs.torbox.app/ (límite documentado: 300 peticiones por minuto y token). */
internal interface TbApi {
    @GET("user/me")
    suspend fun me(): TbResponse<TbUser>

    @GET("torrents/mylist")
    suspend fun list(@Query("bypass_cache") fresh: Boolean = true): TbResponse<List<TbTorrent>>

    /** Con "id" la API devuelve un objeto en vez de una lista. */
    @GET("torrents/mylist")
    suspend fun one(@Query("id") id: Long, @Query("bypass_cache") fresh: Boolean = true): TbResponse<TbTorrent>

    @Multipart
    @POST("torrents/createtorrent")
    suspend fun create(@Part("magnet") magnet: RequestBody, @Part("allow_zip") allowZip: RequestBody, @Part("add_only_if_cached") onlyCached: RequestBody): TbResponse<TbCreated>

    /** Con format=list la respuesta es una lista de los que están en caché, o null si no hay ninguno. */
    @GET("torrents/checkcached")
    suspend fun cached(@Query("hash") hashes: String, @Query("format") format: String = "list"): TbResponse<JsonElement>

    /** Este endpoint exige la clave en la URL; la cabecera no le sirve. */
    @GET("torrents/requestdl")
    suspend fun link(@Query("token") token: String, @Query("torrent_id") torrentId: Long, @Query("file_id") fileId: Long): TbResponse<String>

    @POST("torrents/controltorrent")
    suspend fun control(@Body body: TbControl): TbResponse<JsonElement>
}

/** Admite las dos formas de la respuesta: lista de objetos con "hash", u objeto cuyas claves son los hashes. */
internal fun cachedHashes(data: JsonElement?): Set<String> = when (data) {
    is JsonArray -> data.mapNotNull { ((it as? JsonObject)?.get("hash") as? JsonPrimitive)?.contentOrNull?.lowercase() }.toSet()
    is JsonObject -> data.keys.map { it.lowercase() }.toSet()
    else -> emptySet()
}

class TorBox(private val secure: SecureStore, client: OkHttpClient, url: String = URL) : DebridService {
    override val id = "torbox"
    override val name = "TorBox"

    private val api = Network.retrofit(
        url,
        client.newBuilder().addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer ${key()}").build())
        }.build(),
    ).create(TbApi::class.java)

    companion object {
        const val URL = "https://api.torbox.app/v1/api/"
    }

    private fun key() = secure.get(SecureStore.Keys.TORBOX).orEmpty()

    override fun isConfigured() = key().isNotBlank()

    override suspend fun connect(token: String): Outcome<DebridAccount> {
        secure.put(SecureStore.Keys.TORBOX, token.trim())
        return account().also { if (it is Outcome.Err) disconnect() }
    }

    override suspend fun account(): Outcome<DebridAccount> = call {
        val u = api.me().orThrow()
        val plan = when (u.plan) {
            0 -> tr("Gratis", "Free")
            1 -> "Essential"
            2 -> "Pro"
            3 -> "Standard"
            else -> "Plan ${u.plan}"
        }
        DebridAccount(u.email, plan, u.expires?.take(10))
    }

    override fun disconnect() = secure.put(SecureStore.Keys.TORBOX, null)

    override fun resolve(magnet: String, hint: FileHint, onlyReady: Boolean): Flow<ResolveState> = flow {
        emit(ResolveState.Working(tr("Enviando a TorBox", "Sending to TorBox")))
        val text = "text/plain".toMediaType()
        // allow_zip=false: con torrents de muchos archivos TorBox los comprimiría y no se podrían reproducir.
        val id = api.create(magnet.toRequestBody(text), "false".toRequestBody(text), onlyReady.toString().toRequestBody(text)).orThrow().torrentId
            ?: throw UserFacingException(tr("TorBox puso el torrent en cola. Míralo más tarde en la Bóveda", "TorBox queued the torrent. Check the Vault later"))
        var attempt = 0
        while (true) {
            val t = api.one(id).orThrow()
            if (t.ready) {
                val file = FilePicker.pick(t.files, hint, { it.name }, { it.size })
                    ?: throw UserFacingException(tr("El torrent no tiene ningún vídeo", "The torrent has no video files"))
                emit(ResolveState.Ready(api.link(key(), id, file.id).orThrow(), file.shortName ?: file.name.substringAfterLast('/')))
                return@flow
            }
            if (onlyReady && attempt >= 3) throw UserFacingException(tr("Todavía no está listo en TorBox", "Not ready yet at TorBox"))
            emit(ResolveState.Working(tr("Descargando en TorBox", "Downloading at TorBox"), t.progress.toFloat().coerceIn(0f, 1f)))
            // Lo que ya está en su caché aparece en un par de segundos; después basta con preguntar cada 10 s.
            delay(if (attempt++ < 3) 2_000L else 10_000L)
        }
    }.catch { emit(ResolveState.Failed(describe(it))) }.flowOn(Dispatchers.IO)

    override suspend fun ready(hashes: List<String>): Set<String> {
        val out = mutableSetOf<String>()
        // El límite documentado es de unos 100 hashes por petición.
        for (chunk in hashes.distinct().chunked(80)) {
            val r = call { api.cached(chunk.joinToString(",")) }
            out += cachedHashes((r as? Outcome.Ok)?.value?.data)
        }
        return out
    }

    override suspend fun cloud(): Outcome<List<CloudItem>> = call {
        val r = api.list()
        if (!r.success) throw UserFacingException(explain(r.error, r.detail))
        r.data.orEmpty().map { CloudItem(it.id.toString(), it.name, it.progress.toFloat(), it.ready, it.size) }
    }

    override suspend fun files(itemId: String): Outcome<List<CloudFile>> = call {
        api.one(itemId.toLong()).orThrow().files.filter { FilePicker.isVideo(it.name) }
            .map { CloudFile(it.id.toString(), it.shortName ?: it.name.substringAfterLast('/'), it.size) }
    }

    override suspend fun link(itemId: String, fileId: String): Outcome<String> = call {
        api.link(key(), itemId.toLong(), fileId.toLong()).orThrow()
    }

    override suspend fun delete(itemId: String): Outcome<Unit> = call {
        val r = api.control(TbControl(itemId.toLong(), "delete"))
        if (!r.success) throw UserFacingException(explain(r.error, r.detail))
    }

    private fun <T> TbResponse<T>.orThrow(): T {
        val value = data
        if (!success || value == null) throw UserFacingException(explain(error, detail))
        return value
    }

    private suspend fun <T> call(block: suspend () -> T): Outcome<T> = outcome {
        try {
            block()
        } catch (e: HttpException) {
            throw UserFacingException(describe(e))
        }
    }

    private fun describe(e: Throwable): String {
        if (e !is HttpException) return friendlyMessage(e)
        val body = runCatching {
            Network.json.decodeFromString(TbStatus.serializer(), e.response()?.errorBody()?.string().orEmpty())
        }.getOrNull()
        return if (body == null || (body.error == null && body.detail == null)) friendlyMessage(e) else explain(body.error, body.detail)
    }

    private fun explain(error: String?, detail: String?): String = when (error) {
        "BAD_TOKEN", "NO_AUTH", "AUTH_ERROR" -> tr("La clave de TorBox no es válida", "The TorBox key isn't valid")
        "ACTIVE_LIMIT" -> tr("Hay demasiadas descargas activas en TorBox", "Too many active downloads at TorBox")
        "MONTHLY_LIMIT", "COOLDOWN_LIMIT" -> tr("Llegaste al límite de tu plan de TorBox", "You've reached your TorBox plan limit")
        "PLAN_RESTRICTED_FEATURE" -> tr("Tu plan de TorBox no incluye esto", "Your TorBox plan doesn't include this")
        "DOWNLOAD_TOO_LARGE" -> tr("El torrent supera el tamaño de tu plan de TorBox", "The torrent is larger than your TorBox plan allows")
        else -> detail ?: error ?: tr("TorBox no devolvió datos", "TorBox returned no data")
    }
}
