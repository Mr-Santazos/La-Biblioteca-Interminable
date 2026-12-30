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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.mrsantazos.biblioteca.data.GameInfo
import com.mrsantazos.biblioteca.data.GameLanguages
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
    onRemove: () -> Unit,
    onBack: () -> Unit,
) {
    NeonScaffold(
        topBar = {
            TopAppBar(
                title = {},
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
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
                        game.edition(offer),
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
                if (game.manual != null) {
                    TextButton(onClick = onRemove) { Text("Quitar de los añadidos a mano") }
                }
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
