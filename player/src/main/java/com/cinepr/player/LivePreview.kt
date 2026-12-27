package com.cinepr.player

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.TextureView
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout

/** Un canal en pequeño y sin sonido. Hay que pararlo antes de abrirlo en grande: muchas cuentas solo admiten una conexión. */
@OptIn(UnstableApi::class)
@SuppressLint("ViewConstructor")
class LivePreview(context: Context) : FrameLayout(context) {
    private var player: ExoPlayer? = null
    private val frame = AspectRatioFrameLayout(context).apply { resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM }
    private val texture = TextureView(context)

    init {
        frame.addView(texture, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        addView(frame, LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
        isFocusable = false
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        alpha = 0f
    }

    fun play(url: String, headers: Map<String, String>) {
        stop()
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
            .setUserAgent(headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: "CinePR")
            .setDefaultRequestProperties(headers)
        val path = url.substringBefore('?').lowercase()
        player = ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(http)).build().apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .setMaxVideoSize(1280, 720).build()
            setVideoTextureView(texture)
            addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    animate().alpha(1f).setDuration(400).start()
                }

                override fun onVideoSizeChanged(size: VideoSize) {
                    if (size.height > 0) frame.setAspectRatio(size.width * size.pixelWidthHeightRatio / size.height)
                }

                // Es un adorno: si falla, se queda el marcador solo.
                override fun onPlayerError(error: PlaybackException) = stop()
            })
            setMediaItem(MediaItem.Builder().setUri(url).apply { if (path.endsWith(".m3u8")) setMimeType(MimeTypes.APPLICATION_M3U8) }.build())
            prepare()
            play()
        }
    }

    fun stop() {
        animate().cancel()
        alpha = 0f
        player?.release()
        player = null
    }
}
