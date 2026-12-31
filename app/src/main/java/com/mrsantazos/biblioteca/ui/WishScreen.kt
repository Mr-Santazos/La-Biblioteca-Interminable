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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mrsantazos.biblioteca.data.Game
import com.mrsantazos.biblioteca.data.GameWithCopies
import com.mrsantazos.biblioteca.data.TitleNormalizer
import com.mrsantazos.biblioteca.data.Wish
import com.mrsantazos.biblioteca.data.WishMerge
import com.mrsantazos.biblioteca.data.WishSource
import com.mrsantazos.biblioteca.data.WishStatus
import com.mrsantazos.biblioteca.scan.BoxTitle
import com.mrsantazos.biblioteca.scan.consoles
import com.mrsantazos.biblioteca.stores.ManualWishes
import java.util.concurrent.ConcurrentHashMap

/**
 * Un juego deseado, con lo que cuesta en cada tienda en la que está apuntado, de más barato a más caro.
 *
 * @property manual el deseo escrito a mano, si lo hay. Solo está entre las ofertas si aporta algo.
 * @property key el título reducido, que no cambia entre tiendas.
 * @property joined los juegos que ha unido el usuario, si los hay.
 * @property owned el juego de la biblioteca, si ya se tiene.
 */
data class WishedGame(
    val title: String,
    val offers: List<Wish>,
    val owned: GameWithCopies?,
    val manual: Wish? = null,
    val key: String = title,
    val favorite: Boolean = false,
    val joined: List<Joined> = emptyList(),
) {
    /** Uno de los juegos que forman otro porque el usuario los ha unido. */
    data class Joined(val key: String, val title: String)

    val keys get() = (listOf(key) + joined.map { it.key }).distinct()

    /** Todas las listas en las que está. */
    val wishes = (offers + listOfNotNull(manual)).distinct()

    /** Las tiendas de cuyas cuentas no se borra nada. */
    val shops get() = wishes.map { it.source }.filter { it != WishSource.MANUAL }.distinct()

    val best get() = offers.first()

    // Lo que cuesta calcular se guarda: la lista puede tener cientos de juegos, y la pantalla lo pide una y otra vez.

    /** La edición de cada oferta, si no es la del título. */
    val editions by lazy {
        val own = plain(title)
        offers.map { offer -> name(offer).takeIf { plain(it) != own } }
    }

    /** Dónde se jugaría cada uno de [wishes]. */
    val platforms by lazy { wishes.map(::platforms) }

    /** Donde mira el buscador: cómo lo llama cada tienda. */
    val searchText by lazy { (wishes.map(::name) + title).distinct().joinToString(" ", transform = TitleNormalizer::searchable) }

    /** Para ordenar por título. */
    val sortKey by lazy { TitleNormalizer.searchable(title) }

    val steamAppId
        get() = offers.find { it.source == WishSource.STEAM }?.externalId?.toLongOrNull() ?: manual?.let(ManualWishes::steamAppId)

    /** Para enseñar su carátula como las de la biblioteca. */
    val asGame by lazy {
        owned?.game ?: Game(
            title = title,
            normalizedTitle = "",
            coverUrl = offers.sortedBy { it.source }.firstNotNullOfOrNull { it.coverUrl },
            steamAppId = steamAppId,
        )
    }

    /** Hace los cálculos ya, para no dejarlos al hilo de la pantalla. */
    private fun prepare() {
        editions
        platforms
        sortKey
        searchText
        asGame
    }

    companion object {
        fun group(
            wishes: List<Wish>,
            library: List<GameWithCopies>,
            favorites: Collection<String> = emptySet(),
            merges: List<WishMerge> = emptyList(),
        ): List<WishedGame> {
            val owned = library.filter { it.copies.isNotEmpty() }
            val byAppId = owned.filter { it.game.steamAppId != null }.associateBy { it.game.steamAppId }
            val byTitle = owned.flatMap { item ->
                (item.copies.map { it.title } + item.game.title).distinct().map { core(it) to item }
            }.toMap()
            val into = merges.associate { it.title to it.into }
            // Cada tienda escribe el título a su manera, y puede tener apuntada otra edición.
            return wishes.groupBy { root(core(it), into) }.map { (key, offers) ->
                val parts = offers.groupBy { core(it) }
                val title = shortest(parts[key] ?: offers)
                val manual = offers.find { it.source == WishSource.MANUAL }
                // Su precio es el de Steam: no se repite.
                val shops = offers - setOfNotNull(manual)
                val extra = manual?.takeIf { shops.isEmpty() || it.url.isNotEmpty() && shops.none { shop -> shop.source == WishSource.STEAM } }
                val game = WishedGame(title, (shops + listOfNotNull(extra)).sortedBy(::cost), null, manual, key)
                val joined = if (parts.size > 1) parts.map { (part, wishes) -> Joined(part, shortest(wishes)) } else emptyList()
                game.copy(
                    joined = joined.sortedBy { it.key != key },
                    favorite = (parts.keys + key).any { it in favorites },
                    owned = (listOf(key) + parts.keys).firstNotNullOfOrNull { byTitle[it] } ?: game.steamAppId?.let { byAppId[it] },
                ).also { it.prepare() }
            }
        }

        internal fun name(wish: Wish) = names.getOrPut(wish.title) { TitleNormalizer.articleFirst(TitleNormalizer.withoutShop(wish.title)) }

        // La lista se rehace con cada cambio de la biblioteca, y los títulos son casi siempre los mismos.
        private val cores = ConcurrentHashMap<String, String>()
        private val names = ConcurrentHashMap<String, String>()

        private fun core(title: String) = cores.getOrPut(title) { TitleNormalizer.core(title) }

        private fun core(wish: Wish) = core(name(wish))

        private fun plain(title: String) = TitleNormalizer.withoutArticle(TitleNormalizer.normalize(title))

        /** El título más corto, sin contar el artículo; de los iguales, el que lo lleva. */
        private fun shortest(wishes: List<Wish>) =
            wishes.map(::name).minWith(compareBy({ plain(it).length }, { -TitleNormalizer.normalize(it).length }))

        /** El título con el que acaba yendo [key], siguiendo las uniones. */
        private fun root(key: String, into: Map<String, String>): String {
            val seen = mutableSetOf(key)
            var current = key
            while (true) current = into[current]?.takeIf(seen::add) ?: return current
        }

        /** Dónde se jugaría. Vacío si no se sabe. */
        internal fun platforms(wish: Wish): Set<String> = when (wish.source) {
            WishSource.STEAM -> setOf(PC)
            // Casi todo es de PC, y si es de otra plataforma lo dice el título. Algunos valen para las dos.
            WishSource.INSTANT_GAMING -> setOfNotNull(
                BoxTitle.platformIn(wish.title).ifEmpty { PC },
                PC.takeIf { pcTitle.containsMatchIn(wish.title) },
            )
            WishSource.CEX -> wish.platform?.substringBefore(" · ")?.takeIf { it in consoles }.let(::setOfNotNull)
            WishSource.MANUAL -> if (wish.url.isNotEmpty()) setOf(PC) else emptySet()
        }

        private const val PC = "PC"
        private val pcTitle = Regex("\\b(?:pc|steam|windows)\\b", RegexOption.IGNORE_CASE)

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

/** Lo que se pide a la lista. De cada juego cuentan solo los precios que cumplen a la vez la lista y la consola. */
internal data class WishQuery(
    val filter: WishFilter = WishFilter.ALL,
    val sources: Set<WishSource> = emptySet(),
    val consoles: Set<String> = emptySet(),
    val onlyFavorites: Boolean = false,
    val order: WishOrder = WishOrder.PRICE,
    val favoritesFirst: Boolean = true,
    val text: String = "",
) {
    val isActive get() = filter != WishFilter.ALL || sources.isNotEmpty() || consoles.isNotEmpty() || onlyFavorites || text.isNotBlank()

    private fun matching(game: WishedGame) = game.wishes.filterIndexed { index, wish ->
        (sources.isEmpty() || wish.source in sources) && (consoles.isEmpty() || game.platforms[index].any(consoles::contains))
    }

    fun apply(games: List<WishedGame>): List<WishedGame> {
        val words = TitleNormalizer.searchable(text).split(' ').filter { it.isNotEmpty() }
        val found = games.filter { game -> words.all { it in game.searchText } }.filter { filter.matches(it) && (!onlyFavorites || it.favorite) }
            .map { it to matching(it) }.filter { it.second.isNotEmpty() }
        val byTitle = compareBy<Pair<WishedGame, List<Wish>>> { it.first.sortKey }
        val sorted = found.sortedWith(
            when (order) {
                WishOrder.PRICE -> compareBy<Pair<WishedGame, List<Wish>>> { it.second.minOf(WishedGame::cost) }.then(byTitle)
                WishOrder.DISCOUNT -> compareByDescending<Pair<WishedGame, List<Wish>>> { found -> found.second.maxOf { it.discount } }.then(byTitle)
                WishOrder.TITLE -> byTitle
            },
        ).map { it.first }
        return if (favoritesFirst) sorted.sortedBy { !it.favorite } else sorted
    }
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
    onFavorite: (WishedGame) -> Unit,
    removed: List<Wish>,
    onRestore: (List<Wish>) -> Unit,
    bottomBar: @Composable () -> Unit,
) {
    var order by rememberSaveable { mutableStateOf(WishOrder.PRICE) }
    var filter by rememberSaveable { mutableStateOf(WishFilter.ALL) }
    var sources by rememberSaveable { mutableStateOf(emptySet<WishSource>()) }
    var platforms by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var onlyFavorites by rememberSaveable { mutableStateOf(false) }
    var favoritesFirst by rememberSaveable { mutableStateOf(true) }
    var text by rememberSaveable { mutableStateOf("") }
    val query = WishQuery(filter, sources, platforms, onlyFavorites, order, favoritesFirst, text)
    val sorted = remember(games, query) { query.apply(games) }
    val favorites = remember(games) { games.filter { it.favorite }.mapTo(HashSet()) { it.key } }
    // Lo que ofrecen los filtros, que no cambia al usarlos.
    val counts = remember(games) { WishFilter.entries.associateWith { games.count(it::matches) } }
    val usedLists = remember(games) { games.flatMapTo(HashSet()) { game -> game.wishes.map { it.source } } }
    val usedConsoles = remember(games) { games.flatMapTo(HashSet()) { it.platforms.flatten() } }
    val removedCount = remember(removed) { WishedGame.group(removed, emptyList()).size }
    var showRemoved by rememberSaveable { mutableStateOf(false) }
    if (showRemoved && removed.isNotEmpty()) RemovedDialog(removed, onRestore) { showRemoved = false }
    val list = rememberLazyListState()
    BackToTopWhenChanged(query) { list.scrollToItem(0) }
    var chosenPanel by rememberSaveable { mutableStateOf<WishPanel?>(null) }
    // Sin deseos, lo primero es importarlos.
    val panel = if (games.isEmpty()) WishPanel.LISTS else chosenPanel
    // Al marcar un favorito, el juego sube, pero la lista se queda donde estaba.
    var shownFavorites by remember { mutableStateOf<Set<String>>(favorites) }
    SideEffect {
        if (favorites != shownFavorites) {
            shownFavorites = favorites
            if (!list.isScrollInProgress) list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        }
    }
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
            // Fijo, para tenerlo a mano estés donde estés de la lista.
            if (games.isNotEmpty()) SearchField(text, "Buscar en tus deseos") { text = it }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (games.isNotEmpty()) {
                    val active = listOf(filter != WishFilter.ALL, sources.isNotEmpty(), platforms.isNotEmpty(), onlyFavorites).count { it }
                    PanelChip(
                        if (active == 0) "Filtros y orden" else "Filtros y orden ($active)",
                        open = panel == WishPanel.FILTERS,
                        highlighted = active > 0,
                    ) { chosenPanel = if (it) WishPanel.FILTERS else null }
                }
                PanelChip(
                    "Listas y precios",
                    open = panel == WishPanel.LISTS,
                    // Plegado, un fallo de una tienda tiene que seguir viéndose.
                    failed = status.any { it.error != null },
                ) { chosenPanel = if (it) WishPanel.LISTS else null }
            }
            // Los paneles se desplazan por dentro, para que con letra grande no se coman la lista.
            if (panel != null) {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = if (panel == WishPanel.LISTS) Arrangement.spacedBy(8.dp) else Arrangement.Top,
                ) {
                    if (panel == WishPanel.FILTERS) {
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            WishFilter.entries.forEach {
                                FilterChip(
                                    selected = it == filter,
                                    onClick = { filter = it },
                                    label = { Text("${it.label} (${counts[it]})") },
                                )
                            }
                        }
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val lists = WishSource.entries.filter { it in sources || it in usedLists }
                            val inUse = usedConsoles + platforms
                            ChoiceChip("Lista", lists, sources, ::listLabel) { sources = it }
                            ChoiceChip("Consola", consoles.filter { it in inUse }, platforms, { it }) { platforms = it }
                            FilterChip(
                                selected = onlyFavorites,
                                onClick = { onlyFavorites = !onlyFavorites },
                                label = { Text("Favoritos (${favorites.size})") },
                            )
                        }
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = favoritesFirst,
                                onClick = { favoritesFirst = !favoritesFirst },
                                label = { Text("Favoritos primero") },
                            )
                            WishOrder.entries.forEach {
                                FilterChip(selected = it == order, onClick = { order = it }, label = { Text(it.label) })
                            }
                        }
                    } else {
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
                        if (removed.isNotEmpty()) {
                            TextButton(onClick = { showRemoved = true }) { Text("Ver los borrados ($removedCount)") }
                        }
                    }
                }
            }
            if (query.isActive && sorted.isNotEmpty()) {
                Text(
                    counted(sorted.size, "resultado"),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            LazyColumn(
                state = list,
                // Abajo queda sitio para el botón de añadir.
                contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (sorted.isEmpty() && games.isNotEmpty()) {
                    item { Text("Ningún juego coincide", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                items(sorted, key = { it.key }) { game -> WishRow(game, { onFavorite(game) }) { onOpen(game) } }
            }
        }
    }
}

/** Lo que se despliega encima de la lista. Solo uno a la vez, para dejar sitio a los juegos. */
private enum class WishPanel { FILTERS, LISTS }

@Composable
private fun PanelChip(
    label: String,
    open: Boolean,
    highlighted: Boolean = false,
    failed: Boolean = false,
    onOpen: (Boolean) -> Unit,
) = FilterChip(
    selected = highlighted,
    onClick = { onOpen(!open) },
    label = { Text(label, color = if (failed) MaterialTheme.colorScheme.error else Color.Unspecified) },
    leadingIcon = if (failed) {
        { Icon(Icons.Filled.Warning, "Con fallos", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error) }
    } else {
        null
    },
    trailingIcon = { Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null, Modifier.size(18.dp)) },
    modifier = Modifier.semantics { stateDescription = if (open) "Desplegado" else "Plegado" },
)

/** Los deseos borrados, para poder recuperarlos. */
@Composable
internal fun RemovedDialog(removed: List<Wish>, onRestore: (List<Wish>) -> Unit, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Borrados") },
    text = {
        LazyColumn(Modifier.heightIn(max = 400.dp)) {
            items(WishedGame.group(removed, emptyList()).sortedBy { TitleNormalizer.searchable(it.title) }, key = { it.key }) { game ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(game.title)
                        Text(
                            game.wishes.map(WishedGame::shop).distinct().joinToString(", "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { onRestore(game.wishes) }) { Text("Recuperar") }
                }
            }
        }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
)

private fun listLabel(source: WishSource) = if (source == WishSource.MANUAL) "Añadidos a mano" else source.label

@Composable
internal fun FavoriteButton(favorite: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) =
    IconButton(onClick = onClick, modifier = modifier) {
        if (favorite) {
            Icon(Icons.Filled.Favorite, "Quitar de favoritos", tint = MaterialTheme.colorScheme.error)
        } else {
            Icon(Icons.Filled.FavoriteBorder, "Añadir a favoritos")
        }
    }

@Composable
private fun SourceLine(source: WishSource, status: WishStatus?) {
    val updated = status?.updatedAt?.let {
        DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    }
    Text(
        "${listLabel(source)}: " + (status?.error ?: updated?.let { "precios de $it".lowercase() } ?: "sin importar"),
        style = MaterialTheme.typography.bodySmall,
        color = if (status?.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun WishRow(game: WishedGame, onFavorite: () -> Unit, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClickLabel = "Ver información", onClick = onClick).padding(10.dp),
    ) {
        Cover(game.asGame, Modifier.width(60.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    game.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                FavoriteButton(game.favorite, onFavorite, Modifier.size(32.dp))
            }
            game.owned?.let {
                Text(
                    "Ya lo tienes en ${it.libraries.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            game.offers.forEachIndexed { index, offer -> OfferRow(offer, game.editions[index], Modifier.padding(vertical = 4.dp)) }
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
