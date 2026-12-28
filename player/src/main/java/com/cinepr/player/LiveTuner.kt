package com.cinepr.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl

/**
 * Vigila un canal en directo. Un directo llega a la velocidad a la que se ve, así que la reserva con la que
 * arranca es casi la única que tendrá: si se queda corta, conviene esperar más de una vez y no cortarse cada poco.
 */
class LiveTuner {
    enum class Step { WAIT, RECONNECT, SWITCH }

    @Volatile
    private var level = 0
    private val stalls = ArrayDeque<Long>()
    private var filling = false
    private var best = 0L
    private var movedAt = 0L

    /** Vídeo que hay que tener guardado antes de empezar, en milisegundos. Crece con cada corte. */
    val reserveMs: Long get() = RESERVES[level.coerceAtMost(RESERVES.lastIndex)]

    /** Otro enlace u otro canal: se olvidan los cortes, pero no que la conexión anda justa. */
    fun changed() {
        stalls.clear()
        filling = false
    }

    /** Se cortó. Devuelve qué hacer: si pasa mucho en poco tiempo, probar por otro lado. */
    fun stalled(now: Long): Step {
        level = (level + 1).coerceAtMost(RESERVES.lastIndex)
        while (stalls.isNotEmpty() && now - stalls.first() > WINDOW_MS) stalls.removeFirst()
        stalls += now
        filling = false
        return if (stalls.size >= MANY) Step.SWITCH else Step.WAIT
    }

    /** Cada segundo mientras carga. Si no entra nada nuevo, el servidor se quedó mudo y hay que volver a llamar. */
    fun loading(now: Long, bufferedMs: Long): Step {
        if (!filling || bufferedMs > best) {
            filling = true
            best = bufferedMs
            movedAt = now
        }
        return if (now - movedAt >= SILENCE_MS) Step.RECONNECT else Step.WAIT
    }

    fun playing() {
        filling = false
    }

    companion object {
        private val RESERVES = longArrayOf(4_000, 7_000, 11_000, 15_000)
        const val SILENCE_MS = 9_000L
        private const val WINDOW_MS = 180_000L
        private const val MANY = 4
    }
}

/** El control de carga de siempre, salvo en los directos: ahí manda la reserva de [tuner]. */
@OptIn(UnstableApi::class)
internal class LiveLoadControl(private val tuner: LiveTuner, private val clock: () -> Long) : DefaultLoadControl() {
    @Volatile
    var live = false
        set(value) {
            field = value
            since = 0L
        }

    @Volatile
    private var since = 0L

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        if (!live) return super.shouldStartPlayback(parameters)
        val now = clock()
        if (since == 0L) since = now
        val have = (parameters.bufferedDurationUs / 1000 / parameters.playbackSpeed).toLong()
        val need = tuner.reserveMs
        // Un servidor que da justo lo que se ve puede tardar en llenar la reserva: no se espera sin límite.
        val go = have >= need || (have >= MIN_MS && now - since > need + PATIENCE_MS)
        if (go) since = 0L
        return go
    }

    private companion object {
        const val MIN_MS = 3_000L
        const val PATIENCE_MS = 4_000L
    }
}
