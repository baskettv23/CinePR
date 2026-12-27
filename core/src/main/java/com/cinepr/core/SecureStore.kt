package com.cinepr.core

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Almacén cifrado (AES-256 con Android Keystore) para claves, tokens y URL de fuentes, que
 * a menudo llevan un token dentro. Si el Keystore del equipo falla, los datos viven solo en
 * memoria durante la sesión: nunca se escriben en texto plano.
 */
class SecureStore(context: Context) {
    private val memory = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val prefs: SharedPreferences? = create(context.applicationContext)

    val isPersistent: Boolean get() = prefs != null

    fun get(key: String): String? = memory[key] ?: prefs?.getString(key, null)?.also { memory[key] = it }

    fun put(key: String, value: String?) {
        if (value.isNullOrBlank()) {
            memory.remove(key)
            prefs?.edit()?.remove(key)?.apply()
        } else {
            memory[key] = value
            prefs?.edit()?.putString(key, value)?.apply()
        }
    }

    private fun create(context: Context): SharedPreferences? = try {
        open(context)
    } catch (e: Exception) {
        // Pasa cuando la llave del Keystore se pierde (p. ej. tras restaurar una copia): se empieza de cero.
        try {
            context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().clear().commit()
            open(context)
        } catch (e2: Exception) {
            null
        }
    }

    private fun open(context: Context): SharedPreferences = EncryptedSharedPreferences.create(
        context,
        FILE,
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    object Keys {
        const val TMDB = "tmdb_key"
        const val OMDB = "omdb_key"
        const val TORBOX = "torbox_key"
        const val RD_ACCESS = "rd_access"
        const val RD_REFRESH = "rd_refresh"
        const val RD_CLIENT_ID = "rd_client_id"
        const val RD_CLIENT_SECRET = "rd_client_secret"
        const val RD_EXPIRES_AT = "rd_expires_at"
        const val SOURCES = "sources"

        /** Lista de canales del usuario; lleva su clave dentro. */
        const val SPORTS_LIST = "sports_list"

        /** PIN para salir del perfil de niños. */
        const val PIN = "kids_pin"
    }

    private companion object {
        const val FILE = "cinepr_secure"
    }
}
