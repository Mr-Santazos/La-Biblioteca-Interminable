package com.mrsantazos.biblioteca.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

// El aire de videoclub de los 80 que comparten todas las pantallas: cuadrícula, neón y letras metalizadas.

private val Night = Color(0xFF0A0B0F)
private val PosterLines = Color(0xFF3A1F5C)
private val Pink = Color(0xFFFF2D9B)
private val Cyan = Color(0xFF12B9FF)

/** El neón sobre los carteles, que son oscuros también en modo claro. */
private val OnPoster = Color(0xFF8FE3FF)

/** Las letras de «Interminable» en el logo. */
private val Chrome = Brush.verticalGradient(
    0.22f to Color(0xFF6FD8FF), 0.48f to Color.White, 0.52f to Color(0xFFFF9AD5), 0.8f to Color(0xFFFF4FAE),
)

private val Relief = Color(0xFF6A2BB8)

/** Posición, de 0 a 1, y radio en dp. */
private val Stars = listOf(
    Triple(0.03f, 0.50f, 0.8f), Triple(0.09f, 0.22f, 1.1f), Triple(0.33f, 0.12f, 0.8f), Triple(0.47f, 0.24f, 0.7f),
    Triple(0.55f, 0.44f, 1.2f), Triple(0.62f, 0.20f, 0.8f), Triple(0.70f, 0.36f, 0.7f), Triple(0.78f, 0.14f, 1.2f),
    Triple(0.86f, 0.30f, 0.8f), Triple(0.95f, 0.20f, 1.0f), Triple(0.93f, 0.74f, 0.8f), Triple(0.82f, 0.84f, 1.0f),
)

@Composable
private fun isDark() = MaterialTheme.colorScheme.background.luminance() < 0.5f

private fun DrawScope.grid(color: Color, fade: Boolean = false) {
    val step = 22.dp.toPx()
    val line = 1.dp.toPx()
    val vertical = Brush.verticalGradient(listOf(color, if (fade) color.copy(alpha = 0f) else color))
    var x = step
    while (x < size.width) {
        drawLine(vertical, Offset(x, 0f), Offset(x, size.height), line)
        x += step
    }
    var y = step
    while (y < size.height) {
        drawLine(color, Offset(0f, y), Offset(size.width, y), line, alpha = if (fade) 1 - y / size.height else 1f)
        y += step
    }
}

/** Cartel negro con cuadrícula y estrellas. En modo oscuro se funde con la pantalla y en claro acaba en un tubo de neón. */
@Composable
internal fun Modifier.poster(): Modifier {
    val dark = isDark()
    LightStatusBarIcons(dark)
    val drawn = drawBehind {
        if (!dark) drawRect(Night)
        grid(PosterLines, fade = dark)
        Stars.forEach { (left, top, radius) ->
            drawCircle(Color(0xFFCFEFFF), radius.dp.toPx(), Offset(left * size.width, top * size.height))
        }
    }
    return if (dark) drawn else drawn.neonEdge(top = false)
}

/** Tubo de neón, de rosa a azul, en el borde de arriba o en el de abajo. */
internal fun Modifier.neonEdge(top: Boolean) = drawWithContent {
    drawContent()
    val width = 2.dp.toPx()
    val y = if (top) width / 2 else size.height - width / 2
    drawLine(Brush.horizontalGradient(listOf(Pink, Color(0xFF7A3BD6), Cyan)), Offset(0f, y), Offset(size.width, y), width)
}

/** [Scaffold] con la cuadrícula de fondo, muy tenue para que no estorbe al leer. */
@Composable
internal fun NeonScaffold(
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val background = MaterialTheme.colorScheme.background
    val lines = if (isDark()) Color(0xFF17121F) else Color(0xFFF0E9FA)
    Scaffold(
        modifier = Modifier.drawBehind {
            drawRect(background)
            grid(lines)
        },
        topBar = topBar,
        bottomBar = bottomBar,
        floatingActionButton = floatingActionButton,
        snackbarHost = snackbarHost,
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        content = content,
    )
}

/** Título de una pantalla, con las letras del logo. Sin [onBack] no lleva flecha. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NeonTopBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) = TopAppBar(
    title = {
        val style = TextStyle(fontFamily = TitleFont, fontSize = 26.sp)
        Box {
            // El relieve va aparte: la sombra del propio texto saldría con el degradado.
            Text(
                title,
                style = style,
                color = Relief,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.offset(1.5.dp, 1.5.dp).clearAndSetSemantics {},
            )
            Text(title, style = style.copy(brush = Chrome), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    },
    navigationIcon = {
        onBack?.let { IconButton(onClick = it) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } }
    },
    actions = {
        // Los botones de texto usan el color principal, que en modo claro no se vería sobre el cartel.
        MaterialTheme(MaterialTheme.colorScheme.copy(primary = OnPoster, onSurface = Color.White)) { actions() }
    },
    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, navigationIconContentColor = OnPoster),
    modifier = Modifier.poster(),
)

/** Carteles a la vista: al cambiar de pantalla se cruzan el que entra y el que sale. */
private var posters = 0

/** En modo claro los iconos de la barra de estado son oscuros y no se verían sobre un cartel. */
@Composable
private fun LightStatusBarIcons(darkTheme: Boolean) {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window, darkTheme) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        posters++
        bars.isAppearanceLightStatusBars = false
        onDispose {
            posters--
            bars.isAppearanceLightStatusBars = !darkTheme && posters == 0
        }
    }
}
