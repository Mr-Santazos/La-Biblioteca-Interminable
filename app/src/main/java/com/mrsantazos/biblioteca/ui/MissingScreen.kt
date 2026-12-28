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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.mrsantazos.biblioteca.data.MissingInfo
import com.mrsantazos.biblioteca.data.MissingKind
import com.mrsantazos.biblioteca.data.counts

/** Lo que no ha aparecido en ninguna web, para ponerlo a mano o buscarlo otra vez. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MissingScreen(missing: List<MissingInfo>, onOpenGame: (Long) -> Unit, onRetry: () -> Unit, onBack: () -> Unit) {
    var kind by rememberSaveable { mutableStateOf<MissingKind?>(null) }
    val list = rememberLazyListState()
    BackToTopWhenChanged(kind.toString()) { list.scrollToItem(0) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sin encontrar") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Text(
                if (missing.isEmpty()) {
                    "No falta nada de lo que ya se ha buscado."
                } else {
                    "Desde la ficha puedes poner a mano la carátula, la nota y los idiomas. Si el título no es exacto, cámbialo y se busca otra vez."
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            if (missing.isEmpty()) return@Column
            OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("Volver a buscar lo que falta")
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(kind == null, onClick = { kind = null }, label = { Text("Todo (${missing.size})") })
                missing.counts().forEach { (option, count) ->
                    FilterChip(kind == option, onClick = { kind = option }, label = { Text("${option.label} ($count)") })
                }
            }
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(missing.filter { kind == null || kind in it.kinds }, key = { it.item.game.id }) { (item, kinds) ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .clickable(onClickLabel = "Abrir ficha") { onOpenGame(item.game.id) }.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Cover(item.game, Modifier.width(48.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)))
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(item.game.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Falta: " + kinds.sorted().joinToString(", ") { if (it == MissingKind.METACRITIC) "nota de Metacritic" else it.label.lowercase() },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
