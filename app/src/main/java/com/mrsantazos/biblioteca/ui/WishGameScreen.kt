package com.mrsantazos.biblioteca.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.mrsantazos.biblioteca.data.GameInfo
import com.mrsantazos.biblioteca.data.GameLanguages
import com.mrsantazos.biblioteca.data.Wish
import com.mrsantazos.biblioteca.info.Duration

/** Lo que se sabe de un juego deseado. Si ya está en la biblioteca, sale de ella; si no, se busca al abrirlo. */
data class WishDetails(
    val info: GameInfo? = null,
    val metacritic: Int? = null,
    val coverUrl: String? = null,
    val duration: Duration? = null,
    val languages: GameLanguages? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

/** La ficha de un juego de la lista de deseos. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WishGameScreen(
    game: WishedGame,
    details: WishDetails,
    onRetry: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenGame: (Long) -> Unit,
    onRemove: (List<Wish>) -> Unit,
    onFavorite: () -> Unit,
    others: List<WishedGame>,
    onMerge: (WishedGame) -> Unit,
    onSeparate: (WishedGame.Joined) -> Unit,
    onBack: () -> Unit,
) {
    var merging by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text("¿Borrar de la lista?") },
            text = {
                val shops = game.shops.joinToString(" y ") { it.label }
                Text(
                    (if (shops.isEmpty()) "" else "Se borra de esta lista, no de tu cuenta de $shops, y no volverá al actualizar. ") +
                        "Podrás recuperarlo en «Ver los borrados».",
                )
            },
            confirmButton = { TextButton(onClick = { removing = false; onRemove(game.wishes) }) { Text("Borrar") } },
            dismissButton = { TextButton(onClick = { removing = false }) { Text("Cancelar") } },
        )
    }
    if (merging) {
        MergeDialog(
            "Elige el juego que da nombre a los dos. Saldrán juntos, con los precios de ambos.",
            others,
            { it.title },
            { merging = false },
            onMerge,
        )
    }
    NeonScaffold(
        topBar = {
            TopAppBar(
                title = {},
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
                actions = {
                    FavoriteButton(game.favorite, onFavorite)
                    IconButton(onClick = { removing = true }) { Icon(Icons.Filled.Delete, "Borrar de la lista") }
                },
            )
        },
    ) { padding ->
        val shown = game.asGame.let { it.copy(coverUrl = it.coverUrl ?: details.coverUrl) }
        val scroll = rememberScrollState()
        Backdrop(shown, scroll)
        Column(
            Modifier.padding(padding).verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Cover(shown, Modifier.width(128.dp).aspectRatio(2f / 3f).shadow(10.dp, CoverShape).clip(CoverShape))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(game.title, style = MaterialTheme.typography.headlineSmall)
                    details.info?.releaseDate?.ifBlank { null }?.let {
                        Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    details.metacritic?.let {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetacriticBadge(it, large = true)
                            Text("Metacritic")
                        }
                    }
                }
            }
            game.owned?.let { owned ->
                Surface(
                    onClick = { onOpenGame(owned.game.id) },
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Ya lo tienes", style = MaterialTheme.typography.titleMedium)
                        Text(owned.libraries.joinToString(", "))
                        Text("Abrir en la biblioteca", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
            Panel {
                Text("Precio", style = MaterialTheme.typography.titleMedium)
                game.offers.forEachIndexed { index, offer ->
                    if (index > 0) HorizontalDivider()
                    OfferRow(
                        offer,
                        game.editions[index],
                        Modifier.clickable(offer.url.isNotEmpty(), onClickLabel = "Abrir la tienda") { onOpenUrl(offer.url) }
                            .padding(vertical = 14.dp),
                    )
                }
                if (game.offers.any { it.url.isNotEmpty() }) {
                    Text(
                        "Pulsa un precio para abrir la tienda.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (game.manual != null && game.shops.isNotEmpty()) {
                    TextButton(onClick = { onRemove(listOf(game.manual)) }) { Text("Quitar de los añadidos a mano") }
                }
            }
            Panel {
                Text("Uniones", style = MaterialTheme.typography.titleMedium)
                if (game.joined.isNotEmpty()) {
                    Text(
                        "Has unido estos juegos:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                game.joined.forEach { part ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(part.title, Modifier.weight(1f))
                        // El primero es el que da nombre: se separan los demás de él.
                        if (part.key != game.joined.first().key) TextButton(onClick = { onSeparate(part) }) { Text("Separar") }
                    }
                }
                if (others.isNotEmpty()) TextButton(onClick = { merging = true }) { Text("Unir con otro deseado") }
            }
            details.duration?.let { DurationSection(it.main, it.extra, it.full) }
            val languages = @Composable { LanguageSection(details.languages) }
            if (details.info != null) InfoSection(details.info, languages) else if (details.languages?.isEmpty == false) Panel { languages() }
            when {
                details.loading -> {
                    Text("Buscando información…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                details.error != null -> Column {
                    Text(details.error, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onRetry) { Text("Reintentar") }
                }
                details.info == null -> Text(
                    "No se ha encontrado más información de este juego.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
