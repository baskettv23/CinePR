package com.cinepr.debrid

import com.cinepr.core.SecureStore
import okhttp3.OkHttpClient

class DebridManager(secure: SecureStore, client: OkHttpClient) {
    val realDebrid = RealDebrid(secure, client)
    val torBox = TorBox(secure, client)
    val all: List<DebridService> = listOf(realDebrid, torBox)

    fun configured(): List<DebridService> = all.filter { it.isConfigured() }

    /** Los conectados, con el preferido delante. */
    fun ordered(preferredId: String): List<DebridService> = configured().sortedBy { if (it.id == preferredId) 0 else 1 }

    /** El servicio preferido si está conectado; si no, el que lo esté. */
    fun active(preferredId: String): DebridService? =
        configured().let { list -> list.firstOrNull { it.id == preferredId } ?: list.firstOrNull() }
}
