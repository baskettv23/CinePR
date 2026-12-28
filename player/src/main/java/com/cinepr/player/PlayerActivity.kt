package com.cinepr.player

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.core.content.res.ResourcesCompat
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
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import com.cinepr.core.AppSettings
import com.cinepr.core.Lang
import com.cinepr.core.Library
import com.cinepr.core.SettingsStore
import com.cinepr.core.SubtitleLook
import com.cinepr.core.tr
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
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
    private lateinit var item: PlayItem
    private lateinit var http: DefaultHttpDataSource.Factory
    private lateinit var titleView: TextView
    private lateinit var nextButton: TextView
    private lateinit var nextCard: TextView
    private var session: PlaySession? = null
    private var switching: Job? = null
    private var preparing: Deferred<PlayItem?>? = null
    private var nextCancelled = false
    private var subtitlesDecided = false
    private var lastPosition = 0L
    private lateinit var renderers: ShiftedRenderersFactory
    private lateinit var panel: SubtitlePanel
    private var look = AppSettings()
    private lateinit var sleepButton: TextView
    private lateinit var sleepCard: TextView

    /** Momento en que se detiene, en tiempo desde el arranque del equipo; 0 = sin apagado. */
    private var sleepAt = 0L
    private var sleepAfterEpisode = false
    private var swallowing = false
    private var preroll: Preroll? = null
    private lateinit var pauseCard: PauseCard
    private var lastInputAt = 0L
    private var pausedAt = 0L
    private val tuner = LiveTuner()
    private lateinit var loads: LiveLoadControl

    /** El directo actual ya llegó a verse: si vuelve a cargar, es un corte. */
    private var liveSeen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val saved = savedInstanceState ?: intent.extras
        item = readItem(saved) ?: return finish()
        // Si Android recreó solo esta actividad, el idioma elegido no estaría cargado y la sesión se habrá perdido.
        intent.getStringExtra(LANGUAGE)?.let { Lang.tag = it }
        session = PlayerBridge.session?.takeIf { it.current.url == item.url }
        accent = intent.getIntExtra(ACCENT, Color.WHITE)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
        buildUi()
        buildPlayer()
        if (savedInstanceState == null) presentFilm()
        play(item, savedInstanceState?.getLong(POSITION))
        val store = SettingsStore(applicationContext)
        lifecycleScope.launch {
            store.flow.collect {
                look = it
                applyLook()
                if (panel.visibility == View.VISIBLE) refreshPanel()
            }
        }
        lifecycleScope.launch {
            var seconds = 0
            while (isActive) {
                delay(1_000)
                if (player.isPlaying) {
                    lastPosition = player.currentPosition
                    if (++seconds % 10 == 0) saveProgress()
                }
                watchLive()
                watchForNext()
                watchSleep()
                watchPause()
            }
        }
    }

    private fun buildPlayer() {
        http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
        renderers = ShiftedRenderersFactory(this).apply { setEnableDecoderFallback(true) }
        loads = LiveLoadControl(tuner, SystemClock::elapsedRealtime)
        player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(
                // Más lejos del instante actual hay más vídeo ya publicado que guardar. Se ve unos segundos después.
                DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)).setLiveTargetOffsetMs(20_000).setLiveMinSpeed(1f).setLiveMaxSpeed(1f),
            )
            .setLoadControl(loads)
            // Sin esto, algunas teles bajan la potencia del wifi mientras se ve algo.
            .setWakeMode(C.WAKE_MODE_NETWORK)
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
                    liveSeen = item.live
                    tuner.playing()
                    message.visibility = View.GONE
                    pauseCard.hide()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_BUFFERING && liveSeen && player.playWhenReady) {
                    liveSeen = false
                    if (tuner.stalled(SystemClock.elapsedRealtime()) == LiveTuner.Step.SWITCH) switchLive()
                } else if (playbackState == Player.STATE_ENDED && item.live) {
                    // Un directo no se acaba: el servidor cortó.
                    dropped(tr("El canal dejó de emitir", "The channel stopped"))
                } else if (playbackState == Player.STATE_ENDED) {
                    saveProgress()
                    if (session?.nextLabel != null && !nextCancelled && !sleepAfterEpisode) playNext() else finish()
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                decideSubtitles(tracks)
                if (panel.visibility == View.VISIBLE) refreshPanel()
            }
        })
        view.player = player
    }

    private fun play(next: PlayItem, position: Long?) {
        item = next
        playKey = next.playKey
        nextCancelled = false
        subtitlesDecided = false
        preparing = null
        // Cada versión tiene su propio desfase.
        renderers.offsetMs = 0
        nextCard.visibility = View.GONE
        titleView.text = next.label
        loads.live = next.live
        liveSeen = false
        if (next.live) tuner.changed()
        // En un directo, esperar medio minuto a un servidor mudo es peor que volver a llamar.
        http.setConnectTimeoutMs(if (next.live) 10_000 else 15_000).setReadTimeoutMs(if (next.live) 12_000 else 30_000)
        http.setUserAgent(next.headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: "CinePR")
            .setDefaultRequestProperties(next.headers)
        val path = next.url.substringBefore('?').lowercase(Locale.ROOT)
        val media = MediaItem.Builder().setUri(next.url)
            .apply { if (path.endsWith(".m3u8") || path.endsWith(".m3u")) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .setSubtitleConfigurations(
                next.subtitles.map {
                    MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(File(it.path)))
                        .setMimeType(MimeTypes.APPLICATION_SUBRIP).setLanguage(it.language).setLabel(it.label).build()
                },
            )
            .build()
        // Cada vídeo decide sus pistas: lo elegido a mano en el anterior no sirve para este.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()
        val start = position ?: playKey?.let { Library.get(this).resumePosition(it) } ?: 0L
        lastPosition = start
        if (next.live) player.setMediaItem(media) else player.setMediaItem(media, start)
        player.prepare()
        // Con el telón delante se va cargando, sin empezar.
        player.playWhenReady = preroll == null
    }

    /** Subtítulos solo si el audio que suena no está en el idioma de la app. Se decide una vez por vídeo. */
    private fun decideSubtitles(tracks: Tracks) {
        if (subtitlesDecided || tracks.isEmpty) return
        subtitlesDecided = true
        val language = Lang.tag.substringBefore('-')
        var audio: String? = null
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (i in 0 until group.length) if (group.isTrackSelected(i)) audio = group.getTrackFormat(i).language
        }
        val own = if (audio == null || audio == "und") item.ownLanguage else audio.startsWith(language)
        if (own || !item.autoSubtitles) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        }
    }

    // ---------- Siguiente episodio y otro enlace ----------

    /** Cerca del final busca el siguiente episodio y, en los últimos segundos, lo anuncia. */
    private fun watchForNext() {
        val label = session?.nextLabel
        nextButton.visibility = if (label != null) View.VISIBLE else View.GONE
        if (label == null || nextCancelled || sleepAfterEpisode || switching?.isActive == true || player.duration <= 0) return
        val left = player.duration - player.currentPosition
        if (left < PREPARE_MS && preparing == null) prepareNext()
        if (left < ANNOUNCE_MS && player.isPlaying) {
            nextCard.text = tr("Sigue $label en ${left / 1000} s", "$label starts in ${left / 1000} s") + "\n" + tr("OK para verlo ya. Atrás para cancelar", "OK to play now. Back to cancel")
            if (nextCard.visibility != View.VISIBLE) {
                nextCard.visibility = View.VISIBLE
                if (panel.visibility != View.VISIBLE) nextCard.requestFocus()
            }
        } else if (left >= ANNOUNCE_MS) {
            nextCard.visibility = View.GONE
        }
    }

    // ---------- Función de cine ----------

    private fun presentFilm() {
        val video = intent.getIntExtra(CURTAIN, 0)
        if (video == 0) return
        val font = intent.getIntExtra(FONT, 0).takeIf { it != 0 }?.let { runCatching { ResourcesCompat.getFont(this, it) }.getOrNull() }
        val film = Preroll(this, video, item.label, font) { endPreroll(start = true) }
        preroll = film
        // Parado tras el telón, el reproductor enseñaría sus controles. Ocultarlos con su animación
        // los deja a medias, así que se quitan del todo hasta que empiece la película.
        view.useController = false
        bar.visibility = View.GONE
        addContentView(film, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    private fun endPreroll(start: Boolean) {
        val film = preroll ?: return
        preroll = null
        (film.parent as? ViewGroup)?.removeView(film)
        if (start) player.play()
        view.useController = true
    }

    // ---------- Pausa ----------

    /** Tras unos segundos en pausa sin tocar nada, enseña la tarjeta; a los diez minutos deja dormir la pantalla. */
    private fun watchPause() {
        val now = SystemClock.elapsedRealtime()
        val paused = !player.playWhenReady && player.playbackState == Player.STATE_READY && preroll == null
        if (!paused) {
            if (pausedAt != 0L) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            pausedAt = 0L
            return
        }
        if (pausedAt == 0L) pausedAt = now
        val quiet = now - maxOf(pausedAt, lastInputAt)
        if (quiet > SCREEN_OFF_MS) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (pauseCard.visibility == View.VISIBLE) return pauseCard.update(player.currentPosition, player.duration)
        val card = item.card ?: return
        val free = panel.visibility != View.VISIBLE && message.visibility != View.VISIBLE && nextCard.visibility != View.VISIBLE && hasWindowFocus()
        if (look.pauseCard && free && quiet > PAUSE_CARD_MS) pauseCard.show(card, accent, player.currentPosition, player.duration)
    }

    /** true si la pulsación quitó la tarjeta. OK y las teclas de reproducir siguen además con la película. */
    private fun leavePause(play: Boolean): Boolean {
        lastInputAt = SystemClock.elapsedRealtime()
        if (pausedAt != 0L) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (pauseCard.visibility != View.VISIBLE) return false
        pauseCard.hide()
        swallowing = true
        if (play) player.play()
        return true
    }

    // ---------- Apagado automático ----------

    private fun chooseSleep() {
        val minutes = listOfNotNull(1.takeIf { applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 }, 15, 30, 45, 60, 90)
        val episode = session?.nextLabel != null
        val labels = listOf(tr("No apagar", "Off")) + minutes.map { tr("En $it minutos", "In $it minutes") } +
            listOfNotNull(tr("Al terminar este episodio", "When this episode ends").takeIf { episode })
        choose(labels, if (sleepAfterEpisode) labels.lastIndex else if (sleepAt == 0L) 0 else -1) { which ->
            sleepAfterEpisode = episode && which == labels.lastIndex
            sleepAt = if (which in 1..minutes.size) SystemClock.elapsedRealtime() + minutes[which - 1] * 60_000L else 0L
            if (sleepAfterEpisode) nextCard.visibility = View.GONE
            watchSleep()
        }
    }

    private fun watchSleep() {
        val left = sleepAt - SystemClock.elapsedRealtime()
        sleepButton.text = when {
            sleepAfterEpisode -> tr("Apagado al final", "Sleep at end")
            sleepAt == 0L -> tr("Apagado", "Sleep")
            else -> tr("Apagado ${left.coerceAtLeast(0) / 60_000 + 1} min", "Sleep ${left.coerceAtLeast(0) / 60_000 + 1} min")
        }
        if (sleepAt != 0L && left <= 0) {
            saveProgress()
            player.pause()
            finish()
            return
        }
        val warn = sleepAt != 0L && left < SLEEP_WARN_MS
        if (warn) sleepCard.text = tr("Se detendrá en ${left / 1000 + 1} s", "Stopping in ${left / 1000 + 1} s") + "\n" + tr("Pulsa cualquier botón para seguir viendo", "Press any button to keep watching")
        sleepCard.visibility = if (warn) View.VISIBLE else View.GONE
    }

    /** Con el aviso en pantalla, cualquier pulsación significa que alguien sigue ahí. */
    private fun stillAwake(down: Boolean, up: Boolean): Boolean {
        if (down && sleepCard.visibility == View.VISIBLE) {
            sleepAt = 0L
            watchSleep()
            swallowing = true
            return true
        }
        if (down && preroll != null) {
            endPreroll(start = true)
            swallowing = true
            return true
        }
        if (!swallowing) return false
        if (up) swallowing = false
        return true
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val a = event.actionMasked
        if (a == MotionEvent.ACTION_DOWN && leavePause(play = false)) return true
        return stillAwake(a == MotionEvent.ACTION_DOWN, a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) || super.dispatchTouchEvent(event)
    }

    private fun prepareNext(): Deferred<PlayItem?> {
        val job = lifecycleScope.async { session?.prepareNext() }
        preparing = job
        return job
    }

    private fun playNext() {
        if (switching?.isActive == true) return
        nextCard.visibility = View.GONE
        saveProgress()
        player.pause()
        show(tr("Buscando el siguiente episodio", "Finding the next episode"), retry = false)
        switching = lifecycleScope.launch {
            val next = (preparing ?: prepareNext()).await()
            if (next == null) {
                Toast.makeText(this@PlayerActivity, tr("El siguiente episodio no está listo en ninguna fuente", "The next episode isn't ready in any source"), Toast.LENGTH_LONG).show()
                finish()
            } else {
                message.visibility = View.GONE
                session?.started(next)
                play(next, null)
            }
        }
    }

    /** Sigue por donde iba con otro resultado de la misma película o episodio. */
    private fun switchLink(reason: String) {
        val s = session
        if (s == null || switching?.isActive == true) return show(reason, retry = true)
        show(tr("Ese enlace falló. Probando otro", "That link failed. Trying another"), retry = false)
        switching = lifecycleScope.launch {
            val other = s.alternative()
            if (other == null) {
                show(reason, retry = true)
            } else {
                message.visibility = View.GONE
                play(other, lastPosition.takeIf { it > 0 })
            }
        }
    }

    private fun show(text: String, retry: Boolean) {
        message.text = if (retry) "$text\n\n" + tr("Pulsa para reintentar", "Press to retry") else text
        message.isClickable = retry
        message.visibility = View.VISIBLE
        if (retry) message.requestFocus()
    }

    /** Vuelve a llamar al mismo canal. La primera vez casi al momento; después, dejando respirar al servidor. */
    private fun reconnect() {
        retries++
        liveSeen = false
        tuner.playing()
        val same = item
        view.postDelayed({
            if (!isDestroyed && item === same) {
                player.stop()
                player.seekToDefaultPosition()
                player.prepare()
            }
        }, if (retries == 1) 300L else 1_500L * (retries - 1))
    }

    /** El canal se cayó: se reconecta, y si le pasa a menudo se prueba por otro lado. */
    private fun dropped(reason: String) {
        val often = liveSeen && tuner.stalled(SystemClock.elapsedRealtime()) == LiveTuner.Step.SWITCH
        when {
            often -> switchLive()
            retries < 3 -> reconnect()
            else -> switchLink(reason)
        }
    }

    /** Se ve, pero a tirones: se prueba otro formato u otro canal igual. Si no hay, se sigue con este y más reserva. */
    private fun switchLive() {
        if (switching?.isActive == true) return
        val before = item
        switching = lifecycleScope.launch {
            val other = session?.alternative()
            if (other == null) {
                tuner.changed()
                reconnect()
            } else {
                val text = if (other.label == before.label) tr("Se cortaba mucho. Probando otra señal del canal", "It kept cutting out. Trying another feed")
                else tr("Se cortaba mucho. Cambiando a ${other.label}", "It kept cutting out. Switching to ${other.label}")
                Toast.makeText(this@PlayerActivity, text, Toast.LENGTH_LONG).show()
                play(other, null)
            }
        }
    }

    private fun watchLive() {
        if (!item.live || !player.playWhenReady || player.playbackState != Player.STATE_BUFFERING || switching?.isActive == true) return
        if (tuner.loading(SystemClock.elapsedRealtime(), player.totalBufferedDuration) != LiveTuner.Step.RECONNECT) return
        if (retries < 2) reconnect() else switchLink(tr("El canal no responde", "The channel isn't responding"))
    }

    private fun onError(error: PlaybackException) {
        // Tras una pausa larga, el directo ya no guarda ese momento: se sigue desde ahora.
        if (item.live && error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && retries < 3) return reconnect()
        if (item.live && retries < 3) {
            // «No existe» no va a cambiar. Otro rechazo, sí: la cuenta puede tener aún ocupada su única conexión.
            val status = generateSequence<Throwable>(error) { it.cause }.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
            if (error.errorCode in 2000..2999 && status != 404 && status != 410) return dropped(tr("Se perdió la conexión", "The connection was lost"))
            // Un trozo dañado en un canal que ya se veía.
            if (liveSeen && error.errorCode in 3000..3999) return dropped(tr("La señal del canal llega dañada", "The channel's signal is damaged"))
        }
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
        switchLink(reason)
    }

    // ---------- Interfaz ----------

    private fun buildUi() {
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
        titleView = label("", 18f).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        bar.addView(titleView, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        nextButton = button(tr("Siguiente", "Next")) { playNext() }.apply { visibility = View.GONE }
        bar.addView(nextButton)
        bar.addView(button("Audio") { chooseTrack(C.TRACK_TYPE_AUDIO) })
        bar.addView(button(tr("Subtítulos", "Subtitles")) { openPanel() })
        bar.addView(button(tr("Velocidad", "Speed")) { chooseSpeed() })
        bar.addView(button(tr("Pantalla", "Screen")) { nextAspect() })
        sleepButton = button(tr("Apagado", "Sleep")) { chooseSleep() }
        bar.addView(sleepButton)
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
        nextCard = label("", 17f).apply {
            setPadding(dp(22), dp(16), dp(22), dp(16))
            background = focusable(0xF0181818.toInt())
            isFocusable = true
            visibility = View.GONE
            setOnClickListener { playNext() }
        }
        root.addView(
            nextCard,
            FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply { setMargins(dp(24), dp(24), dp(32), dp(96)) },
        )
        val store = SettingsStore(applicationContext)
        panel = SubtitlePanel(
            this, ::focusable,
            onTrack = { chooseTrack(C.TRACK_TYPE_TEXT) },
            onLook = { change -> lifecycleScope.launch { store.update(change) } },
            onOffset = { renderers.offsetMs = it; refreshPanel() },
            onClose = ::closePanel,
        )
        root.addView(
            panel,
            FrameLayout.LayoutParams(dp(330), WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { setMargins(dp(24), dp(20), dp(24), dp(20)) },
        )
        sleepCard = label("", 17f).apply {
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(16), dp(22), dp(16))
            background = focusable(0xF0181818.toInt())
            visibility = View.GONE
        }
        root.addView(sleepCard, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(88) })
        pauseCard = PauseCard(this, intent.getIntExtra(FONT, 0).takeIf { it != 0 }?.let { runCatching { ResourcesCompat.getFont(this, it) }.getOrNull() })
        root.addView(pauseCard, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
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

    // ---------- Subtítulos ----------

    private fun openPanel() {
        refreshPanel()
        view.hideController()
    }

    private fun closePanel() {
        panel.visibility = View.GONE
        view.requestFocus()
    }

    private fun refreshPanel() = panel.show(look, renderers.offsetMs, currentSubtitle())

    private fun currentSubtitle(): String {
        for (group in player.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_TEXT) continue
            for (i in 0 until group.length) if (group.isTrackSelected(i)) return trackName(group.getTrackFormat(i), i)
        }
        return tr("Sin subtítulos", "No subtitles")
    }

    private fun applyLook() {
        val color = SubtitleLook.colors.getOrElse(look.subtitleColor) { SubtitleLook.colors[0] }.first.toInt()
        val box = SubtitleLook.backgrounds.getOrElse(look.subtitleBox) { SubtitleLook.backgrounds[0] }.first.toInt()
        val size = SubtitleLook.sizes.getOrElse(look.subtitleSize) { SubtitleLook.sizes[1] }.first
        view.subtitleView?.apply {
            // Algunos archivos traen sus propios colores: si se eligió uno, manda el elegido.
            setApplyEmbeddedStyles(look.subtitleColor == 0)
            setApplyEmbeddedFontSizes(false)
            setStyle(CaptionStyleCompat(color, box, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, Typeface.DEFAULT_BOLD))
            setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * size)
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
        val language = f.language?.takeIf { it != "und" }?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.forLanguageTag(Lang.tag)).replaceFirstChar { c -> c.uppercase() } }
        val channels = f.channelCount.takeIf { it > 0 }?.let { tr("$it canales", "$it channels") }
        return listOfNotNull(f.label, language?.takeIf { f.label?.contains(it, ignoreCase = true) != true }, channels).distinct().joinToString(", ").ifEmpty { tr("Pista", "Track") + " ${position + 1}" }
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
        val volume = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || event.keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
        if (!volume && event.action == KeyEvent.ACTION_DOWN && leavePause(play = event.keyCode in RESUME)) return true
        val leaving = event.keyCode == KeyEvent.KEYCODE_BACK && preroll != null
        if (!leaving && stillAwake(event.action == KeyEvent.ACTION_DOWN, event.action == KeyEvent.ACTION_UP)) return true
        // Las teclas de pausa del mando funcionan esté donde esté el foco.
        val wanted = when (event.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY -> true
            KeyEvent.KEYCODE_MEDIA_PAUSE -> false
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> !player.playWhenReady
            else -> null
        }
        if (wanted != null) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                player.playWhenReady = wanted
                if (!wanted) view.showController()
            }
            return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK && panel.visibility == View.VISIBLE) {
            if (event.action == KeyEvent.ACTION_UP) closePanel()
            return true
        }
        if (panel.visibility == View.VISIBLE && !panel.hasFocus() && event.keyCode in DPAD) {
            if (event.action == KeyEvent.ACTION_UP) panel.takeFocus()
            return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK && nextCard.visibility == View.VISIBLE) {
            if (event.action == KeyEvent.ACTION_UP) {
                nextCancelled = true
                nextCard.visibility = View.GONE
                view.requestFocus()
            }
            return true
        }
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
        if (::player.isInitialized) {
            writeItem(outState, item)
            outState.putLong(POSITION, player.currentPosition)
        }
    }

    override fun onStop() {
        super.onStop()
        if (::player.isInitialized) {
            endPreroll(start = false)
            saveProgress()
            player.pause()
        }
    }

    override fun onDestroy() {
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }

    companion object {
        private val DPAD = KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER
        private const val ITEM = "item"
        private const val HEADERS = "headers"
        private const val SUBTITLES = "subtitles"
        private const val ACCENT = "accent"
        private const val LANGUAGE = "language"
        private const val CURTAIN = "curtain"
        private const val FONT = "font"
        private const val POSITION = "position"

        /** Se empieza a buscar el siguiente dos minutos y medio antes del final. */
        private const val PREPARE_MS = 150_000L
        private const val ANNOUNCE_MS = 25_000L
        private const val SLEEP_WARN_MS = 30_000L
        private const val PAUSE_CARD_MS = 8_000L
        private const val SCREEN_OFF_MS = 600_000L
        private val RESUME = setOf(
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_BUTTON_A,
        )
        private const val CARD = "card"

        /** [curtain] es el vídeo que presenta la película, o 0; [font], la letra del título. */
        fun intent(context: Context, item: PlayItem, accent: Int, curtain: Int = 0, font: Int = 0): Intent =
            Intent(context, PlayerActivity::class.java)
                .putExtras(Bundle().also { writeItem(it, item) })
                .putExtra(ACCENT, accent)
                .putExtra(LANGUAGE, Lang.tag)
                .putExtra(CURTAIN, curtain)
                .putExtra(FONT, font)

        private fun writeItem(b: Bundle, i: PlayItem) {
            b.putStringArray(ITEM, arrayOf(i.url, i.label, i.playKey, i.ownLanguage.toString(), i.autoSubtitles.toString(), i.live.toString()))
            b.putSerializable(HEADERS, HashMap(i.headers))
            b.putSerializable(SUBTITLES, ArrayList(i.subtitles))
            b.putSerializable(CARD, i.card)
        }

        @Suppress("DEPRECATION", "UNCHECKED_CAST")
        private fun readItem(b: Bundle?): PlayItem? {
            val a = b?.getStringArray(ITEM) ?: return null
            return PlayItem(
                url = a[0],
                label = a[1],
                playKey = a[2],
                headers = (b.getSerializable(HEADERS) as? HashMap<String, String>).orEmpty(),
                subtitles = (b.getSerializable(SUBTITLES) as? ArrayList<PlayerSubtitle>).orEmpty(),
                ownLanguage = a[3] == "true",
                autoSubtitles = a[4] == "true",
                live = a.getOrNull(5) == "true",
                card = b.getSerializable(CARD) as? TitleCard,
            )
        }
    }
}
