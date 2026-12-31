package com.cinepr.app.ui.screens

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cinepr.app.AppContainer
import com.cinepr.app.releases.Release
import com.cinepr.app.releases.Releases
import com.cinepr.app.ui.Loading
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.LocalSettings
import com.cinepr.app.ui.Notice
import com.cinepr.app.ui.Panel
import com.cinepr.app.ui.PosterTicket
import com.cinepr.app.ui.Routes
import com.cinepr.app.ui.ScreenHeader
import com.cinepr.app.ui.Type
import com.cinepr.core.Lang
import com.cinepr.core.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

class CalendarViewModel(container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow<List<Release>?>(null)
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch { container.refreshTick.collect { _state.value = Releases.load(container) } }
    }
}

internal fun dayName(date: String): String = when (date) {
    Releases.day(0) -> tr("Hoy", "Today")
    Releases.day(1) -> tr("Mañana", "Tomorrow")
    Releases.day(-1) -> tr("Ayer", "Yesterday")
    else -> runCatching {
        val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(date)!!
        SimpleDateFormat(tr("EEEE d 'de' MMMM", "EEEE, MMMM d"), Locale.forLanguageTag(Lang.tag)).format(parsed).replaceFirstChar { it.uppercase() }
    }.getOrDefault(date)
}

/** Estrenos de lo que el usuario sigue: Mi lista y lo que tiene a medias. */
@Composable
fun CalendarScreen(go: (String) -> Unit, back: () -> Unit) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val settings = LocalSettings.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val vm: CalendarViewModel = viewModel { CalendarViewModel(container) }
    val state by vm.state.collectAsStateWithLifecycle()

    fun alerts(on: Boolean) {
        scope.launch { container.settings.update { it.copy(releaseAlerts = on) } }
        Releases.schedule(context, on)
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) alerts(true) else Toast.makeText(context, tr("Sin ese permiso no puedo avisarte", "Alerts need that permission"), Toast.LENGTH_LONG).show()
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("Estrenos", "Releases"), back)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(132.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Panel {
                    Toggle(
                        tr("Avisarme cuando salga", "Tell me when it's out"),
                        tr("Una notificación por estreno. En la TV salen en su panel de notificaciones.", "One notification per release. On a TV they appear in its notification panel."),
                        settings.releaseAlerts,
                    ) { on -> if (on && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else alerts(on) }
                }
            }
            val list = state
            when {
                list == null -> item(span = { GridItemSpan(maxLineSpan) }) { Loading() }
                list.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                    Notice(
                        tr("Nada a la vista", "Nothing coming up"),
                        tr("Guarda series y películas en Mi lista y aquí verás cuándo sale lo próximo.", "Save shows and movies to My list and their next release dates appear here."),
                        action = tr("Ver series", "Browse shows"), onAction = { go(Routes.SHOWS) },
                    )
                }
                else -> list.groupBy { it.date }.forEach { (date, day) ->
                    item(key = date, span = { GridItemSpan(maxLineSpan) }) { Text(dayName(date), style = Type.section, color = p.text) }
                    items(day, key = { it.key }) { r -> PosterTicket(r.title, note = r.note) { go(Routes.detail(r.title)) } }
                }
            }
        }
    }
}
