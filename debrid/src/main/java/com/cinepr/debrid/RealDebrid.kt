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
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.HttpException
import retrofit2.Response
import retrofit2.http.DELETE
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

@Serializable
internal data class RdUser(val username: String = "", val type: String = "", val expiration: String? = null)

@Serializable
internal data class RdAdded(val id: String)

@Serializable
internal data class RdFile(val id: Int, val path: String = "", val bytes: Long = 0, val selected: Int = 0)

@Serializable
internal data class RdTorrent(
    val id: String,
    val filename: String = "",
    val hash: String = "",
    val bytes: Long = 0,
    /** Entre 0 y 100. */
    val progress: Double = 0.0,
    val status: String = "",
    val files: List<RdFile> = emptyList(),
    val links: List<String> = emptyList(),
)

@Serializable
internal data class RdLink(val download: String = "", val filename: String = "")

@Serializable
internal data class RdError(val error: String = "", @SerialName("error_code") val code: Int? = null)

@Serializable
data class RdDeviceCode(
    @SerialName("device_code") val deviceCode: String,
    @SerialName("user_code") val userCode: String,
    val interval: Int = 5,
    @SerialName("expires_in") val expiresIn: Int = 600,
    @SerialName("verification_url") val verificationUrl: String = "https://real-debrid.com/device",
)

@Serializable
internal data class RdCredentials(
    @SerialName("client_id") val clientId: String? = null,
    @SerialName("client_secret") val clientSecret: String? = null,
)

@Serializable
internal data class RdToken(
    @SerialName("access_token") val accessToken: String,
    @SerialName("expires_in") val expiresIn: Long = 3600,
    @SerialName("refresh_token") val refreshToken: String? = null,
)

/** https://api.real-debrid.com/ (límite documentado: 250 peticiones por minuto). */
internal interface RdApi {
    @GET("rest/1.0/user")
    suspend fun user(): RdUser

    @GET("rest/1.0/torrents")
    suspend fun torrents(@Query("limit") limit: Int = 100): Response<List<RdTorrent>>

    @GET("rest/1.0/torrents/info/{id}")
    suspend fun info(@Path("id") id: String): RdTorrent

    @FormUrlEncoded
    @POST("rest/1.0/torrents/addMagnet")
    suspend fun addMagnet(@Field("magnet") magnet: String): RdAdded

    @FormUrlEncoded
    @POST("rest/1.0/torrents/selectFiles/{id}")
    suspend fun selectFiles(@Path("id") id: String, @Field("files") files: String): Response<Unit>

    @DELETE("rest/1.0/torrents/delete/{id}")
    suspend fun delete(@Path("id") id: String): Response<Unit>

    @FormUrlEncoded
    @POST("rest/1.0/unrestrict/link")
    suspend fun unrestrict(@Field("link") link: String): RdLink
}

internal interface RdOAuthApi {
    @GET("oauth/v2/device/code")
    suspend fun deviceCode(@Query("client_id") clientId: String, @Query("new_credentials") newCredentials: String = "yes"): RdDeviceCode

    @GET("oauth/v2/device/credentials")
    suspend fun credentials(@Query("client_id") clientId: String, @Query("code") deviceCode: String): RdCredentials

    @FormUrlEncoded
    @POST("oauth/v2/token")
    suspend fun token(
        @Field("client_id") clientId: String,
        @Field("client_secret") clientSecret: String,
        @Field("code") code: String,
        @Field("grant_type") grantType: String = DEVICE_GRANT,
    ): RdToken
}

private const val BASE = "https://api.real-debrid.com/"
private const val DEVICE_GRANT = "http://oauth.net/grant_type/device/1.0"

/** client_id que Real-Debrid publica en su documentación para aplicaciones de código abierto. No es un secreto. */
private const val OPEN_SOURCE_CLIENT_ID = "X245A4XAIBGVM"

class RealDebrid(private val secure: SecureStore, private val client: OkHttpClient) : DebridService {
    override val id = "realdebrid"
    override val name = "Real-Debrid"

    private val refreshLock = Any()
    private val oauth = Network.retrofit(BASE, client).create(RdOAuthApi::class.java)

    private val api = Network.retrofit(
        BASE,
        client.newBuilder().addInterceptor { chain ->
            if (expiresSoon()) refreshToken(token())
            val used = token()
            val response = chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer $used").build())
            if (response.code == 401 && refreshToken(used)) {
                response.close()
                chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer ${token()}").build())
            } else {
                response
            }
        }.build(),
    ).create(RdApi::class.java)

    private fun token() = secure.get(SecureStore.Keys.RD_ACCESS).orEmpty()

    override fun isConfigured() = token().isNotBlank()

    override suspend fun connect(token: String): Outcome<DebridAccount> {
        disconnect()
        secure.put(SecureStore.Keys.RD_ACCESS, token.trim())
        return account().also { if (it is Outcome.Err) disconnect() }
    }

    override suspend fun account(): Outcome<DebridAccount> = call {
        val u = api.user()
        DebridAccount(u.username, if (u.type == "premium") "Premium" else tr("Gratis", "Free"), u.expiration?.take(10))
    }

    override fun disconnect() {
        listOf(
            SecureStore.Keys.RD_ACCESS, SecureStore.Keys.RD_REFRESH, SecureStore.Keys.RD_CLIENT_ID,
            SecureStore.Keys.RD_CLIENT_SECRET, SecureStore.Keys.RD_EXPIRES_AT,
        ).forEach { secure.put(it, null) }
    }

    // ---------- Conexión por código (OAuth para dispositivos) ----------

    suspend fun startDeviceLogin(): Outcome<RdDeviceCode> = call { oauth.deviceCode(OPEN_SOURCE_CLIENT_ID) }

    /** Espera a que el usuario apruebe el código en real-debrid.com/device. */
    suspend fun finishDeviceLogin(code: RdDeviceCode): Outcome<DebridAccount> {
        val login = call {
            val (clientId, clientSecret) = waitForApproval(code)
            val token = oauth.token(clientId, clientSecret, code.deviceCode)
            disconnect()
            secure.put(SecureStore.Keys.RD_CLIENT_ID, clientId)
            secure.put(SecureStore.Keys.RD_CLIENT_SECRET, clientSecret)
            store(token)
        }
        return when (login) {
            is Outcome.Ok -> account()
            is Outcome.Err -> login
        }
    }

    private suspend fun waitForApproval(code: RdDeviceCode): Pair<String, String> {
        val deadline = System.currentTimeMillis() + code.expiresIn * 1000L
        while (System.currentTimeMillis() < deadline) {
            delay(code.interval.coerceAtLeast(5) * 1000L)
            try {
                val c = oauth.credentials(OPEN_SOURCE_CLIENT_ID, code.deviceCode)
                val clientId = c.clientId
                val clientSecret = c.clientSecret
                if (clientId != null && clientSecret != null) return clientId to clientSecret
            } catch (e: HttpException) {
                // Mientras no se aprueba, la API responde con error: se sigue esperando.
            }
        }
        throw UserFacingException(tr("El código caducó. Pide otro", "The code expired. Request a new one"))
    }

    private fun store(t: RdToken) {
        secure.put(SecureStore.Keys.RD_ACCESS, t.accessToken)
        t.refreshToken?.let { secure.put(SecureStore.Keys.RD_REFRESH, it) }
        secure.put(SecureStore.Keys.RD_EXPIRES_AT, (System.currentTimeMillis() + t.expiresIn * 1000).toString())
    }

    private fun expiresSoon(): Boolean {
        val at = secure.get(SecureStore.Keys.RD_EXPIRES_AT)?.toLongOrNull() ?: return false
        return System.currentTimeMillis() > at - 60_000
    }

    /**
     * Renueva el token OAuth y devuelve si ahora hay uno distinto de [old]. Si otro hilo ya lo
     * renovó, no lo repite. Con un token pegado a mano no hay nada que renovar: devuelve false.
     */
    private fun refreshToken(old: String): Boolean = synchronized(refreshLock) {
        if (old != token()) return@synchronized true
        val clientId = secure.get(SecureStore.Keys.RD_CLIENT_ID)
        val clientSecret = secure.get(SecureStore.Keys.RD_CLIENT_SECRET)
        val refresh = secure.get(SecureStore.Keys.RD_REFRESH)
        if (clientId == null || clientSecret == null || refresh == null) return@synchronized false
        runCatching {
            val body = FormBody.Builder()
                .add("client_id", clientId)
                .add("client_secret", clientSecret)
                .add("code", refresh)
                .add("grant_type", DEVICE_GRANT)
                .build()
            client.newCall(Request.Builder().url(BASE + "oauth/v2/token").post(body).build()).execute().use { r ->
                if (r.isSuccessful) store(Network.json.decodeFromString(RdToken.serializer(), r.body?.string().orEmpty()))
                r.isSuccessful
            }
        }.getOrDefault(false)
    }

    // ---------- Torrents ----------

    override fun resolve(magnet: String, hint: FileHint, onlyReady: Boolean): Flow<ResolveState> = flow {
        emit(ResolveState.Working(tr("Enviando a Real-Debrid", "Sending to Real-Debrid")))
        var addedId: String? = null
        var torrent = existing(magnet, hint) ?: api.addMagnet(magnet).id.let { addedId = it; api.info(it) }
        var wait = 1_000L
        var polls = 0
        while (true) {
            when (torrent.status) {
                "waiting_files_selection" -> {
                    val file = FilePicker.pick(torrent.files, hint, { it.path }, { it.bytes })
                        ?: throw UserFacingException(tr("El torrent no tiene ningún vídeo", "The torrent has no video files"))
                    // 202 significa "ya estaba hecho", que también es válido.
                    api.selectFiles(torrent.id, file.id.toString()).orThrow()
                }
                "downloaded" -> {
                    val direct = api.unrestrict(linkFor(torrent, hint))
                    emit(ResolveState.Ready(direct.download, direct.filename))
                    return@flow
                }
                "magnet_error", "error", "virus", "dead" -> throw UserFacingException(
                    tr("Real-Debrid no pudo con este torrent (${torrent.status})", "Real-Debrid couldn't process this torrent (${torrent.status})"),
                )
                "magnet_conversion" -> emit(ResolveState.Working(tr("Leyendo el magnet", "Reading the magnet")))
                "queued" -> emit(ResolveState.Working(tr("En cola en Real-Debrid", "Queued at Real-Debrid")))
                else -> emit(ResolveState.Working(tr("Descargando en Real-Debrid", "Downloading at Real-Debrid"), (torrent.progress / 100).toFloat()))
            }
            // Lo que Real-Debrid ya tiene aparece terminado en dos o tres consultas.
            if (onlyReady && ++polls > 4) {
                addedId?.let { api.delete(it) }
                throw UserFacingException(tr("Todavía no está listo en Real-Debrid", "Not ready yet at Real-Debrid"))
            }
            delay(wait)
            if (!onlyReady) wait = (wait + 1_000).coerceAtMost(5_000)
            torrent = api.info(torrent.id)
        }
    }.catch { emit(ResolveState.Failed(describe(it))) }.flowOn(Dispatchers.IO)

    /** Los enlaces siguen el orden de los archivos seleccionados, salvo que el servicio los haya comprimido juntos. */
    private fun linkFor(t: RdTorrent, hint: FileHint): String {
        val selected = t.files.filter { it.selected == 1 }
        val file = FilePicker.pick(selected, hint, { it.path }, { it.bytes })
        val index = if (file != null && selected.size == t.links.size) selected.indexOf(file) else 0
        return t.links.getOrNull(index)
            ?: throw UserFacingException(tr("Real-Debrid no devolvió enlaces", "Real-Debrid returned no links"))
    }

    /** Reutiliza un torrent ya terminado con el mismo hash, siempre que incluya el archivo pedido. */
    private suspend fun existing(magnet: String, hint: FileHint): RdTorrent? {
        val hash = Magnet.hash(magnet) ?: return null
        val found = list().firstOrNull { it.hash.equals(hash, ignoreCase = true) && it.status == "downloaded" } ?: return null
        val info = api.info(found.id)
        val wanted = FilePicker.pick(info.files, hint, { it.path }, { it.bytes }) ?: return null
        return info.takeIf { wanted.selected == 1 }
    }

    /** Con la lista vacía la API puede responder 204 sin cuerpo, que Retrofit entrega como null. */
    private suspend fun list(): List<RdTorrent> {
        val r = api.torrents()
        if (!r.isSuccessful) throw HttpException(r)
        return r.body().orEmpty()
    }

    override suspend fun cloud(): Outcome<List<CloudItem>> = call {
        list().map { CloudItem(it.id, it.filename, (it.progress / 100).toFloat(), it.status == "downloaded", it.bytes) }
    }

    override suspend fun files(itemId: String): Outcome<List<CloudFile>> = call {
        api.info(itemId).files.filter { it.selected == 1 && FilePicker.isVideo(it.path) }
            .map { CloudFile(it.id.toString(), it.path.substringAfterLast('/'), it.bytes) }
    }

    override suspend fun link(itemId: String, fileId: String): Outcome<String> = call {
        val t = api.info(itemId)
        val selected = t.files.filter { it.selected == 1 }
        val index = selected.indexOfFirst { it.id.toString() == fileId }
        if (index < 0 || selected.size != t.links.size) {
            throw UserFacingException(
                tr("Real-Debrid agrupó estos archivos y no se pueden reproducir por separado", "Real-Debrid bundled these files, so they can't be played separately"),
            )
        }
        api.unrestrict(t.links[index]).download
    }

    override suspend fun delete(itemId: String): Outcome<Unit> = call { api.delete(itemId).orThrow() }

    private fun Response<Unit>.orThrow() {
        if (!isSuccessful) throw HttpException(this)
    }

    private suspend fun <T> call(block: suspend () -> T): Outcome<T> = outcome {
        try {
            block()
        } catch (e: HttpException) {
            throw UserFacingException(describe(e))
        }
    }

    /** Los códigos salen de la tabla de errores de la documentación. */
    private fun describe(e: Throwable): String {
        if (e !is HttpException) return friendlyMessage(e)
        val body = runCatching {
            Network.json.decodeFromString(RdError.serializer(), e.response()?.errorBody()?.string().orEmpty())
        }.getOrNull()
        return when (body?.code) {
            8, 9, 12, 13 -> tr("El token de Real-Debrid no es válido", "The Real-Debrid token isn't valid")
            14, 15 -> tr("La cuenta de Real-Debrid está bloqueada o sin activar", "The Real-Debrid account is locked or not activated")
            20 -> tr("Hace falta una cuenta premium de Real-Debrid", "A premium Real-Debrid account is required")
            21 -> tr("Hay demasiadas descargas activas en Real-Debrid", "Too many active downloads at Real-Debrid")
            22 -> tr("Real-Debrid no permite esta dirección IP", "Real-Debrid doesn't allow this IP address")
            23, 36 -> tr("Agotaste el límite de uso de Real-Debrid", "You've reached your Real-Debrid usage limit")
            35 -> tr("Real-Debrid bloqueó este archivo por derechos de autor", "Real-Debrid blocked this file for copyright reasons")
            else -> friendlyMessage(e)
        }
    }
}
