package com.mrsantazos.biblioteca.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mrsantazos.biblioteca.data.TitleNormalizer
import com.mrsantazos.biblioteca.data.Wish
import com.mrsantazos.biblioteca.data.WishSource
import com.mrsantazos.biblioteca.data.WishStatus

/** Un juego deseado, con lo que cuesta en cada tienda en la que está apuntado, de más barato a más caro. */
data class WishedGame(val title: String, val offers: List<Wish>, val owned: Boolean) {
    val best get() = offers.first()

    companion object {
        /** @param ownedTitles títulos normalizados de la biblioteca. */
        fun group(wishes: List<Wish>, ownedTitles: Set<String>): List<WishedGame> =
            wishes.groupBy { TitleNormalizer.normalize(it.title) }.map { (key, offers) ->
                WishedGame(offers.minBy { it.source }.title, offers.sortedBy(::cost), key in ownedTitles)
            }

        internal fun cost(wish: Wish) = if (wish.free) 0 else wish.price ?: Int.MAX_VALUE
    }
}

enum class WishOrder(val label: String) {
    PRICE("Más baratos"),
    DISCOUNT("Más rebajados"),
    TITLE("Título"),
}

@Composable
fun WishScreen(
    games: List<WishedGame>,
    status: List<WishStatus>,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onImport: () -> Unit,
    onOpen: (url: String) -> Unit,
    bottomBar: @Composable () -> Unit,
) {
    var order by rememberSaveable { mutableStateOf(WishOrder.PRICE) }
    val sorted = remember(games, order) {
        val byTitle = compareBy<WishedGame> { TitleNormalizer.searchable(it.title) }
        games.sortedWith(
            when (order) {
                WishOrder.PRICE -> compareBy<WishedGame> { WishedGame.cost(it.best) }.then(byTitle)
                WishOrder.DISCOUNT -> compareByDescending<WishedGame> { game -> game.offers.maxOf { it.discount } }.then(byTitle)
                WishOrder.TITLE -> byTitle
            },
        )
    }
    Scaffold(bottomBar = bottomBar) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Lista de deseos", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = onRefresh, enabled = !refreshing) {
                    Text(if (refreshing) "Actualizando…" else "Actualizar")
                }
            }
            if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        WishSource.entries.forEach { source -> SourceLine(source, status.find { it.source == source }) }
                        OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) {
                            Text("Importar la lista de Instant Gaming")
                        }
                        if (games.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                WishOrder.entries.forEach {
                                    FilterChip(selected = it == order, onClick = { order = it }, label = { Text(it.label) })
                                }
                            }
                        }
                    }
                }
                items(sorted, key = { game -> "${game.best.source}:${game.best.externalId}" }) { WishRow(it, onOpen) }
            }
        }
    }
}

@Composable
private fun SourceLine(source: WishSource, status: WishStatus?) {
    val updated = status?.updatedAt?.let {
        DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    }
    Text(
        "${source.label}: " + (status?.error ?: updated?.let { "precios de $it".lowercase() } ?: "sin importar"),
        style = MaterialTheme.typography.bodySmall,
        color = if (status?.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun WishRow(game: WishedGame, onOpen: (String) -> Unit) {
    Row {
        AsyncImage(
            model = game.offers.sortedBy { it.source }.firstNotNullOfOrNull { it.coverUrl },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.width(56.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(game.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (game.owned) {
                Text(
                    "Ya lo tienes en tu biblioteca",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            game.offers.forEach { offer -> OfferRow(offer) { onOpen(offer.url) } }
        }
    }
}

@Composable
private fun OfferRow(offer: Wish, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            offer.source.label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (offer.discount > 0) {
            Text("−${offer.discount} %", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary)
            Text(
                formatPrice(offer.fullPrice!!),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textDecoration = TextDecoration.LineThrough,
            )
        }
        Text(
            when {
                offer.free -> "Gratis"
                offer.price != null -> formatPrice(offer.price)
                else -> "Sin precio"
            },
            style = MaterialTheme.typography.titleSmall,
        )
    }
}
