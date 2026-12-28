package com.mrsantazos.biblioteca.ui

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.mrsantazos.biblioteca.data.GameWithCopies
import com.mrsantazos.biblioteca.data.Merge
import com.mrsantazos.biblioteca.data.SameGame

/** Las uniones dudosas, para decidirlas, y las que ha hecho la aplicación, para corregirlas. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SameGamesScreen(
    suggestions: List<SameGame>,
    merged: List<Pair<Merge, GameWithCopies>>,
    onMerge: (SameGame) -> Unit,
    onKeepApart: (SameGame) -> Unit,
    onUnmerge: (Merge) -> Unit,
    onOpenGame: (Long) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Juegos repetidos") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Text("¿Son el mismo juego?", style = MaterialTheme.typography.titleMedium) }
            if (suggestions.isEmpty()) item { Explanation("No hay ninguna duda por revisar.") }
            items(suggestions, key = { "${it.from.game.id}-${it.into.game.id}" }) { same ->
                Card(Modifier.animateItem().fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            listOf(same.into, same.from).forEach {
                                Candidate(it, Modifier.weight(1f).clickable { onOpenGame(it.game.id) })
                            }
                        }
                        Explanation(same.reason)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onKeepApart(same) }, modifier = Modifier.weight(1f)) { Text("Son distintos") }
                            Button(onClick = { onMerge(same) }, modifier = Modifier.weight(1f)) { Text("Unir") }
                        }
                    }
                }
            }
            item {
                Text(
                    "Unidos automáticamente",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            item {
                Explanation(
                    if (merged.isEmpty()) "Aún no hay ninguno." else "Si alguno está mal, sepáralo y no se volverá a unir.",
                )
            }
            items(merged, key = { (merge) -> "unido-${merge.id}" }) { (merge, game) ->
                Row(
                    Modifier.animateItem().fillMaxWidth().clickable { onOpenGame(game.game.id) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(game.game, Modifier.width(44.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(4.dp)))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(game.game.title, style = MaterialTheme.typography.bodyLarge)
                        Text("+ ${merge.title}", style = MaterialTheme.typography.bodyMedium)
                        Explanation(merge.reason)
                    }
                    TextButton(onClick = { onUnmerge(merge) }) { Text("Separar") }
                }
            }
        }
    }
}

@Composable
private fun Candidate(item: GameWithCopies, modifier: Modifier) = Column(modifier) {
    Cover(item.game, Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)))
    Text(item.game.title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
    Explanation(
        (item.libraries + listOfNotNull(item.game.metacritic?.let { "Metacritic $it" })).joinToString(" · "),
    )
}

@Composable
private fun Explanation(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)
