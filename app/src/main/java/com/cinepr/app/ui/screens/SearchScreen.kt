package com.cinepr.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cinepr.app.AppContainer
import com.cinepr.app.ui.CineField
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.Notice
import com.cinepr.app.ui.Routes
import com.cinepr.app.ui.ScreenHeader
import com.cinepr.core.tr
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SearchViewModel(container: AppContainer) : ViewModel() {
    private val _text = MutableStateFlow("")
    val text = _text.asStateFlow()
    val pager = TitlePager(this) { container.metadata.search(_text.value, it) }
    private var wait: Job? = null

    /** Espera a que se deje de escribir para no gastar una petición por letra. */
    fun type(value: String) {
        _text.value = value
        wait?.cancel()
        if (value.trim().length < 2) return pager.clear()
        wait = viewModelScope.launch {
            delay(400)
            pager.reset()
        }
    }

    fun submit() {
        wait?.cancel()
        if (_text.value.isNotBlank()) pager.reset()
    }
}

@Composable
fun SearchScreen(go: (String) -> Unit, back: () -> Unit) {
    val container = LocalContainer.current
    val vm: SearchViewModel = viewModel { SearchViewModel(container) }
    val text by vm.text.collectAsStateWithLifecycle()
    val grid by vm.pager.state.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // Solo al entrar por primera vez: al volver de una ficha no debe saltar el teclado.
    LaunchedEffect(Unit) { if (text.isEmpty()) runCatching { focus.requestFocus() } }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("Buscar", "Search"), back)
        CineField(
            openAtOnce = true,
            text, vm::type, tr("Título, tt0017136 o tmdb:movie:19", "Title, tt0017136 or tmdb:movie:19"),
            Modifier.padding(horizontal = 16.dp).focusRequester(focus),
            action = ImeAction.Search,
            onSubmit = { vm.submit(); keyboard?.hide() },
        )
        if (text.isBlank()) {
            Notice(
                tr("¿Qué quieres ver?", "What do you want to watch?"),
                tr("Escribe un título, o pega un ID o un enlace de IMDb o TMDb.", "Type a title, or paste an IMDb or TMDb ID or link."),
            )
        } else {
            TitleGrid(
                grid, vm.pager::more, { go(Routes.detail(it)) }, vm::submit, { go(Routes.settings("keys")) },
                emptyText = tr("Revisa cómo está escrito o prueba con el título original.", "Check the spelling or try the original title."),
            )
        }
    }
}
