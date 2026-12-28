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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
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
 * La caja y el cartucho son los del icono. No crece con el tamaño de letra del móvil, porque es un dibujo.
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
                val case = remember { drawing(CASE) }
                val cartridge = remember { drawing(CARTRIDGE) }
                Canvas(Modifier.size(51.dp, 44.dp)) {
                    scale(size.height / 44, pivot = Offset.Zero) {
                        drawPath(case, accent)
                        drawPath(cartridge, ink)
                    }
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

// En una cuadrícula de 51 por 44. Los mismos trazos están en ic_launcher_foreground.xml.
/** Caja de un juego con un mando en la portada. */
private const val CASE = "M0,2.5q0,-1.5 1.5,-1.5h25q1.5,0 1.5,1.5v41.5h-28z" +
    "M0,7h28v1.6h-28z" +
    "M8.5,20h11c3.2,0 4.6,2.2 5.2,5l1.3,6.2c0.6,3.4 -3.2,4.6 -5,2.2l-2.4,-3.2h-9.2l-2.4,3.2c-1.8,2.4 -5.6,1.2 -5,-2.2l1.3,-6.2c0.6,-2.8 2,-5 5.2,-5z" +
    "M7.8,22h1.8v1.8h1.8v1.8h-1.8v1.8h-1.8v-1.8h-1.8v-1.8h1.8z" +
    "M16.85,23.3a1.15,1.15 0 1,0 2.3,0a1.15,1.15 0 1,0 -2.3,0z" +
    "M19.45,26a1.15,1.15 0 1,0 2.3,0a1.15,1.15 0 1,0 -2.3,0z"

private const val CARTRIDGE = "M31,19.5q0,-1.5 1.5,-1.5h15l3.5,3.5v22.5h-20z" +
    "M34,23.5h14v12h-14z" +
    "M38.6,38.2h4.8l-2.4,3z"

private fun drawing(data: String) = PathParser().parsePathString(data).toPath().apply { fillType = PathFillType.EvenOdd }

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
