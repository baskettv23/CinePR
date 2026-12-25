package com.cinepr.debrid

import com.cinepr.core.SecureStore
import okhttp3.OkHttpClient

class DebridManager(secure: SecureStore, client: OkHttpClient, private val local: MagnetResolver? = null, torBoxUrl: String = TorBox.URL) {
    val realDebrid = RealDebrid(secure, client)
    val torBox = TorBox(secure, client, torBoxUrl)
    val all: List<DebridService> = listOf(realDebrid, torBox)

    fun configured(): List<DebridService> = all.filter { it.isConfigured() }

    /** Los conectados, con el preferido delante. */
    fun ordered(preferredId: String): List<DebridService> = configured().sortedBy { if (it.id == preferredId) 0 else 1 }

    /**
     * Con qué se puede abrir un torrent, por orden. La conexión propia expone la IP: solo se usa si el
     * usuario la activó y, además, la eligió o no tiene ningún servicio conectado.
     */
    fun resolvers(preferredId: String, allowLocal: Boolean): List<MagnetResolver> =
        if (usesOwn(preferredId, allowLocal)) listOfNotNull(local) else ordered(preferredId)

    fun usesOwn(preferredId: String, allowLocal: Boolean): Boolean = usesOwn(preferredId, allowLocal, configured().isNotEmpty())

    /** El servicio preferido si está conectado; si no, el que lo esté. */
    fun active(preferredId: String): DebridService? =
        configured().let { list -> list.firstOrNull { it.id == preferredId } ?: list.firstOrNull() }

    companion object {
        /** Valor de "usar primero" para bajar los torrents con la conexión propia. */
        const val LOCAL = "local"

        internal fun usesOwn(preferredId: String, allowLocal: Boolean, anyService: Boolean) = allowLocal && (preferredId == LOCAL || !anyService)
    }
}
