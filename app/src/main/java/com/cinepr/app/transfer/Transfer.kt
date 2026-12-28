package com.cinepr.app.transfer

import com.cinepr.app.AppContainer
import com.cinepr.core.Network
import com.cinepr.core.Outcome
import com.cinepr.core.SecureStore
import com.cinepr.core.TransferCrypto
import com.cinepr.core.TransferData
import com.cinepr.core.UserFacingException
import com.cinepr.core.outcome
import com.cinepr.core.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket

private val KEYS = with(SecureStore.Keys) {
    listOf(TMDB, OMDB, TORBOX, RD_ACCESS, RD_REFRESH, RD_CLIENT_ID, RD_CLIENT_SECRET, RD_EXPIRES_AT, SPORTS_LIST)
}

fun AppContainer.exportData() = TransferData(
    keys = KEYS.mapNotNull { k -> secure.get(k)?.let { k to it } }.toMap(),
    sources = sources.export(),
    library = library.data.value,
    collections = collections.raw(),
)

/** Suma lo recibido a lo que ya hubiera; no borra nada. */
fun AppContainer.importData(d: TransferData) {
    d.keys.filterKeys { it in KEYS }.forEach { (k, v) -> secure.put(k, v) }
    if (d.sources.isNotBlank()) sources.merge(d.sources)
    library.merge(d.library)
    if (d.collections.isNotBlank()) scope.launch { collections.import(d.collections) }
    if (SecureStore.Keys.SPORTS_LIST in d.keys) scope.launch { sports.imported() }
    reloadMetadata()
}

/** Servidor mínimo que solo vive mientras la pantalla de recibir está abierta y acepta un único envío. */
class TransferServer(private val scope: CoroutineScope, private val onData: (TransferData) -> Unit) {
    private val key = TransferCrypto.newKey()
    private val socket = ServerSocket(0)
    private val address = localAddress()

    /** Lo que lleva el QR. La clave va detrás de "#", que el navegador nunca manda por la red. */
    val link: String? = address?.let { "http://$it:${socket.localPort}/#$key" }

    fun start() {
        scope.launch(Dispatchers.IO) {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch { runCatching { client.use { serve(it) } } }
            }
        }
    }

    fun stop() {
        runCatching { socket.close() }
    }

    private fun serve(client: Socket) {
        client.soTimeout = 15_000
        val input = BufferedInputStream(client.getInputStream())
        val request = line(input)
        var length = 0
        while (true) {
            val header = line(input)
            if (header.isEmpty()) break
            if (header.startsWith("content-length:", ignoreCase = true)) length = header.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        val (code, type, body) = when {
            request.startsWith("GET / ") -> Triple("200 OK", "text/html; charset=utf-8", page())
            request.startsWith("POST /enviar ") && length in 29..MAX_BYTES -> receive(input, length)
            else -> Triple("404 Not Found", "text/plain", "")
        }
        val bytes = body.toByteArray()
        client.getOutputStream().apply {
            write("HTTP/1.1 $code\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(bytes)
            flush()
        }
    }

    private fun receive(input: InputStream, length: Int): Triple<String, String, String> {
        val sealed = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(sealed, read, length - read)
            if (n < 0) break
            read += n
        }
        val data = runCatching {
            Network.json.decodeFromString(TransferData.serializer(), TransferCrypto.open(key, sealed).decodeToString())
        }.getOrNull() ?: return Triple("403 Forbidden", "text/plain", "")
        onData(data)
        stop()
        return Triple("200 OK", "text/plain", "ok")
    }

    private fun line(input: InputStream): String {
        val out = StringBuilder()
        while (out.length < 4_096) {
            val c = input.read()
            if (c < 0 || c == '\n'.code) break
            if (c != '\r'.code) out.append(c.toChar())
        }
        return out.toString()
    }

    /** La cámara abre esta página en el móvil; su botón abre CinePR con los datos del QR. */
    private fun page(): String {
        val title = tr("Enviar a la TV", "Send to the TV")
        val text = tr("Abre CinePR en este móvil y confirma el envío.", "Open CinePR on this phone and confirm.")
        val button = tr("Abrir CinePR", "Open CinePR")
        return """<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<title>CinePR</title><body style="margin:0;background:#0C2527;color:#F7EFDF;font:18px sans-serif;display:grid;place-content:center;min-height:100vh;text-align:center;padding:24px;box-sizing:border-box">
<h1>$title</h1><p>$text</p>
<a id="a" style="background:#FF5B3A;color:#240700;padding:18px 28px;border-radius:10px;text-decoration:none;font-weight:bold">$button</a>
<script>a.href="intent://enviar?h="+location.hostname+"&p="+location.port+"&k="+location.hash.slice(1)+"#Intent;scheme=cinepr;package=com.cinepr.app;end"</script>"""
    }

    private companion object {
        const val MAX_BYTES = 24 * 1024 * 1024

        fun localAddress(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                // Wi-Fi y cable antes que una VPN o los datos móviles.
                .sortedBy { i -> if (i.name.startsWith("wlan") || i.name.startsWith("eth")) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
        }.getOrNull()
    }
}

/** Datos del enlace cinepr://enviar. Solo se aceptan equipos de la red local: una web no puede pedir las claves. */
data class TransferTarget(val host: String, val port: Int, val key: String) {
    companion object {
        private val ip = Regex("""\d{1,3}(\.\d{1,3}){3}""")
        private val hex = Regex("[0-9a-f]{32}")

        fun parse(host: String?, port: String?, key: String?): TransferTarget? {
            if (host == null || key == null || !ip.matches(host) || !hex.matches(key)) return null
            val number = port?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            // Con una IP escrita en números, getByName no consulta la red.
            if (!runCatching { InetAddress.getByName(host).isSiteLocalAddress }.getOrDefault(false)) return null
            return TransferTarget(host, number, key)
        }
    }
}

suspend fun AppContainer.sendTo(t: TransferTarget): Outcome<Unit> = outcome {
    withContext(Dispatchers.IO) {
        val plain = Network.json.encodeToString(TransferData.serializer(), exportData()).toByteArray()
        val body = TransferCrypto.seal(t.key, plain).toRequestBody("application/octet-stream".toMediaType())
        Network.baseClient().newCall(Request.Builder().url("http://${t.host}:${t.port}/enviar").post(body).build()).execute().use { r ->
            if (!r.isSuccessful) throw UserFacingException(tr("La TV no aceptó el envío. Genera otro código", "The TV refused it. Create a new code"))
        }
    }
}
