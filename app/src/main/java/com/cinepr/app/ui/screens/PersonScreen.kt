package com.cinepr.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.cinepr.app.AppContainer
import com.cinepr.app.ui.Loading
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.Notice
import com.cinepr.app.ui.PosterTicket
import com.cinepr.app.ui.Routes
import com.cinepr.app.ui.ScreenHeader
import com.cinepr.app.ui.Type
import com.cinepr.core.Outcome
import com.cinepr.core.tr
import com.cinepr.metadata.Person
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class PersonViewModel(private val container: AppContainer, private val id: Int) : ViewModel() {
    private val _state = MutableStateFlow<Outcome<Person>?>(null)
    val state = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = null
        viewModelScope.launch { _state.value = container.metadata.person(id) }
    }
}

/** Todo lo de una persona del reparto, de lo más visto a lo menos. */
@Composable
fun PersonScreen(id: Int, go: (String) -> Unit, back: () -> Unit) {
    val container = LocalContainer.current
    val vm: PersonViewModel = viewModel { PersonViewModel(container, id) }
    val state by vm.state.collectAsStateWithLifecycle()
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize()) {
        ScreenHeader((state as? Outcome.Ok)?.value?.name.orEmpty(), back)
        when (val r = state) {
            null -> Loading()
            is Outcome.Err -> Notice(tr("No se pudo cargar", "Couldn't load"), r.message, action = tr("Reintentar", "Retry"), onAction = vm::load)
            is Outcome.Ok -> LazyVerticalGrid(
                columns = GridCells.Adaptive(132.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(
                            container.metadata.image(r.value.photo, "w185"), null,
                            Modifier.size(104.dp).clip(CircleShape).background(p.roomRaised), contentScale = ContentScale.Crop,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(tr("${r.value.titles.size} títulos", "${r.value.titles.size} titles"), style = Type.section, color = p.second)
                            if (r.value.biography.isNotBlank()) Text(r.value.biography, style = Type.small, color = p.text, maxLines = 5, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                items(r.value.titles, key = { it.key }) { t -> PosterTicket(t) { go(Routes.detail(t)) } }
            }
        }
    }
}
