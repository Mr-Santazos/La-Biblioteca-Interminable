package com.mrsantazos.biblioteca.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * El nombre de la aplicación, de pie sobre una balda que se sale de la pantalla: por eso es interminable.
 *
 * Los libros son los del icono. No crece con el tamaño de letra del móvil, porque es un dibujo.
 */
@Composable
fun Logo(modifier: Modifier = Modifier, end: @Composable () -> Unit = {}) {
    val ink = MaterialTheme.colorScheme.onBackground
    val accent = MaterialTheme.colorScheme.tertiary
    Column(modifier.fillMaxWidth().padding(start = 16.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Row(
                Modifier.weight(1f).clearAndSetSemantics {
                    contentDescription = "La Biblioteca Interminable"
                    heading()
                },
                verticalAlignment = Alignment.Bottom,
            ) {
                Canvas(Modifier.size(44.dp, 44.dp)) {
                    val unit = size.height / 44
                    fun book(x: Float, height: Float, amber: Boolean) = drawRoundRect(
                        color = if (amber) accent else ink,
                        topLeft = Offset(x * unit, size.height - height * unit),
                        size = Size(8.5f * unit, height * unit),
                        cornerRadius = CornerRadius(1.5f * unit),
                    )
                    book(0f, 35f, amber = false)
                    book(10f, 41f, amber = true)
                    book(20f, 41f, amber = true)
                    // El último se apoya en los demás.
                    rotate(-14f, pivot = Offset(39.5f * unit, size.height)) { book(31f, 34f, amber = false) }
                }
                Column(Modifier.padding(start = 12.dp)) {
                    LogoText("La Biblioteca", 17.dp)
                    Box(Modifier.height(4.dp))
                    LogoText("Interminable", 27.dp)
                }
            }
            end()
        }
        Box(
            Modifier.fillMaxWidth().height(3.dp)
                .background(ink, RoundedCornerShape(topStart = 2.dp, bottomStart = 2.dp)),
        )
    }
}

/** Sin el hueco de debajo de las letras, para que se apoyen en la balda. */
@Composable
private fun LogoText(text: String, size: Dp) {
    val fontSize = with(LocalDensity.current) { size.toSp() }
    Text(
        text,
        color = MaterialTheme.colorScheme.onBackground,
        fontFamily = TitleFont,
        fontSize = fontSize,
        lineHeight = fontSize,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable[LastBaseline] + 2.dp.roundToPx()) { placeable.place(0, 0) }
        },
    )
}
