package com.mrsantazos.biblioteca.ui

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mrsantazos.biblioteca.data.Game
import com.mrsantazos.biblioteca.data.coverCandidates
import kotlin.math.absoluteValue

private val spineColors = listOf(
    0xFF2F5D62, 0xFF6B3E3E, 0xFF3F4E7A, 0xFF5B5230, 0xFF54406B, 0xFF2E5B43, 0xFF7A4B2A, 0xFF37505F,
).map(::Color)

private fun spineColor(title: String) = spineColors[title.hashCode().absoluteValue % spineColors.size]

internal val CoverShape = RoundedCornerShape(10.dp)

/** Un apartado de una ficha. */
@Composable
internal fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Surface(
    color = MaterialTheme.colorScheme.surfaceContainer,
    shape = RoundedCornerShape(20.dp),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = modifier.fillMaxWidth(),
) { Column(Modifier.padding(16.dp), content = content) }

/** La carátula desenfocada detrás del principio de la ficha, que sube con ella. */
@Composable
internal fun Backdrop(game: Game, scroll: ScrollState) {
    val background = MaterialTheme.colorScheme.background
    Box(
        Modifier.fillMaxWidth().height(340.dp).graphicsLayer {
            translationY = -scroll.value.toFloat()
            compositingStrategy = CompositingStrategy.Offscreen
        }
            .drawWithContent {
                drawContent()
                drawRect(background.copy(alpha = 0.55f))
                // Se va borrando hacia abajo, para que asome la cuadrícula del fondo.
                drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent)), blendMode = BlendMode.DstIn)
            },
    ) {
        // Antes de Android 12 no se puede desenfocar: se deja más apagada.
        val blurs = Build.VERSION.SDK_INT >= 31
        Box(Modifier.fillMaxSize().background(spineColor(game.title).copy(alpha = 0.6f)))
        AsyncImage(
            model = coverCandidates(game).firstOrNull(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = if (blurs) 0.9f else 0.35f,
            modifier = Modifier.fillMaxSize().blur(40.dp),
        )
    }
}

/** Carátula del juego, o un lomo con su título si no hay ninguna imagen disponible. */
@Composable
fun Cover(game: Game, modifier: Modifier = Modifier) {
    val candidates = remember(game.steamAppId, game.coverUrl) { coverCandidates(game) }
    var attempt by remember(candidates) { mutableIntStateOf(0) }
    var loaded by remember(candidates) { mutableIntStateOf(-1) }
    Box(modifier) {
        if (loaded != attempt) TitleCover(game.title)
        candidates.getOrNull(attempt)?.let { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onSuccess = { loaded = attempt },
                onError = { attempt++ },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun TitleCover(title: String) {
    val color = spineColor(title)
    BoxWithConstraints(Modifier.fillMaxSize().background(color)) {
        val fontSize = (maxWidth.value / 8).coerceIn(8f, 22f).sp
        Box(Modifier.fillMaxHeight().width(maxWidth / 18).background(Color.Black.copy(alpha = 0.22f)))
        Text(
            title,
            color = Color(0xFFF5ECDA),
            fontFamily = TitleFont,
            fontSize = fontSize,
            lineHeight = fontSize * 1.2f,
            maxLines = 5,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = maxWidth / 8, end = maxWidth / 14),
        )
    }
}

/** Nota con los colores de Metacritic. */
@Composable
fun MetacriticBadge(score: Int, modifier: Modifier = Modifier, large: Boolean = false) {
    val (background, foreground) = when {
        score >= 75 -> Color(0xFF2E7D32) to Color.White
        score >= 50 -> Color(0xFFF2C037) to Color(0xFF221A00)
        else -> Color(0xFFC62828) to Color.White
    }
    Text(
        score.toString(),
        color = foreground,
        fontWeight = FontWeight.Bold,
        style = if (large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelMedium,
        modifier = modifier
            .background(background, RoundedCornerShape(4.dp))
            .padding(horizontal = if (large) 10.dp else 5.dp, vertical = if (large) 5.dp else 1.dp)
            .semantics { contentDescription = "Metacritic: $score" },
    )
}

@Composable
fun Stars(rating: Int, size: Dp, modifier: Modifier = Modifier) {
    Row(modifier.semantics { contentDescription = "Tu valoración: $rating de 5" }) {
        repeat(5) { StarIcon(it < rating, size, null) }
    }
}

/** Tocar la estrella que ya está marcada quita la valoración. */
@Composable
fun StarPicker(rating: Int, onRate: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
        for (star in 1..5) {
            IconButton(onClick = { onRate(if (star == rating) 0 else star) }) {
                StarIcon(star <= rating, 34.dp, if (star == 1) "1 estrella" else "$star estrellas")
            }
        }
    }
}

@Composable
private fun StarIcon(filled: Boolean, size: Dp, description: String?) = Icon(
    Icons.Filled.Star,
    contentDescription = description,
    tint = if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
    modifier = Modifier.size(size),
)

fun formatPlaytime(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    else -> "${minutes / 60} h"
}
