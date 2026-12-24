package com.cinepr.app.ui.screens

import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cinepr.app.AppContainer
import com.cinepr.app.BuildConfig
import com.cinepr.app.transfer.TransferServer
import com.cinepr.app.transfer.TransferTarget
import com.cinepr.app.transfer.exportData
import com.cinepr.app.transfer.importData
import com.cinepr.app.transfer.sendTo
import com.cinepr.app.ui.CineButton
import com.cinepr.app.ui.Loading
import com.cinepr.app.ui.LocalContainer
import com.cinepr.app.ui.LocalPalette
import com.cinepr.app.ui.Notice
import com.cinepr.app.ui.ScreenHeader
import com.cinepr.app.ui.Type
import com.cinepr.core.Network
import com.cinepr.core.Outcome
import com.cinepr.core.TransferData
import com.cinepr.core.tr
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray

class ReceiveViewModel(container: AppContainer) : ViewModel() {
    private val _received = MutableStateFlow<TransferData?>(null)
    val received = _received.asStateFlow()
    private val server = TransferServer(viewModelScope) { data ->
        container.importData(data)
        _received.value = data
    }
    val link: String? = server.link

    init {
        server.start()
        // Solo en compilaciones de prueba: el recorrido del emulador no puede escanear el QR.
        if (BuildConfig.DEBUG) Log.d("CinePR-QR", link.orEmpty())
    }

    override fun onCleared() = server.stop()
}

private fun summary(d: TransferData): String {
    // Real-Debrid guarda varias claves internas; para el usuario es una sola.
    val keys = d.keys.keys.count { !it.startsWith("rd_") } + if (d.keys.keys.any { it.startsWith("rd_") }) 1 else 0
    val sources = (runCatching { Network.json.parseToJsonElement(d.sources) }.getOrNull() as? JsonArray)?.size ?: 0
    return tr("Claves: $keys. Fuentes: $sources. Guardadas: ${d.library.saved.size}. A medias: ${d.library.watching.size}.", "Keys: $keys. Sources: $sources. Saved: ${d.library.saved.size}. In progress: ${d.library.watching.size}.")
}

/** En la TV: enseña un QR y espera a que el móvil envíe sus datos. */
@Composable
fun ReceiveScreen(back: () -> Unit) {
    val container = LocalContainer.current
    val p = LocalPalette.current
    val vm: ReceiveViewModel = viewModel { ReceiveViewModel(container) }
    val received by vm.received.collectAsStateWithLifecycle()
    val link = vm.link
    val done = received
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("Traer del móvil", "Bring from phone"), back)
        when {
            done != null -> Notice(tr("Recibido", "Received"), summary(done), action = tr("Listo", "Done"), onAction = back)
            link == null -> Notice(tr("Sin red local", "No local network"), tr("Conecta este equipo al Wi-Fi y vuelve a entrar.", "Connect this device to Wi-Fi and come back."), action = tr("Volver", "Back"), onAction = back)
            else -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                QrCode(link)
                Text(
                    tr("Apunta con la cámara del móvil donde ya usas CinePR", "Point the camera of the phone where you already use CinePR"),
                    style = Type.section, color = p.text, textAlign = TextAlign.Center,
                )
                Text(
                    tr("Los dos equipos deben estar en el mismo Wi-Fi. Pasan las claves, las fuentes y la lista.", "Both devices must be on the same Wi-Fi. It transfers keys, sources and your list."),
                    style = Type.body, color = p.muted, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun QrCode(text: String) {
    val matrix = remember(text) { QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0) }
    val label = tr("Código QR", "QR code")
    Canvas(Modifier.size(250.dp).background(Color.White, RoundedCornerShape(12.dp)).semantics { contentDescription = label }) {
        val cell = size.minDimension / matrix.width
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            // Un poco más grandes que la celda, para que no queden rayas entre ellas.
            if (matrix.get(x, y)) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.6f, cell + 0.6f))
        }
    }
}

/** En el móvil, tras escanear: pide confirmación antes de mandar nada. */
@Composable
fun SendScreen(host: String?, port: String?, key: String?, back: () -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val target = remember { TransferTarget.parse(host, port, key) }
    val data = remember { container.exportData() }
    var sending by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Outcome<Unit>?>(null) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("Enviar a la TV", "Send to the TV"), back)
        val r = result
        when {
            target == null -> Notice(tr("Código no válido", "Invalid code"), tr("Vuelve a escanear el QR de la TV.", "Scan the TV's QR again."), action = tr("Volver", "Back"), onAction = back)
            sending -> Loading()
            r is Outcome.Ok -> Notice(tr("Enviado", "Sent"), tr("La TV ya tiene tus claves, fuentes y lista.", "The TV now has your keys, sources and list."), action = tr("Volver", "Back"), onAction = back)
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Notice(
                    if (r is Outcome.Err) tr("No se pudo enviar", "Couldn't send") else tr("¿Enviar a este equipo?", "Send to this device?"),
                    (r as? Outcome.Err)?.message ?: (summary(data) + " " + tr("Hazlo solo si el QR está en tu propia TV.", "Only do this if the QR is on your own TV.")),
                )
                CineButton(tr("Enviar ahora", "Send now")) {
                    sending = true
                    scope.launch {
                        result = container.sendTo(target)
                        sending = false
                    }
                }
            }
        }
    }
}
