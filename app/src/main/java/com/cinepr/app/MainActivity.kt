package com.cinepr.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.cinepr.app.ui.AppRoot
import com.cinepr.app.ui.CineTheme
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalSettings
import com.cinepr.app.ui.SteadyScroll
import com.cinepr.core.Lang
import com.cinepr.core.Network
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalFoundationApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as CineApp).container
        lifecycleScope.launch {
            container.settings.flow.collect { s ->
                Network.metadataTtlHours = s.cacheHours
                if (s.language != Lang.tag) {
                    Lang.tag = s.language
                    container.reloadMetadata()
                    // tr() no es estado de Compose: recrear la actividad repinta todos los textos.
                    recreate()
                }
            }
        }
        if (savedInstanceState == null) container.pendingLink.value = intent?.data
        setContent {
            val settings by container.settings.flow.collectAsStateWithLifecycle(container.initial)
            CompositionLocalProvider(LocalContainer provides container, LocalSettings provides settings, LocalBringIntoViewSpec provides SteadyScroll) {
                CineTheme(settings.theme) { AppRoot() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        (application as CineApp).container.pendingLink.value = intent.data
    }
}
