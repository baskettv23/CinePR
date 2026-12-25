package com.cinepr.debrid

import com.cinepr.core.SecureStore
import okhttp3.OkHttpClient

class DebridManager(secure: SecureStore, client: OkHttpClient, private val local: MagnetResolver? = null) {
    val realDebrid = RealDebrid(secure, client)
    val torBox = TorBox(secure, client)
    val all: List<DebridService> = listOf(realDebrid, torBox)

    fun configured(): List<DebridService> = all.filter { it.isConfigured() }

    /** Los conectados, con el preferido delante. */
    fun ordered(preferredId: String): List<DebridService> = configured().sortedBy { if (it.id == preferredId) 0 else 1 }

    /**
     * Con qué se puede abrir un torrent, por orden. La conexión propia solo cuenta si el usuario la
     * activó y no hay ningún servicio conectado: con uno, su IP nunca se expone.
     */
    fun resolvers(preferredId: String, allowLocal: Boolean): List<MagnetResolver> =
        ordered(preferredId).ifEmpty { if (allowLocal) listOfNotNull(local) else emptyList() }

    /** El servicio preferido si está conectado; si no, el que lo esté. */
    fun active(preferredId: String): DebridService? =
        configured().let { list -> list.firstOrNull { it.id == preferredId } ?: list.firstOrNull() }
}
