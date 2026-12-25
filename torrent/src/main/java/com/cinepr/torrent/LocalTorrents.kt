package com.cinepr.torrent

import android.content.Context
import com.cinepr.core.Format
import com.cinepr.core.UserFacingException
import com.cinepr.core.tr
import com.cinepr.debrid.DebridManager
import com.cinepr.debrid.FileHint
import com.cinepr.debrid.FilePicker
import com.cinepr.debrid.Magnet
import com.cinepr.debrid.MagnetResolver
import com.cinepr.debrid.ResolveState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.swig.settings_pack
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Reproduce torrents con la propia conexión, sin servicio debrid. Descarga en orden solo el vídeo
 * elegido y lo sirve al reproductor desde este mismo equipo. Todo se borra al terminar.
 */
class LocalTorrents(context: Context) : MagnetResolver {
    override val id = DebridManager.LOCAL
    override val name: String get() = tr("la red de torrents", "the torrent network")

    private val dir = File(context.cacheDir, "torrents")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var session: SessionManager? = null
    private var server: StreamServer? = null
    private val streams = ConcurrentHashMap<String, TorrentStream>()

    /** Cuántas búsquedas hay en marcha: mientras haya alguna, no se apaga nada. */
    private val busy = AtomicInteger()

    /** Espacio que puede ocupar un vídeo, dejando algo libre para el sistema. */
    fun room(): Long = (dir.parentFile ?: dir).usableSpace - RESERVE

    override fun resolve(magnet: String, hint: FileHint, onlyReady: Boolean): Flow<ResolveState> = flow {
        val hash = Magnet.hash(magnet)?.let(::hexHash) ?: throw UserFacingException(tr("Ese magnet no es válido", "That magnet isn't valid"))
        busy.incrementAndGet()
        var done = false
        try {
            emit(ResolveState.Working(tr("Buscando quién lo comparte", "Looking for people sharing it")))
            val until = System.currentTimeMillis() + if (onlyReady) 22_000 else 120_000
            fun checkTime(message: String) {
                if (System.currentTimeMillis() > until) throw UserFacingException(message)
            }
            val handle = add(hash, magnet)
            var info: TorrentInfo? = null
            while (info == null) {
                checkTime(tr("Nadie lo está compartiendo ahora", "Nobody is sharing it right now"))
                delay(300)
                info = handle.torrentFile()?.takeIf { it.isValid }
            }
            val stream = select(hash, handle, info, hint)
            var last = ""
            while (true) {
                val ready = stream.bufferReady()
                if (ready >= 1f) break
                stream.wakeIfStuck()
                checkTime(tr("Va demasiado lento para verlo. Prueba uno con más seeds", "It's too slow to watch. Try one with more seeds"))
                val s = handle.status()
                val text = tr("Cargando. Conectado a ${s.numPeers()}, ${Format.bytes(s.downloadPayloadRate().toLong())}/s", "Loading. ${s.numPeers()} connected, ${Format.bytes(s.downloadPayloadRate().toLong())}/s")
                val state = "$text$ready"
                if (state != last) emit(ResolveState.Working(text, ready))
                last = state
                delay(500)
            }
            stream.touch()
            streams[stream.token] = stream
            done = true
            forgetOld(stream)
            emit(ResolveState.Ready(server!!.url(stream), stream.name))
        } finally {
            busy.decrementAndGet()
            if (!done) scope.launch { removeIfUnused(hash) }
        }
    }.catch { e ->
        if (e is UserFacingException) emit(ResolveState.Failed(e.message.orEmpty()))
        // UnsatisfiedLinkError: procesadores para los que no hay librería.
        else emit(ResolveState.Failed(tr("Este equipo no pudo abrir el torrent", "This device couldn't open the torrent")))
    }.flowOn(Dispatchers.IO)

    private suspend fun add(hash: String, magnet: String): TorrentHandle {
        val manager = lock.withLock {
            val running = session ?: start().also { session = it }
            if (find(running, hash) == null) running.download(withTrackers(magnet), dir, TorrentFlags.SEQUENTIAL_DOWNLOAD)
            running
        }
        repeat(100) {
            find(manager, hash)?.let { h ->
                h.unsetFlags(TorrentFlags.AUTO_MANAGED)
                h.resume()
                return h
            }
            delay(50)
        }
        throw UserFacingException(tr("No se pudo abrir el torrent", "Couldn't open the torrent"))
    }

    private fun find(m: SessionManager, hash: String): TorrentHandle? = m.find(Sha1Hash.parseHex(hash))?.takeIf { it.isValid }

    private fun start(): SessionManager {
        dir.deleteRecursively()
        dir.mkdirs()
        val settings = SettingsPack().connectionsLimit(150).uploadRateLimit(UPLOAD_LIMIT).activeDownloads(4).activeSeeds(4)
            // Con esperas cortas se pide antes a otro lo que alguien no manda, y se puede volver a conectar enseguida.
            .setInteger(settings_pack.int_types.request_timeout.swigValue(), 10)
            .setInteger(settings_pack.int_types.piece_timeout.swigValue(), 8)
            .setInteger(settings_pack.int_types.peer_timeout.swigValue(), 30)
            .setInteger(settings_pack.int_types.min_reconnect_time.swigValue(), 2)
        // Lectura y escritura normales en vez de mapear el archivo en memoria: muchas TV son de 32 bits.
        val params = SessionParams(settings).apply { setPosixDiskIO() }
        val manager = SessionManager().apply { start(params) }
        server = StreamServer(streams).also { it.start(scope) }
        scope.launch { watch() }
        return manager
    }

    private fun select(hash: String, handle: TorrentHandle, info: TorrentInfo, hint: FileHint): TorrentStream {
        val files = info.files()
        val all = (0 until files.numFiles()).toList()
        val chosen = FilePicker.pick(all, hint, { files.filePath(it) }, { files.fileSize(it) })
            ?: throw UserFacingException(tr("Ese torrent no trae ningún vídeo", "That torrent has no video"))
        val size = files.fileSize(chosen)
        if (size > room()) {
            handle.pause()
            throw UserFacingException(tr("No cabe: pesa ${Format.bytes(size)} y quedan ${Format.bytes(room().coerceAtLeast(0))} libres", "It doesn't fit: it's ${Format.bytes(size)} and you have ${Format.bytes(room().coerceAtLeast(0))} free"))
        }
        // De un paquete con la temporada, se conserva también el episodio que se esté viendo.
        val wanted = streams.values.filter { it.hash == hash }.map { it.index }.toSet() + chosen
        handle.prioritizeFiles(Array(files.numFiles()) { if (it in wanted) Priority.DEFAULT else Priority.IGNORE })
        return TorrentStream(
            token = UUID.randomUUID().toString(), hash = hash, handle = handle, index = chosen,
            file = File(dir, files.filePath(chosen)), size = size, offset = files.fileOffset(chosen), pieceLength = info.pieceLength(),
        ).also { it.requestBuffer() }
    }

    /** Al abrir un vídeo se sueltan los anteriores, salvo el que se está viendo. */
    private suspend fun forgetOld(current: TorrentStream) {
        val old = streams.values.filter { it !== current && it.idleFor() > KEEP_MS }
        old.forEach { streams.remove(it.token) }
        old.map { it.hash }.distinct().forEach { removeIfUnused(it) }
    }

    private suspend fun removeIfUnused(hash: String) = lock.withLock {
        val m = session ?: return@withLock
        if (streams.values.any { it.hash == hash }) return@withLock
        find(m, hash)?.let { m.remove(it, SessionHandle.DELETE_FILES) }
        Unit
    }

    /** Sin nadie viendo, se apaga: deja de compartir y borra lo descargado. */
    private suspend fun watch() {
        while (true) {
            delay(15_000)
            val stop = lock.withLock {
                val idle = busy.get() == 0 && streams.values.all { it.idleFor() > IDLE_MS }
                if (idle) {
                    streams.clear()
                    server?.stop()
                    server = null
                    session?.stop()
                    session = null
                    dir.deleteRecursively()
                }
                idle
            }
            if (stop) return
        }
    }

    companion object {
        private const val RESERVE = 300L * 1024 * 1024
        private const val UPLOAD_LIMIT = 100 * 1024
        private const val KEEP_MS = 5 * 60_000L
        private const val IDLE_MS = 2 * 60_000L

        /** Rastreadores públicos, para los magnets que solo traen el identificador. */
        private val trackers = listOf(
            "udp%3A%2F%2Ftracker.opentrackr.org%3A1337%2Fannounce",
            "udp%3A%2F%2Fopen.stealth.si%3A80%2Fannounce",
            "udp%3A%2F%2Fexodus.desync.com%3A6969%2Fannounce",
        )

        internal fun withTrackers(magnet: String): String = if ("&tr=" in magnet) magnet else magnet + trackers.joinToString("") { "&tr=$it" }

        /** Algunos magnets antiguos llevan el identificador en base 32. */
        internal fun hexHash(hash: String): String? {
            if (hash.length == 40) return hash.lowercase().takeIf { h -> h.all { it in "0123456789abcdef" } }
            if (hash.length != 32) return null
            val bits = hash.lowercase().map { c ->
                val v = "abcdefghijklmnopqrstuvwxyz234567".indexOf(c)
                if (v < 0) return null
                v.toString(2).padStart(5, '0')
            }.joinToString("")
            return bits.chunked(4).joinToString("") { it.toInt(2).toString(16) }
        }
    }
}
