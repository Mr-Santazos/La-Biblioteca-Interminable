package com.mrsantazos.biblioteca.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.mrsantazos.biblioteca.R

/**
 * El nombre de la aplicación como el rótulo de un videoclub de los 80, sobre un cartel negro con cuadrícula y estrellas.
 *
 * El cartel es oscuro también en modo claro, y ocupa la barra de estado, que mide [top].
 */
@Composable
fun Logo(top: Dp, modifier: Modifier = Modifier, end: @Composable () -> Unit = {}) {
    val background = MaterialTheme.colorScheme.background
    val darkTheme = background.luminance() < 0.5f
    LightStatusBarIcons(darkTheme)
    Row(
        modifier.fillMaxWidth()
            .drawBehind { poster(if (darkTheme) background else null) }
            .padding(start = 8.dp, top = top + 8.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Image(
            painterResource(R.drawable.logo),
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.weight(1f, fill = false).widthIn(max = 300.dp).fillMaxWidth().semantics {
                contentDescription = "La Biblioteca Interminable"
                heading()
            },
        )
        end()
    }
}

private val Night = Color(0xFF0A0B0F)
private val Lines = Color(0xFF3A1F5C)

/** Posición, de 0 a 1, y radio en dp. */
private val Stars = listOf(
    Triple(0.03f, 0.50f, 0.8f), Triple(0.09f, 0.22f, 1.1f), Triple(0.33f, 0.12f, 0.8f), Triple(0.47f, 0.24f, 0.7f),
    Triple(0.55f, 0.44f, 1.2f), Triple(0.62f, 0.20f, 0.8f), Triple(0.70f, 0.36f, 0.7f), Triple(0.78f, 0.14f, 1.2f),
    Triple(0.86f, 0.30f, 0.8f), Triple(0.95f, 0.20f, 1.0f), Triple(0.93f, 0.74f, 0.8f), Triple(0.82f, 0.84f, 1.0f),
)

/** Con [fadeTo], el cartel se funde por abajo con ese color. */
private fun DrawScope.poster(fadeTo: Color?) {
    drawRect(Night)
    val step = 22.dp.toPx()
    val line = 1.dp.toPx()
    var x = step
    while (x < size.width) {
        drawLine(Lines, Offset(x, 0f), Offset(x, size.height), line)
        x += step
    }
    var y = step
    while (y < size.height) {
        drawLine(Lines, Offset(0f, y), Offset(size.width, y), line)
        y += step
    }
    Stars.forEach { (left, top, radius) ->
        drawCircle(Color(0xFFCFEFFF), radius.dp.toPx(), Offset(left * size.width, top * size.height))
    }
    fadeTo?.let {
        drawRect(Brush.verticalGradient(listOf(it.copy(alpha = 0f), it), startY = size.height - 28.dp.toPx(), endY = size.height))
    }
}

/** En modo claro los iconos de la barra de estado son oscuros y no se verían sobre el cartel. Al salir se dejan como estaban. */
@Composable
private fun LightStatusBarIcons(darkTheme: Boolean) {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window, darkTheme) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.isAppearanceLightStatusBars = false
        onDispose { bars.isAppearanceLightStatusBars = !darkTheme }
    }
}
