package com.mrsantazos.biblioteca.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

/** Las capturas de un juego en fila. Al pulsar una se ven a pantalla completa. */
@Composable
internal fun Screenshots(urls: List<String>) {
    val row = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    LazyRow(state = row, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(urls) { index, url ->
            AsyncImage(
                model = url,
                contentDescription = "Captura ${index + 1} de ${urls.size}",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .height(150.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(onClickLabel = "Ampliar") { open = index },
            )
        }
    }
    open?.let { first ->
        ScreenshotViewer(urls, first) { last ->
            open = null
            // La fila se queda por la última que se ha visto.
            scope.launch { row.scrollToItem(last) }
        }
    }
}

@Composable
private fun ScreenshotViewer(urls: List<String>, first: Int, onClose: (last: Int) -> Unit) {
    val pager = rememberPagerState(first) { urls.size }
    Dialog(
        onDismissRequest = { onClose(pager.currentPage) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(pager, pageSpacing = 16.dp, beyondViewportPageCount = 1, modifier = Modifier.fillMaxSize()) { page ->
                ZoomableImage(urls[page], "Captura ampliada ${page + 1} de ${urls.size}", visible = page == pager.settledPage)
            }
            Box(Modifier.fillMaxSize().safeDrawingPadding().padding(8.dp)) {
                val behind = Color.Black.copy(alpha = 0.6f)
                IconButton(
                    onClick = { onClose(pager.currentPage) },
                    modifier = Modifier.align(Alignment.TopEnd).background(behind, CircleShape),
                ) { Icon(Icons.Filled.Clear, "Cerrar", tint = Color.White) }
                if (urls.size > 1) {
                    Text(
                        "${pager.currentPage + 1} de ${urls.size}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.align(Alignment.BottomCenter).background(behind, CircleShape)
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

/** Se amplía con dos dedos o tocando dos veces. Ampliada, al arrastrar se mueve en lugar de pasar a otra. */
@Composable
private fun ZoomableImage(url: String, description: String, visible: Boolean) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    fun move(newScale: Float, newOffset: Offset) {
        scale = newScale.coerceIn(1f, 4f)
        val x = size.width * (scale - 1) / 2
        val y = size.height * (scale - 1) / 2
        offset = Offset(newOffset.x.coerceIn(-x, x), newOffset.y.coerceIn(-y, y))
    }
    LaunchedEffect(visible) { if (!visible) move(1f, Offset.Zero) }
    val gestures = rememberTransformableState { zoom, pan, _ -> move(scale * zoom, offset * zoom + pan) }
    AsyncImage(
        model = url,
        contentDescription = description,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { if (scale > 1f) move(1f, Offset.Zero) else move(2.5f, Offset.Zero) })
            }
            .transformable(gestures, canPan = { scale > 1f })
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
    )
}
