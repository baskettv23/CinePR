package com.cinepr.core

import android.content.Context
import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.MasterKey
import java.io.File

/** Archivo cifrado con la llave del Keystore, para datos grandes que llevan claves dentro. Si falla, no guarda nada. */
class SecureFile(private val context: Context, name: String) {
    private val file = File(context.filesDir, name)

    private fun open() = EncryptedFile.Builder(
        context, file,
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB,
    ).build()

    fun read(): ByteArray? = runCatching { if (file.exists()) open().openFileInput().use { it.readBytes() } else null }.getOrNull()

    fun write(data: ByteArray) {
        runCatching {
            // EncryptedFile no sabe sobrescribir.
            file.delete()
            open().openFileOutput().use { it.write(data) }
        }.onFailure { file.delete() }
    }

    fun delete() {
        file.delete()
    }
}
