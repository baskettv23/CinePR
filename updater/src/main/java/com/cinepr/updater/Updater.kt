package com.cinepr.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.cinepr.core.Network
import com.cinepr.core.Outcome
import com.cinepr.core.UserFacingException
import com.cinepr.core.friendlyMessage
import com.cinepr.core.httpMessage
import com.cinepr.core.outcome
import com.cinepr.core.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

@Serializable
internal data class GhAsset(
    val name: String,
    val size: Long = 0,
    @SerialName("browser_download_url") val url: String,
    /** GitHub publica aquí "sha256:…" en los archivos recientes. */
    val digest: String? = null,
)

@Serializable
internal data class GhRelease(
    @SerialName("tag_name") val tag: String,
    val body: String? = null,
    val assets: List<GhAsset> = emptyList(),
)

data class UpdateInfo(
    val version: String,
    val notes: String,
    val sizeBytes: Long,
    val apkUrl: String,
    val sha256: String?,
    val isNewer: Boolean,
)

sealed interface DownloadState {
    data class Progress(val fraction: Float) : DownloadState
    data class Ready(val file: File) : DownloadState
    data class Failed(val message: String) : DownloadState
}

/** Busca versiones en GitHub Releases, descarga la APK, la verifica y abre el instalador del sistema. */
class Updater(
    private val context: Context,
    client: OkHttpClient,
    private val repository: String,
    private val installedVersion: String,
) {
    private val http = client.newBuilder().readTimeout(60, TimeUnit.SECONDS).build()

    suspend fun check(): Outcome<UpdateInfo> = outcome {
        val headers = mapOf("Accept" to "application/vnd.github+json", "User-Agent" to "CinePR")
        val text = try {
            Network.getText(http, "https://api.github.com/repos/$repository/releases/latest", headers)
        } catch (e: UserFacingException) {
            if (e.message == httpMessage(404)) throw UserFacingException(tr("Todavía no hay versiones publicadas", "No versions published yet"))
            // GitHub permite 60 consultas por hora y dirección IP sin identificarse; al pasarse responde 403 o 429.
            if (e.message == httpMessage(403) || e.message == httpMessage(429)) {
                throw UserFacingException(tr("GitHub limitó las consultas por ahora. Prueba dentro de una hora", "GitHub is limiting requests for now. Try again in an hour"))
            }
            throw e
        }
        val release = Network.json.decodeFromString(GhRelease.serializer(), text)
        val apk = release.assets.firstOrNull { it.name.endsWith(".apk") }
            ?: throw UserFacingException(tr("La última versión no trae APK", "The latest version has no APK"))
        val sha = apk.digest?.removePrefix("sha256:")
            ?: release.assets.firstOrNull { it.name == apk.name + ".sha256" }?.let { Network.getText(http, it.url).trim().substringBefore(' ') }
        UpdateInfo(
            version = release.tag.removePrefix("v"),
            notes = release.body?.trim().orEmpty(),
            sizeBytes = apk.size,
            apkUrl = apk.url,
            sha256 = sha?.lowercase(),
            isNewer = Versions.compare(release.tag, installedVersion) > 0,
        )
    }

    fun download(info: UpdateInfo): Flow<DownloadState> = flow {
        val expected = info.sha256 ?: throw UserFacingException(
            tr("Esta versión no trae huella SHA-256 y no se puede verificar", "This version has no SHA-256 checksum and can't be verified"),
        )
        val dir = File(context.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
        val out = File(dir, "CinePR-${info.version}.apk")
        val digest = MessageDigest.getInstance("SHA-256")
        http.newCall(Request.Builder().url(info.apkUrl).build()).execute().use { r ->
            if (!r.isSuccessful) throw UserFacingException(httpMessage(r.code))
            val body = r.body ?: throw UserFacingException(tr("La descarga llegó vacía", "The download was empty"))
            val total = body.contentLength().takeIf { it > 0 } ?: info.sizeBytes
            body.byteStream().use { input ->
                out.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var shown = -1
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        done += n
                        val percent = if (total > 0) (done * 100 / total).toInt() else 0
                        if (percent != shown) {
                            shown = percent
                            emit(DownloadState.Progress(percent / 100f))
                        }
                    }
                }
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (actual != expected) {
            out.delete()
            throw UserFacingException(
                tr("La descarga no coincide con la huella publicada y se descartó", "The download doesn't match its published checksum and was discarded"),
            )
        }
        emit(DownloadState.Ready(out))
    }.catch { emit(DownloadState.Failed(friendlyMessage(it))) }.flowOn(Dispatchers.IO)

    /** Desde Android 8 hay que autorizar a cada app a instalar otras. */
    fun needsPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()

    fun permissionIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Android siempre pide confirmación y rechaza la APK si su firma no es la de la instalada. */
    fun installIntent(file: File): Intent =
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.updates", file), "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
}

object Versions {
    /** Compara "v1.0.12" con "1.0.9" número a número. */
    fun compare(a: String, b: String): Int {
        val x = parts(a)
        val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    private fun parts(v: String) = v.trim().removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
}
