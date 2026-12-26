package com.cinepr.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cinepr.core.tr
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** El nombre de la app con la bandera y la firma. */
@Composable
fun Brand(modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("CINE", style = Type.title, color = p.text)
            Text("PR", style = Type.title, color = p.accent)
            PuertoRicoFlag(18.dp, Modifier.padding(start = 8.dp))
        }
        Signature()
    }
}

@Composable
fun Signature() = Text("by Danny Mamba", style = Type.small, color = LocalPalette.current.text, maxLines = 1)

/** Dibujada, para que se vea igual en cualquier equipo: los emojis de banderas faltan en algunos. */
@Composable
fun PuertoRicoFlag(height: Dp, modifier: Modifier = Modifier) {
    val label = tr("Bandera de Puerto Rico", "Flag of Puerto Rico")
    Canvas(modifier.size(height * 1.5f, height).clip(RoundedCornerShape(2.dp)).semantics { contentDescription = label }) {
        val h = size.height
        val stripe = h / 5
        drawRect(Color.White)
        for (i in 0..4 step 2) drawRect(Color(0xFFE4002B), Offset(0f, stripe * i), Size(size.width, stripe))
        // Triángulo equilátero con la estrella en su centro.
        val tip = h * sqrt(3f) / 2
        drawPath(Path().apply { moveTo(0f, 0f); lineTo(tip, h / 2); lineTo(0f, h); close() }, Color(0xFF0A4FD6))
        val star = Path()
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) h * 0.23f else h * 0.23f * 0.382f
            val a = -PI / 2 + i * PI / 5
            val x = tip / 3 + r * cos(a).toFloat()
            val y = h / 2 + r * sin(a).toFloat()
            if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
        }
        star.close()
        drawPath(star, Color.White)
    }
}
