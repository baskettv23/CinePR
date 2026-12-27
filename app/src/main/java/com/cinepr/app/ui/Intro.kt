package com.cinepr.app.ui

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.viewinterop.AndroidView
import com.cinepr.app.R
import kotlinx.coroutines.delay

private const val FADE_MS = 700
private const val START_LIMIT_MS = 5_000L

/**
 * Entrada de cine: un vídeo propio con su música en el mismo archivo, para que imagen y sonido no
 * se separen aunque el equipo tenga las animaciones aceleradas. Cualquier tecla la salta, y si el
 * equipo no puede reproducirla se pasa al menú.
 */
@Composable
fun Intro(onEnd: () -> Unit) {
    BackHandler(onBack = onEnd)
    val context = LocalContext.current
    val sound = LocalSettings.current.introSound
    val wide = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    val film = remember { IntroFilm(context, if (wide) R.raw.entrada_wide else R.raw.entrada_tall, sound) }
    var cover by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(film.ended) {
        if (!film.ended) return@LaunchedEffect
        // El vídeo acaba en negro; el menú aparece por debajo. Con reloj propio, no con el de las animaciones.
        val start = withFrameNanos { it }
        while (cover > 0f) cover = 1f - (withFrameNanos { it } - start) / 1_000_000f / FADE_MS
        onEnd()
    }
    LaunchedEffect(Unit) {
        delay(START_LIMIT_MS)
        if (!film.started) film.ended = true
    }
    Box(Modifier.fillMaxSize().clearAndSetSemantics { }.graphicsLayer { alpha = cover.coerceIn(0f, 1f) }.background(Color.Black)) {
        AndroidView(factory = { film.view }, modifier = Modifier.fillMaxSize(), onRelease = { film.release() })
    }
}

/** Reproduce el vídeo llenando la pantalla, recortando lo que sobre. */
private class IntroFilm(private val context: Context, private val video: Int, private val sound: Boolean) : TextureView.SurfaceTextureListener {
    var started by mutableStateOf(false)
    var ended by mutableStateOf(false)
    private var player: MediaPlayer? = null
    val view = TextureView(context).also { it.surfaceTextureListener = this }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        if (player != null || ended) return
        val p = MediaPlayer()
        player = p
        try {
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            p.setDataSource(context, Uri.parse("android.resource://${context.packageName}/$video"))
            p.setSurface(Surface(texture))
            p.setOnVideoSizeChangedListener { _, w, h -> fill(w, h) }
            p.setOnPreparedListener {
                val volume = if (sound && audible()) 0.9f else 0f
                it.setVolume(volume, volume)
                it.start()
                started = true
            }
            p.setOnCompletionListener { ended = true }
            p.setOnErrorListener { _, _, _ -> ended = true; true }
            p.prepareAsync()
        } catch (e: Exception) {
            ended = true
        }
    }

    /** Un móvil en silencio o en vibración no debe sonar. */
    private fun audible() = (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).ringerMode == AudioManager.RINGER_MODE_NORMAL

    private var videoWidth = 0
    private var videoHeight = 0

    private fun fill(w: Int, h: Int) {
        videoWidth = w
        videoHeight = h
        val vw = view.width.toFloat()
        val vh = view.height.toFloat()
        if (w == 0 || h == 0 || vw == 0f || vh == 0f) return
        val scale = maxOf(vw / w, vh / h)
        view.setTransform(Matrix().apply { setScale(w * scale / vw, h * scale / vh, vw / 2, vh / 2) })
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = fill(videoWidth, videoHeight)

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        release()
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    fun release() {
        player?.release()
        player = null
    }
}
