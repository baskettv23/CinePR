package com.cinepr.torrent

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.libtorrent4j.TorrentHandle
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicInteger

/** Un vídeo dentro de un torrent, visto como un archivo que se va llenando. */
internal class TorrentStream(
    val token: String,
    val hash: String,
    private val handle: TorrentHandle,
    val index: Int,
    val file: File,
    val size: Long,
    /** Dónde empieza el archivo dentro del torrent. */
    private val offset: Long,
    private val pieceLength: Int,
) {
    val name: String get() = file.name
    private val connections = AtomicInteger()

    @Volatile
    private var lastUse = System.currentTimeMillis()
    private val pieces = Pieces(offset, size, pieceLength)

    /** El principio y el final: ahí guardan los vídeos lo necesario para empezar. */
    private val buffer = pieces.start(HEAD) + pieces.end(TAIL)

    fun touch() {
        lastUse = System.currentTimeMillis()
    }

    /** Con el vídeo en pausa la conexión sigue abierta, pero no para siempre. */
    fun idleFor(): Long = System.currentTimeMillis() - lastUse - if (connections.get() > 0) PAUSE_MS else 0

    private var received = 0L
    private var receivedAt = System.currentTimeMillis()

    /** Si había empezado a bajar y se queda muda, corta y vuelve a conectar; esperar no la despierta. */
    @Synchronized
    fun wakeIfStuck() {
        val s = handle.status()
        val total = s.totalPayloadDownload()
        val now = System.currentTimeMillis()
        if (total != received || total == 0L || s.numPeers() == 0) {
            received = total
            receivedAt = now
        } else if (now - receivedAt > STUCK_MS) {
            receivedAt = now
            handle.pause()
            Thread.sleep(500)
            handle.resume()
        }
    }

    fun requestBuffer() = buffer.forEachIndexed { i, p -> handle.setPieceDeadline(p, i * 100) }

    fun bufferReady(): Float = buffer.count { handle.havePiece(it) }.toFloat() / buffer.size

    fun <T> use(block: () -> T): T {
        connections.incrementAndGet()
        touch()
        try {
            return block()
        } finally {
            connections.decrementAndGet()
            touch()
        }
    }

    /** Copia de [from] a [to] (incluidos), esperando a que lleguen las piezas que falten. */
    fun copy(from: Long, to: Long, write: (ByteArray, Int) -> Unit) {
        handle.clearPieceDeadlines()
        val bytes = ByteArray(64 * 1024)
        var position = from
        var piece = -1
        var input: RandomAccessFile? = null
        try {
            while (position <= to) {
                val now = pieces.at(position)
                if (now != piece) {
                    piece = now
                    pieces.window(piece, AHEAD).forEachIndexed { i, p -> if (!handle.havePiece(p)) handle.setPieceDeadline(p, i * 200) }
                    if (!waitFor(piece)) return
                }
                val source = input ?: RandomAccessFile(file, "r").also { input = it }
                val end = minOf(pieces.endOf(piece), to + 1)
                source.seek(position)
                val n = source.read(bytes, 0, minOf(bytes.size.toLong(), end - position).toInt())
                if (n <= 0) return
                write(bytes, n)
                touch()
                position += n
            }
        } finally {
            input?.close()
        }
    }

    private fun waitFor(piece: Int): Boolean {
        val until = System.currentTimeMillis() + WAIT_MS
        while (!handle.havePiece(piece)) {
            if (System.currentTimeMillis() > until || !handle.isValid) return false
            wakeIfStuck()
            Thread.sleep(80)
        }
        return true
    }

    private companion object {
        const val HEAD = 5L * 1024 * 1024
        const val TAIL = 1L * 1024 * 1024
        const val AHEAD = 24L * 1024 * 1024
        const val STUCK_MS = 7_000L
        const val WAIT_MS = 60_000L
        const val PAUSE_MS = 20 * 60_000L
    }
}

/** Cuentas entre posiciones del archivo y piezas del torrent. */
internal class Pieces(private val offset: Long, private val size: Long, private val length: Int) {
    private val last = at(size - 1)

    fun at(position: Long): Int = ((offset + position) / length).toInt()

    /** Primera posición del archivo que ya no está en la pieza. */
    fun endOf(piece: Int): Long = (piece + 1L) * length - offset

    fun start(bytes: Long): List<Int> = (at(0)..at((bytes - 1).coerceAtMost(size - 1))).toList()

    fun end(bytes: Long): List<Int> = (at((size - bytes).coerceAtLeast(0))..last).filter { it !in start(HEAD_LIMIT) }

    fun window(piece: Int, bytes: Long): List<Int> = (piece..(piece + (bytes / length).toInt().coerceIn(3, 60)).coerceAtMost(last)).toList()

    private companion object {
        const val HEAD_LIMIT = 5L * 1024 * 1024
    }
}

/** Servidor web mínimo, solo accesible desde este equipo, con saltos (Range) para poder adelantar. */
internal class StreamServer(private val streams: Map<String, TorrentStream>) {
    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))

    fun url(s: TorrentStream) = "http://127.0.0.1:${socket.localPort}/${s.token}/${URLEncoder.encode(s.name, "UTF-8")}"

    fun start(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch { runCatching { client.use(::serve) } }
            }
        }
    }

    fun stop() {
        runCatching { socket.close() }
    }

    private fun serve(client: Socket) {
        val input = BufferedInputStream(client.getInputStream())
        val request = line(input).split(' ')
        var range: String? = null
        while (true) {
            val header = line(input)
            if (header.isEmpty()) break
            if (header.startsWith("range:", ignoreCase = true)) range = header.substringAfter(':').trim()
        }
        val out = client.getOutputStream()
        val stream = streams[request.getOrNull(1)?.trim('/')?.substringBefore('/')]
        if (stream == null) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return
        }
        val part = parseRange(range, stream.size)
        val (from, to) = part ?: (0L to stream.size - 1)
        val head = if (part == null) "200 OK" else "206 Partial Content"
        val content = if (part == null) "" else "Content-Range: bytes $from-$to/${stream.size}\r\n"
        out.write("HTTP/1.1 $head\r\nContent-Type: application/octet-stream\r\nAccept-Ranges: bytes\r\n${content}Content-Length: ${to - from + 1}\r\nConnection: close\r\n\r\n".toByteArray())
        if (request.first() == "HEAD") return
        stream.use { stream.copy(from, to) { bytes, n -> out.write(bytes, 0, n) } }
        out.flush()
    }

    private fun line(input: InputStream): String {
        val text = StringBuilder()
        while (text.length < 4_096) {
            val c = input.read()
            if (c < 0 || c == '\n'.code) break
            if (c != '\r'.code) text.append(c.toChar())
        }
        return text.toString()
    }

    companion object {
        /** "bytes=100-" o "bytes=100-199". null si no hay o no vale. */
        fun parseRange(range: String?, size: Long): Pair<Long, Long>? {
            val (a, b) = Regex("""bytes=(\d+)-(\d*)""").matchEntire(range ?: return null)?.destructured ?: return null
            val from = a.toLongOrNull()?.takeIf { it < size } ?: return null
            return from to (b.toLongOrNull() ?: (size - 1)).coerceIn(from, size - 1)
        }
    }
}
