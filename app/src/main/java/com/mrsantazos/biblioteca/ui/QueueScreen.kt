package com.mrsantazos.biblioteca.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mrsantazos.biblioteca.data.GameWithCopies
import com.mrsantazos.biblioteca.data.TitleNormalizer

enum class QueueOrder(val label: String) {
    CUSTOM("Mi orden"),
    SHORTEST("Más cortos"),
    LONGEST("Más largos"),
    METACRITIC("Metacritic"),
    TITLE("Título"),
    ;

    /** @param games en el orden del usuario, que decide los empates. Los que no tienen el dato van al final. */
    fun sort(games: List<GameWithCopies>): List<GameWithCopies> = when (this) {
        CUSTOM -> games
        SHORTEST -> games.sortedBy { it.game.durationMain ?: Int.MAX_VALUE }
        LONGEST -> games.sortedByDescending { it.game.durationMain ?: -1 }
        METACRITIC -> games.sortedByDescending { it.game.metacritic ?: -1 }
        TITLE -> games.sortedBy { TitleNormalizer.searchable(it.game.title) }
    }
}

/** Los juegos que el usuario quiere jugar después, en su orden. */
@Composable
fun QueueScreen(
    games: List<GameWithCopies>,
    onOpenGame: (Long) -> Unit,
    onMove: (id: Long, up: Boolean) -> Unit,
    onRemove: (Long) -> Unit,
    bottomBar: @Composable () -> Unit,
) {
    var order by rememberSaveable { mutableStateOf(QueueOrder.CUSTOM) }
    val sorted = remember(games, order) { order.sort(games) }
    val list = rememberLazyListState()
    BackToTopWhenChanged(order) { list.scrollToItem(0) }
    Scaffold(bottomBar = bottomBar) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)) {
                Text("Próximos juegos", style = MaterialTheme.typography.titleLarge)
                val minutes = games.sumOf { it.game.durationMain ?: 0 }
                if (minutes > 0) {
                    Text(
                        "Unas ${formatDuration(minutes)} de historia en total",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (games.isEmpty()) {
                Text(
                    "Aún no hay ninguno. Mantén pulsado un juego de la biblioteca y elige «Añadir a próximos».",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            if (games.size > 1) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QueueOrder.entries.forEach {
                        FilterChip(selected = it == order, onClick = { order = it }, label = { Text(it.label) })
                    }
                }
            }
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(sorted, key = { _, item -> item.game.id }) { index, item ->
                    Row(
                        Modifier.animateItem().fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .clickable { onOpenGame(item.game.id) }.padding(start = 10.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Cover(item.game, Modifier.width(56.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(
                                "${index + 1}. ${item.game.title}",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                (
                                    listOfNotNull(
                                        item.game.durationMain?.let(::formatDuration),
                                        item.game.metacritic?.takeIf { order == QueueOrder.METACRITIC }?.let { "Metacritic $it" },
                                    ) + item.libraries
                                    ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        // Las flechas cambian el orden del usuario, así que solo salen al verlo.
                        if (order == QueueOrder.CUSTOM) {
                            IconButton(onClick = { onMove(item.game.id, true) }, enabled = index > 0) {
                                Icon(Icons.Filled.KeyboardArrowUp, "Subir ${item.game.title}")
                            }
                            IconButton(onClick = { onMove(item.game.id, false) }, enabled = index < games.lastIndex) {
                                Icon(Icons.Filled.KeyboardArrowDown, "Bajar ${item.game.title}")
                            }
                        }
                        IconButton(onClick = { onRemove(item.game.id) }) {
                            Icon(Icons.Filled.Clear, "Quitar ${item.game.title}")
                        }
                    }
                }
            }
        }
    }
}
