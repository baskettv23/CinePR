package com.cinepr.debrid

import com.cinepr.core.Outcome
import kotlinx.coroutines.flow.Flow

/** Qué archivo del torrent interesa. Con todo vacío se elige el vídeo más grande. */
data class FileHint(
    val fileName: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    /** Índice del archivo dentro del torrent (base 0), tal como lo dan los addons. */
    val fileIndex: Int? = null,
)

data class DebridAccount(val name: String, val plan: String, val expires: String?)

data class CloudItem(val id: String, val name: String, val progress: Float, val ready: Boolean, val sizeBytes: Long)

data class CloudFile(val id: String, val name: String, val sizeBytes: Long)

sealed interface ResolveState {
    /** [progress] es null mientras el servicio todavía no da un porcentaje. */
    data class Working(val message: String, val progress: Float? = null) : ResolveState
    data class Ready(val url: String, val fileName: String) : ResolveState
    data class Failed(val message: String) : ResolveState
}

/** Algo capaz de convertir un magnet en un vídeo: un servicio debrid o la propia conexión. */
interface MagnetResolver {
    val id: String
    val name: String

    /**
     * Convierte un magnet en un enlace directo. Cancelar la recolección detiene la espera.
     * Con [onlyReady] falla enseguida si el servicio no lo tiene ya descargado, y no deja nada
     * nuevo en la cuenta: es lo que se usa al probar enlaces automáticamente.
     */
    fun resolve(magnet: String, hint: FileHint = FileHint(), onlyReady: Boolean = false): Flow<ResolveState>

    /** De estos hashes, los que están listos para ver al instante. Vacío si el servicio no lo dice. */
    suspend fun ready(hashes: List<String>): Set<String> = emptySet()
}

/** Contrato común de Real-Debrid y TorBox; la interfaz no necesita saber cuál está usando. */
interface DebridService : MagnetResolver {
    fun isConfigured(): Boolean

    /** Guarda el token y lo comprueba contra el servicio. Si no vale, no queda guardado. */
    suspend fun connect(token: String): Outcome<DebridAccount>

    suspend fun account(): Outcome<DebridAccount>

    fun disconnect()

    suspend fun cloud(): Outcome<List<CloudItem>>

    suspend fun files(itemId: String): Outcome<List<CloudFile>>

    suspend fun link(itemId: String, fileId: String): Outcome<String>

    suspend fun delete(itemId: String): Outcome<Unit>
}
