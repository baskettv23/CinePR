package com.cinepr.player

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.cinepr.core.Lang
import com.cinepr.core.Library
import com.cinepr.core.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/** Reproductor sobre ExoPlayer: HTTP directo (MP4, MKV, WebM, TS…) y HLS, con mando a distancia y reanudación. */
@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {
    private lateinit var player: ExoPlayer
    private lateinit var view: PlayerView
    private lateinit var bar: LinearLayout
    private lateinit var message: TextView
    private var playKey: String? = null
    private var accent = Color.WHITE
    private var retries = 0
    private var aspect = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(URL) ?: return finish()
        // Si Android recreó solo esta actividad, el idioma elegido no estaría cargado.
        intent.getStringExtra(LANGUAGE)?.let { Lang.tag = it }
        playKey = intent.getStringExtra(KEY)
        accent = intent.getIntExtra(ACCENT, Color.WHITE)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
        buildUi(intent.getStringExtra(TITLE).orEmpty())
        buildPlayer()
        play(url, savedInstanceState?.getLong(POSITION))
        lifecycleScope.launch {
            while (isActive) {
                delay(10_000)
                if (player.isPlaying) saveProgress()
            }
        }
    }

    private fun buildPlayer() {
        @Suppress("DEPRECATION", "UNCHECKED_CAST")
        val headers = (intent.getSerializableExtra(HEADERS) as? HashMap<String, String>).orEmpty()
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: "CinePR")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
            .setDefaultRequestProperties(headers)
        player = ExoPlayer.Builder(this, DefaultRenderersFactory(this).setEnableDecoderFallback(true))
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)))
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        val language = Lang.tag.substringBefore('-')
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage(language)
            .setPreferredTextLanguage(language)
            .build()
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) = onError(error)
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    retries = 0
                    message.visibility = View.GONE
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    saveProgress()
                    finish()
                }
            }
        })
        view.player = player
    }

    private fun play(url: String, restored: Long?) {
        val path = url.substringBefore('?').lowercase(Locale.ROOT)
        val item = MediaItem.Builder().setUri(url)
            .apply { if (path.endsWith(".m3u8") || path.endsWith(".m3u")) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .build()
        val start = restored ?: playKey?.let { Library.get(this).resumePosition(it) } ?: 0L
        player.setMediaItem(item, start)
        player.prepare()
        player.playWhenReady = true
    }

    private fun onError(error: PlaybackException) {
        // Los códigos 2000-2999 son de red: se reintenta tres veces antes de avisar.
        if (error.errorCode in 2000..2999 && error.errorCode != PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS && retries < 3) {
            retries++
            view.postDelayed({ if (!isDestroyed) player.prepare() }, 1_500L * retries)
            return
        }
        val reason = when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                tr("El servidor rechazó el enlace. Puede haber caducado", "The server refused the link. It may have expired")
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> tr("Se perdió la conexión", "The connection was lost")
            in 3000..3999 -> tr("Este enlace no es un vídeo compatible", "This link isn't a supported video")
            in 4000..4999 -> tr("Este equipo no puede decodificar el vídeo. Prueba otra calidad", "This device can't decode the video. Try another quality")
            else -> error.errorCodeName
        }
        message.text = "$reason\n\n" + tr("Pulsa para reintentar", "Press to retry")
        message.visibility = View.VISIBLE
        message.requestFocus()
    }

    // ---------- Interfaz ----------

    private fun buildUi(title: String) {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        view = PlayerView(this).apply {
            controllerShowTimeoutMs = 4_000
            setShowNextButton(false)
            setShowPreviousButton(false)
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
        }
        root.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(24))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xE6000000.toInt(), 0))
        }
        bar.addView(
            label(title, 18f).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
        )
        bar.addView(button("Audio") { chooseTrack(C.TRACK_TYPE_AUDIO) })
        bar.addView(button(tr("Subtítulos", "Subtitles")) { chooseTrack(C.TRACK_TYPE_TEXT) })
        bar.addView(button(tr("Velocidad", "Speed")) { chooseSpeed() })
        bar.addView(button(tr("Pantalla", "Screen")) { nextAspect() })
        root.addView(bar, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))

        message = label("", 18f).apply {
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(22), dp(28), dp(22))
            background = focusable(0xF0181818.toInt())
            isFocusable = true
            visibility = View.GONE
            setOnClickListener {
                visibility = View.GONE
                retries = 0
                player.prepare()
                player.play()
            }
        }
        root.addView(message, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        setContentView(root)
        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { bar.visibility = it })
        view.requestFocus()
    }

    private fun label(value: String, size: Float) = TextView(this).apply {
        text = value
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
    }

    private fun button(value: String, onClick: () -> Unit) = label(value, 14f).apply {
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = focusable(0x33FFFFFF)
        isFocusable = true
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(10) }
    }

    /** Fondo con borde del color del tema cuando el mando está encima. */
    private fun focusable(color: Int) = StateListDrawable().apply {
        fun shape(stroke: Boolean) = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(8).toFloat()
            if (stroke) setStroke(dp(3), accent)
        }
        addState(intArrayOf(android.R.attr.state_focused), shape(true))
        addState(intArrayOf(), shape(false))
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    // ---------- Pistas, velocidad y pantalla ----------

    private class Option(val label: String, val group: Tracks.Group?, val index: Int)

    private fun chooseTrack(type: Int) {
        val options = mutableListOf<Option>()
        if (type == C.TRACK_TYPE_TEXT) options += Option(tr("Sin subtítulos", "No subtitles"), null, -1)
        for (group in player.currentTracks.groups) {
            if (group.type != type) continue
            for (i in 0 until group.length) {
                if (group.isTrackSupported(i)) options += Option(trackName(group.getTrackFormat(i), options.size), group, i)
            }
        }
        if (options.none { it.group != null }) {
            Toast.makeText(this, tr("Este vídeo no trae pistas para elegir", "This video has no tracks to choose from"), Toast.LENGTH_SHORT).show()
            return
        }
        val current = options.indexOfFirst { it.group?.isTrackSelected(it.index) == true }.coerceAtLeast(0)
        choose(options.map { it.label }, current) { which ->
            val option = options[which]
            val params = player.trackSelectionParameters.buildUpon()
            val group = option.group
            if (group == null) {
                params.setTrackTypeDisabled(type, true)
            } else {
                params.setTrackTypeDisabled(type, false)
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.index))
            }
            player.trackSelectionParameters = params.build()
        }
    }

    private fun trackName(f: Format, position: Int): String {
        val language = f.language?.takeIf { it != "und" }?.let { Locale.forLanguageTag(it).displayLanguage }
        val channels = f.channelCount.takeIf { it > 0 }?.let { tr("$it canales", "$it channels") }
        return listOfNotNull(f.label, language, channels).distinct().joinToString(", ").ifEmpty { tr("Pista", "Track") + " ${position + 1}" }
    }

    private fun chooseSpeed() {
        val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        choose(speeds.map { "${it}x" }, speeds.indexOf(player.playbackParameters.speed)) { player.setPlaybackSpeed(speeds[it]) }
    }

    private fun choose(labels: List<String>, current: Int, onPick: (Int) -> Unit) {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setSingleChoiceItems(labels.toTypedArray(), current) { dialog, which ->
                onPick(which)
                dialog.dismiss()
            }
            .show()
    }

    private fun nextAspect() {
        val modes = listOf(
            AspectRatioFrameLayout.RESIZE_MODE_FIT to tr("Ajustar", "Fit"),
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM to tr("Recortar", "Crop"),
            AspectRatioFrameLayout.RESIZE_MODE_FILL to tr("Estirar", "Stretch"),
        )
        aspect = (aspect + 1) % modes.size
        view.resizeMode = modes[aspect].first
        Toast.makeText(this, modes[aspect].second, Toast.LENGTH_SHORT).show()
    }

    /** PlayerView gestiona flechas, OK y teclas multimedia; con los controles ocultos, OK los muestra. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_MENU && event.action == KeyEvent.ACTION_DOWN) {
            nextAspect()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    // ---------- Ciclo de vida ----------

    private fun saveProgress() {
        val key = playKey ?: return
        if (player.duration > 0) Library.get(this).saveProgress(key, player.currentPosition, player.duration)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::player.isInitialized) outState.putLong(POSITION, player.currentPosition)
    }

    override fun onStop() {
        super.onStop()
        if (::player.isInitialized) {
            saveProgress()
            player.pause()
        }
    }

    override fun onDestroy() {
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }

    companion object {
        private const val URL = "url"
        private const val TITLE = "title"
        private const val KEY = "key"
        private const val HEADERS = "headers"
        private const val ACCENT = "accent"
        private const val LANGUAGE = "language"
        private const val POSITION = "position"

        fun intent(context: Context, url: String, title: String, playKey: String?, headers: Map<String, String>, accent: Int): Intent =
            Intent(context, PlayerActivity::class.java)
                .putExtra(URL, url)
                .putExtra(TITLE, title)
                .putExtra(KEY, playKey)
                .putExtra(HEADERS, HashMap(headers))
                .putExtra(ACCENT, accent)
                .putExtra(LANGUAGE, Lang.tag)
    }
}
