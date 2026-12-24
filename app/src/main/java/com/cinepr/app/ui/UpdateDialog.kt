package com.cinepr.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.cinepr.app.AppContainer
import com.cinepr.app.BuildConfig
import com.cinepr.core.Format
import com.cinepr.core.Outcome
import com.cinepr.core.getOrNull
import com.cinepr.core.tr
import com.cinepr.updater.DownloadState
import com.cinepr.updater.UpdateInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Resultado de un paso: null = en curso. */
data class StepResult(val ok: Boolean, val text: String)

data class UpdateState(
    val catalogs: StepResult? = null,
    val sources: StepResult? = null,
    val app: StepResult? = null,
    val info: UpdateInfo? = null,
    val download: DownloadState? = null,
    val running: Boolean = false,
)

/** El botón de actualizar: catálogos y metadatos, manifiestos de las fuentes y versión de la app, en paralelo. */
class UpdateViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(UpdateState())
    val state = _state.asStateFlow()
    private var downloadJob: Job? = null

    fun checkQuietly(onNew: (String) -> Unit) {
        viewModelScope.launch {
            val info = container.updater.check().getOrNull()
            if (info != null && info.isNewer) onNew(info.version)
        }
    }

    fun refreshEverything() {
        if (_state.value.running || downloadJob?.isActive == true) return
        _state.value = UpdateState(running = true)
        viewModelScope.launch {
            val catalogs = launch {
                container.metadata.clearCache()
                val result = when (val r = container.metadata.validateTmdb()) {
                    is Outcome.Ok -> StepResult(true, tr("Catálogos y fichas al día", "Catalogs and details up to date"))
                    is Outcome.Err -> StepResult(false, r.message)
                }
                container.reloadMetadata()
                _state.update { it.copy(catalogs = result) }
            }
            val sources = launch {
                val checks = container.sources.refreshAll()
                val failed = checks.filter { it.error != null }
                val result = when {
                    checks.isEmpty() -> StepResult(true, tr("Todavía no has añadido fuentes", "You haven't added any sources yet"))
                    failed.isEmpty() -> StepResult(true, tr("Fuentes al día: ${checks.size}", "Sources up to date: ${checks.size}"))
                    else -> StepResult(
                        false,
                        tr("No respondieron: ", "No response from: ") + failed.joinToString { it.source.name },
                    )
                }
                _state.update { it.copy(sources = result) }
            }
            val app = launch {
                when (val r = container.updater.check()) {
                    is Outcome.Ok -> _state.update {
                        it.copy(
                            info = r.value.takeIf { i -> i.isNewer },
                            app = StepResult(
                                true,
                                if (r.value.isNewer) tr("Hay una versión nueva: ${r.value.version}", "New version available: ${r.value.version}")
                                else tr("Tienes la última versión (${BuildConfig.VERSION_NAME})", "You have the latest version (${BuildConfig.VERSION_NAME})"),
                            ),
                        )
                    }
                    is Outcome.Err -> _state.update { it.copy(app = StepResult(false, r.message)) }
                }
            }
            catalogs.join(); sources.join(); app.join()
            _state.update { it.copy(running = false) }
        }
    }

    fun download(info: UpdateInfo) {
        if (downloadJob?.isActive == true) return
        downloadJob = viewModelScope.launch {
            container.updater.download(info).collect { d -> _state.update { it.copy(download = d) } }
        }
    }

    fun installIntent(ready: DownloadState.Ready) =
        if (container.updater.needsPermission()) container.updater.permissionIntent() else container.updater.installIntent(ready.file)
}

@Composable
fun UpdateDialog(vm: UpdateViewModel, onClose: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val p = LocalPalette.current
    LaunchedEffect(Unit) { if (state.download !is DownloadState.Ready) vm.refreshEverything() }

    val info = state.info
    val download = state.download
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = p.roomRaised,
        shape = RoundedCornerShape(16.dp),
        title = { Text(tr("Actualizar", "Update"), style = Type.title, color = p.text) },
        text = {
            Column(
                Modifier.widthIn(min = 280.dp).heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Step(tr("Renovando catálogos y fichas", "Refreshing catalogs and details"), state.catalogs)
                Step(tr("Consultando tus fuentes", "Checking your sources"), state.sources)
                Step(tr("Buscando versión nueva", "Looking for a new version"), state.app)
                if (info != null) {
                    Text(
                        tr("Descarga de ${Format.bytes(info.sizeBytes)}", "${Format.bytes(info.sizeBytes)} download"),
                        style = Type.small, color = p.muted,
                    )
                    if (info.notes.isNotBlank()) Text(info.notes, style = Type.small, color = p.text)
                }
                when (download) {
                    is DownloadState.Progress -> ProgressLine(download.fraction)
                    is DownloadState.Failed -> Step("", StepResult(false, download.message))
                    is DownloadState.Ready -> Step("", StepResult(true, tr("Descargada y verificada", "Downloaded and verified")))
                    null -> Unit
                }
            }
        },
        confirmButton = {
            when {
                download is DownloadState.Ready ->
                    CineButton(tr("Instalar", "Install")) { runCatching { context.startActivity(vm.installIntent(download)) } }
                info != null && download !is DownloadState.Progress ->
                    CineButton(tr("Descargar", "Download")) { vm.download(info) }
                else -> CineButton(tr("Cerrar", "Close"), style = ButtonStyle.PAPER, onClick = onClose)
            }
        },
        dismissButton = {
            if (info != null) CineButton(tr("Cerrar", "Close"), style = ButtonStyle.QUIET, onClick = onClose)
        },
    )
}

@Composable
private fun Step(running: String, result: StepResult?) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        when {
            result == null -> CircularProgressIndicator(Modifier.size(22.dp), color = p.accent, strokeWidth = 2.5.dp)
            result.ok -> Icon(Icons.Filled.Check, null, tint = p.second, modifier = Modifier.size(22.dp))
            else -> Icon(Icons.Filled.Warning, null, tint = p.accent, modifier = Modifier.size(22.dp))
        }
        Text(result?.text ?: running, style = Type.body, color = p.text)
    }
}
