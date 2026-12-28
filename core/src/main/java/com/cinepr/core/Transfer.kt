package com.cinepr.core

import kotlinx.serialization.Serializable
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Lo que viaja de un equipo a otro: claves, fuentes y la lista del perfil en uso. */
@Serializable
data class TransferData(val keys: Map<String, String> = emptyMap(), val sources: String = "", val library: LibraryData = LibraryData(), val collections: String = "")

/**
 * Cifrado AES-GCM con una clave de un solo uso que solo está en el código QR. Así los tokens no
 * se pueden leer aunque alguien escuche la red Wi-Fi, y nadie sin el QR puede enviar nada.
 */
object TransferCrypto {
    private const val IV = 12

    fun newKey(): String = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    fun seal(key: String, plain: ByteArray): ByteArray {
        val iv = ByteArray(IV).also { SecureRandom().nextBytes(it) }
        return iv + cipher(Cipher.ENCRYPT_MODE, key, iv).doFinal(plain)
    }

    /** Falla si la clave no es la del QR o si los datos se han tocado. */
    fun open(key: String, sealed: ByteArray): ByteArray =
        cipher(Cipher.DECRYPT_MODE, key, sealed.copyOfRange(0, IV)).doFinal(sealed, IV, sealed.size - IV)

    private fun cipher(mode: Int, key: String, iv: ByteArray): Cipher {
        val bytes = key.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(bytes, "AES"), GCMParameterSpec(128, iv)) }
    }
}
