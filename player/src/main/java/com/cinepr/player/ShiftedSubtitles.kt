package com.cinepr.player

import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.text.TextOutput

/**
 * ExoPlayer no sabe adelantar ni atrasar los subtítulos. Este envoltorio le dice al que los dibuja
 * que la película va en otro momento; así sirve igual para los del archivo y para los descargados.
 */
@OptIn(UnstableApi::class)
class ShiftedRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    /** Positivo: los subtítulos salen más tarde. Lo lee el hilo de reproducción. */
    @Volatile
    var offsetMs = 0L

    override fun buildTextRenderers(context: Context, output: TextOutput, outputLooper: Looper, extensionRendererMode: Int, out: ArrayList<Renderer>) {
        val made = ArrayList<Renderer>()
        super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, made)
        made.mapTo(out) { Shifted(it) }
    }

    private inner class Shifted(private val real: Renderer) : Renderer by real {
        override fun render(positionUs: Long, elapsedRealtimeUs: Long) = real.render(positionUs - offsetMs * 1_000, elapsedRealtimeUs)

        // Kotlin no delega los métodos con cuerpo de una interfaz de Java: hay que pasarlos a mano.
        override fun getDurationToProgressUs(positionUs: Long, elapsedRealtimeUs: Long) = real.getDurationToProgressUs(positionUs, elapsedRealtimeUs)
        override fun enableMayRenderStartOfStream() = real.enableMayRenderStartOfStream()
        override fun setPlaybackSpeed(currentPlaybackSpeed: Float, targetPlaybackSpeed: Float) = real.setPlaybackSpeed(currentPlaybackSpeed, targetPlaybackSpeed)
        override fun release() = real.release()
    }
}
