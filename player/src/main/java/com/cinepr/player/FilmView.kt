package com.cinepr.player

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView

/**
 * Un vídeo que va dentro de la app, a pantalla completa y recortando lo que sobre. [onEnd] llega una
 * sola vez, también si el equipo no puede reproducirlo o tarda demasiado en empezar.
 */
@SuppressLint("ViewConstructor")
class FilmView(context: Context, private val video: Int, private val sound: Boolean, private val onEnd: () -> Unit) :
    TextureView(context), TextureView.SurfaceTextureListener {
    private var player: MediaPlayer? = null
    private var started = false
    private var ended = false
    private var videoWidth = 0
    private var videoHeight = 0

    /** Por dónde va, en milisegundos; 0 si no ha empezado. */
    val position: Int get() = if (started && !ended) runCatching { player?.currentPosition }.getOrNull() ?: 0 else 0

    init {
        surfaceTextureListener = this
        postDelayed({ if (!started) end() }, START_LIMIT_MS)
    }

    private fun end() {
        if (ended) return
        ended = true
        onEnd()
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        if (player != null || ended) return
        val p = MediaPlayer()
        player = p
        try {
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            p.setDataSource(context, Uri.parse("android.resource://${context.packageName}/$video"))
            p.setSurface(Surface(texture))
            p.setOnVideoSizeChangedListener { _, w, h ->
                videoWidth = w
                videoHeight = h
                fill()
            }
            p.setOnPreparedListener {
                val volume = if (sound && audible()) 0.9f else 0f
                it.setVolume(volume, volume)
                it.start()
                started = true
            }
            p.setOnCompletionListener { end() }
            p.setOnErrorListener { _, _, _ -> end(); true }
            p.prepareAsync()
        } catch (e: Exception) {
            post { end() }
        }
    }

    /** Un móvil en silencio o en vibración no debe sonar. */
    private fun audible() = (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).ringerMode == AudioManager.RINGER_MODE_NORMAL

    private fun fill() {
        val w = videoWidth
        val h = videoHeight
        if (w == 0 || h == 0 || width == 0 || height == 0) return
        val scale = maxOf(width.toFloat() / w, height.toFloat() / h)
        setTransform(Matrix().apply { setScale(w * scale / width, h * scale / height, width / 2f, height / 2f) })
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = fill()

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        release()
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    fun release() {
        ended = true
        player?.release()
        player = null
    }

    private companion object {
        const val START_LIMIT_MS = 5_000L
    }
}
