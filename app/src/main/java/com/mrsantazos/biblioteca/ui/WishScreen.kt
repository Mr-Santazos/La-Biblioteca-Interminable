package com.mrsantazos.biblioteca.ui

import android.text.format.DateUtils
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mrsantazos.biblioteca.data.Game
import com.mrsantazos.biblioteca.data.GameWithCopies
import com.mrsantazos.biblioteca.data.TitleNormalizer
import com.mrsantazos.biblioteca.data.Wish
import com.mrsantazos.biblioteca.data.WishSource
import com.mrsantazos.biblioteca.data.WishStatus
import com.mrsantazos.biblioteca.stores.ManualWishes

/**
 * Un juego deseado, con lo que cuesta en cada tienda en la que está apuntado, de más barato a más caro.
 *
 * @property manual el deseo escrito a mano, si lo hay. Solo está entre las ofertas si aporta algo.
 * @property owned el juego de la biblioteca, si ya se tiene.
 */
data class WishedGame(val title: String, val offers: List<Wish>, val owned: GameWithCopies?, val manual: Wish? = null) {
    val best get() = offers.first()

    /** La edición de una oferta, si no es la del título. */
    fun edition(offer: Wish) = name(offer).takeIf { TitleNormalizer.normalize(it) != TitleNormalizer.normalize(title) }
    val steamAppId
        get() = offers.find { it.source == WishSource.STEAM }?.externalId?.toLongOrNull() ?: manual?.let(ManualWishes::steamAppId)

    /** Para enseñar su carátula como las de la biblioteca. */
    val asGame
        get() = owned?.game ?: Game(
            title = title,
            normalizedTitle = "",
            coverUrl = offers.sortedBy { it.source }.firstNotNullOfOrNull { it.coverUrl },
            steamAppId = steamAppId,
        )

    companion object {
        fun group(wishes: List<Wish>, library: List<GameWithCopies>): List<WishedGame> {
            val owned = library.filter { it.copies.isNotEmpty() }
            val byAppId = owned.filter { it.game.steamAppId != null }.associateBy { it.game.steamAppId }
            val byTitle = owned.flatMap { item ->
                (item.copies.map { it.title } + item.game.title).map { TitleNormalizer.core(it) to item }
            }.toMap()
            // Cada tienda escribe el título a su manera, y puede tener apuntada otra edición.
            return wishes.groupBy { TitleNormalizer.core(name(it)) }.map { (key, offers) ->
                val title = offers.map(::name).minWith(compareBy({ TitleNormalizer.normalize(it).length }, { offers.indexOfFirst { o -> name(o) == it } }))
                val manual = offers.find { it.source == WishSource.MANUAL }
                // Su precio es el de Steam: no se repite.
                val shops = offers - setOfNotNull(manual)
                val extra = manual?.takeIf { shops.isEmpty() || it.url.isNotEmpty() && shops.none { shop -> shop.source == WishSource.STEAM } }
                val game = WishedGame(title, (shops + listOfNotNull(extra)).sortedBy(::cost), null, manual)
                game.copy(owned = byTitle[key] ?: game.steamAppId?.let { byAppId[it] })
            }
        }

        internal fun name(wish: Wish) = TitleNormalizer.withoutShop(wish.title)

        /** Dónde se vende, y para qué consola si es un juego físico. */
        internal fun shop(wish: Wish) = listOfNotNull(
            if (wish.source == WishSource.MANUAL && wish.url.isNotEmpty()) WishSource.STEAM.label else wish.source.label,
            wish.platform,
        ).joinToString(" · ")

        internal fun cost(wish: Wish) = if (wish.free) 0 else wish.price ?: Int.MAX_VALUE
    }
}

enum class WishOrder(val label: String) {
    PRICE("Más baratos"),
    DISCOUNT("Más rebajados"),
    TITLE("Título"),
}

enum class WishFilter(val label: String) {
    ALL("Todos"),
    MISSING("Me faltan"),
    OWNED("Ya los tengo"),
    ;

    fun matches(game: WishedGame) = this == ALL || (game.owned != null) == (this == OWNED)
}

@Composable
fun WishScreen(
    games: List<WishedGame>,
    status: List<WishStatus>,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onAdd: () -> Unit,
    onImport: (WishSource) -> Unit,
    onOpen: (WishedGame) -> Unit,
    bottomBar: @Composable () -> Unit,
) {
    var order by rememberSaveable { mutableStateOf(WishOrder.PRICE) }
    var filter by rememberSaveable { mutableStateOf(WishFilter.ALL) }
    val sorted = remember(games, order, filter) {
        val byTitle = compareBy<WishedGame> { TitleNormalizer.searchable(it.title) }
        games.filter(filter::matches).sortedWith(
            when (order) {
                WishOrder.PRICE -> compareBy<WishedGame> { WishedGame.cost(it.best) }.then(byTitle)
                WishOrder.DISCOUNT -> compareByDescending<WishedGame> { game -> game.offers.maxOf { it.discount } }.then(byTitle)
                WishOrder.TITLE -> byTitle
            },
        )
    }
    val list = rememberLazyListState()
    val atTop by remember { derivedStateOf { !list.canScrollBackward } }
    NeonScaffold(
        topBar = {
            NeonTopBar("Lista de deseos") {
                TextButton(onClick = onRefresh, enabled = !refreshing) {
                    Text(if (refreshing) "Actualizando…" else "Actualizar")
                }
            }
        },
        bottomBar = bottomBar,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                expanded = atTop,
                icon = { Icon(Icons.Filled.Add, "Añadir a mano") },
                text = { Text("Añadir a mano") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(
                state = list,
                // Abajo queda sitio para el botón de añadir.
                contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        WishSource.entries.forEach { source ->
                            val current = status.find { it.source == source }
                            if (source != WishSource.MANUAL || current?.error != null) SourceLine(source, current)
                        }
                        Text("Importar mi lista de:", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(WishSource.INSTANT_GAMING, WishSource.CEX).forEach { source ->
                                OutlinedButton(onClick = { onImport(source) }, modifier = Modifier.weight(1f)) { Text(source.label) }
                            }
                        }
                        if (games.isNotEmpty()) {
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                WishFilter.entries.forEach {
                                    FilterChip(
                                        selected = it == filter,
                                        onClick = { filter = it },
                                        label = { Text("${it.label} (${games.count(it::matches)})") },
                                    )
                                }
                            }
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                WishOrder.entries.forEach {
                                    FilterChip(selected = it == order, onClick = { order = it }, label = { Text(it.label) })
                                }
                            }
                        }
                    }
                }
                if (sorted.isEmpty() && games.isNotEmpty()) {
                    item { Text("Ningún juego coincide", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                items(sorted, key = { game -> "${game.best.source}:${game.best.externalId}" }) { WishRow(it) { onOpen(it) } }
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
        "${if (source == WishSource.MANUAL) "Añadidos a mano" else source.label}: " + (status?.error ?: updated?.let { "precios de $it".lowercase() } ?: "sin importar"),
        style = MaterialTheme.typography.bodySmall,
        color = if (status?.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun WishRow(game: WishedGame, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClickLabel = "Ver información", onClick = onClick).padding(10.dp),
    ) {
        Cover(game.asGame, Modifier.width(60.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(game.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            game.owned?.let {
                Text(
                    "Ya lo tienes en ${it.libraries.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            game.offers.forEach { OfferRow(it, game.edition(it), Modifier.padding(vertical = 4.dp)) }
        }
    }
}

@Composable
internal fun OfferRow(offer: Wish, edition: String?, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                WishedGame.shop(offer),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            edition?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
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
                // CeX siempre enseña el precio de lo que tiene.
                offer.source == WishSource.CEX -> "Agotado"
                else -> "Sin precio"
            },
            style = MaterialTheme.typography.titleSmall,
        )
    }
}
