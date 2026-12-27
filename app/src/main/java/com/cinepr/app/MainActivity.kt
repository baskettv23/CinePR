package com.cinepr.app

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.cinepr.app.ui.AppRoot
import com.cinepr.app.ui.CineTheme
import com.cinepr.app.ui.Curtain
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalCurtain
import com.cinepr.app.ui.LocalRoomTint
import com.cinepr.app.ui.LocalSettings
import com.cinepr.app.ui.SteadyScroll
import com.cinepr.core.Lang
import com.cinepr.core.Network
import com.cinepr.core.Season
import kotlinx.coroutines.launch
import java.util.Calendar

class MainActivity : ComponentActivity() {
    private lateinit var curtain: Curtain

    @OptIn(ExperimentalFoundationApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as CineApp).container
        lifecycleScope.launch {
            container.settings.flow.collect { s ->
                Network.metadataTtlHours = s.cacheHours
                container.cinemaMode = s.cinemaMode
                if (s.language != Lang.tag) {
                    Lang.tag = s.language
                    container.reloadMetadata()
                    // tr() no es estado de Compose: recrear la actividad repinta todos los textos.
                    recreate()
                }
            }
        }
        if (savedInstanceState == null) container.pendingLink.value = intent?.data
        val initial = container.initial
        // En las pruebas se puede acortar la espera del protector.
        val idle = if (BuildConfig.DEBUG) intent?.getIntExtra("reposo", 0) ?: 0 else 0
        val today = Calendar.getInstance()
        val date = (if (BuildConfig.DEBUG) intent?.getIntExtra("fecha", 0) ?: 0 else 0).takeIf { it > 0 }
            ?: ((today.get(Calendar.MONTH) + 1) * 100 + today.get(Calendar.DAY_OF_MONTH))
        curtain = Curtain(
            season = Season.of(date / 100, date % 100),
            intro = savedInstanceState == null && intent?.data == null && initial.intro && initial.animations,
            idleMs = if (idle > 0) idle * 1_000L else Curtain.IDLE_MS,
        )
        val tint = mutableStateOf<Color?>(null)
        setContent {
            val settings by container.settings.flow.collectAsStateWithLifecycle(container.initial)
            CompositionLocalProvider(LocalContainer provides container, LocalSettings provides settings, LocalCurtain provides curtain, LocalRoomTint provides tint, LocalBringIntoViewSpec provides SteadyScroll) {
                CineTheme(settings.theme) { AppRoot() }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        curtain.intercept(event.action == KeyEvent.ACTION_DOWN, event.action == KeyEvent.ACTION_UP) || super.dispatchKeyEvent(event)

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val a = event.actionMasked
        return curtain.intercept(a == MotionEvent.ACTION_DOWN, a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) || super.dispatchTouchEvent(event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        (application as CineApp).container.pendingLink.value = intent.data
    }
}
