package com.mrsantazos.biblioteca.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mrsantazos.biblioteca.data.Game
import com.mrsantazos.biblioteca.data.GameWithCopies
import com.mrsantazos.biblioteca.data.Language
import com.mrsantazos.biblioteca.sync.InfoProgress
import com.mrsantazos.biblioteca.update.UpdateState
import kotlinx.coroutines.launch

@Composable
fun LibraryScreen(
    state: LibraryState,
    filter: LibraryFilter,
    syncing: Boolean,
    update: UpdateState,
    onUpdate: () -> Unit,
    onFilter: ((LibraryFilter) -> LibraryFilter) -> Unit,
    onOpenGame: (Long) -> Unit,
    onHide: (ids: List<Long>, hidden: Boolean) -> Unit,
    onAdd: () -> Unit,
    onAccounts: () -> Unit,
    download: InfoProgress? = null,
    onContinueDownload: () -> Unit = {},
    onQueue: (ids: List<Long>, queued: Boolean) -> Unit = { _, _ -> },
    onFavorite: (ids: List<Long>, favorite: Boolean) -> Unit = { _, _ -> },
    onPlayed: (ids: List<Long>, played: Boolean) -> Unit = { _, _ -> },
    onCompleted: (ids: List<Long>, completed: Boolean) -> Unit = { _, _ -> },
    suggestions: Int = 0,
    onReview: () -> Unit = {},
    /** Juegos con algo que no se ha encontrado al terminar la descarga. */
    missing: Int = 0,
    onMissing: () -> Unit = {},
    onDismissMissing: () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
) {
    val grid = rememberLazyGridState()
    val atTop by remember { derivedStateOf { grid.firstVisibleItemIndex == 0 } }
    // Con el filtro de los juegos que ya se ven: si no, se movería la lista anterior.
    BackToTopWhenChanged(state.filter) { grid.scrollToItem(0) }
    // En el orden en que se marcan, que es el que tendrán en próximos. Sigue al filtrar, para juntar juegos de varias búsquedas.
    var selection by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    val selecting = selection.isNotEmpty()
    val toggle = { id: Long -> selection = if (id in selection) selection - id else selection + id }
    BackHandler(selecting) { selection = emptyList() }
    val messages = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    NeonScaffold(
        snackbarHost = { SnackbarHost(messages) },
        bottomBar = {
            if (selecting) {
                SelectionBar(
                    selected = remember(state.all, selection) { state.all.associateBy { it.game.id }.let { all -> selection.mapNotNull(all::get) } },
                    onAll = { selection = (selection + state.games.map { it.game.id }).distinct() },
                    onClose = { selection = emptyList() },
                    onHide = onHide,
                    onQueue = onQueue,
                    onFavorite = onFavorite,
                    onPlayed = onPlayed,
                    onCompleted = onCompleted,
                    onDone = { message, undo ->
                        selection = emptyList()
                        scope.launch {
                            messages.currentSnackbarData?.dismiss()
                            val answer = messages.showSnackbar(message, if (undo != null) "Deshacer" else null, duration = SnackbarDuration.Short)
                            if (answer == SnackbarResult.ActionPerformed) undo?.invoke()
                        }
                    },
                )
            } else {
                bottomBar()
            }
        },
        floatingActionButton = {
            if (state.total > 0 && !selecting) {
                ExtendedFloatingActionButton(
                    onClick = onAdd,
                    // Al bajar se encoge para no tapar las carátulas.
                    expanded = atTop,
                    icon = { Icon(Icons.Filled.Add, "Añadir juego") },
                    text = { Text("Añadir juego") },
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize()) {
            Header(padding.calculateTopPadding(), state, filter, onFilter)
            UpdateBanner(update, onUpdate)
            download?.let { InfoBanner(it, onContinueDownload, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            if (suggestions > 0) {
                Notice(
                    if (suggestions == 1) "Hay una pareja de juegos que puede ser el mismo" else "Hay $suggestions parejas de juegos que pueden ser el mismo",
                    "Revisar",
                    onReview,
                )
            }
            if (missing > 0) {
                Notice(
                    "Descarga terminada. " +
                        if (missing == 1) "A un juego le falta algo que no se ha encontrado." else "A $missing juegos les falta algo que no se ha encontrado.",
                    "Ver",
                    onMissing,
                    onDismissMissing,
                )
            }
            if (syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
            when {
                state.loading -> Unit
                state.total == 0 -> EmptyLibrary(syncing, onAccounts, onAdd)
                state.games.isEmpty() -> Message("Ningún juego coincide") {
                    TextButton(onClick = { onFilter { LibraryFilter(sortBy = it.sortBy) } }) { Text("Quitar filtros") }
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(108.dp),
                    state = grid,
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = 96.dp + padding.calculateBottomPadding(),
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    items(state.games, key = { it.game.id }) {
                        GameCard(
                            it,
                            selected = if (selecting) it.game.id in selection else null,
                            onLongClick = { toggle(it.game.id) },
                        ) { if (selecting) toggle(it.game.id) else onOpenGame(it.game.id) }
                    }
                }
            }
        }
    }
}

internal fun counted(n: Int, noun: String) = if (n == 1) "1 $noun" else "$n ${noun}s"

/** Cuántos juegos hay y cómo van, con los colores de las marcas de las carátulas. */
@Composable
private fun Counts(state: LibraryState) {
    val parts = listOf(
        Triple(state.halfway, "a medias", HalfwayColor),
        Triple(state.completed, if (state.completed == 1) "completado" else "completados", CompletedColor),
        Triple(state.unplayed, "sin jugar", MaterialTheme.colorScheme.outline),
    )
    Column(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp).clearAndSetSemantics {
            contentDescription = (listOf(counted(state.total, "juego")) + parts.map { "${it.first} ${it.second}" }).joinToString(", ")
        },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Count(state.total, if (state.total == 1) "juego" else "juegos", null)
            parts.forEach { (number, label, color) -> Count(number, label, color) }
        }
        // Lo que queda sin color son los ocultos.
        val rest = state.total - parts.sumOf { it.first }
        Row(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
            parts.filter { it.first > 0 }.forEach { (number, _, color) ->
                Box(Modifier.weight(number.toFloat()).fillMaxHeight().background(color))
            }
            if (rest > 0) Spacer(Modifier.weight(rest.toFloat()))
        }
    }
}

@Composable
private fun Count(number: Int, label: String, color: Color?) = Column {
    Text("$number", style = NumberStyle)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        color?.let { Box(Modifier.size(7.dp).background(it, CircleShape)) }
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Aviso con un botón, y otro para quitarlo si se puede. */
@Composable
private fun Notice(text: String, action: String, onAction: () -> Unit, onDismiss: (() -> Unit)? = null) = Surface(
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    shape = RoundedCornerShape(16.dp),
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
) {
    Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
        TextButton(onClick = onAction) { Text(action) }
        onDismiss?.let { IconButton(onClick = it) { Icon(Icons.Filled.Clear, "Quitar el aviso") } }
    }
}

/** Solo ocupa sitio cuando hay una versión nueva. */
@Composable
private fun UpdateBanner(state: UpdateState, onUpdate: () -> Unit) {
    val update = when (state) {
        UpdateState.None -> return
        is UpdateState.Available -> state.update
        is UpdateState.Downloading -> state.update
        is UpdateState.Installing -> state.update
    }
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Versión ${update.version} disponible", style = MaterialTheme.typography.titleMedium)
                    when (state) {
                        is UpdateState.Available -> (state.error ?: update.notes.lineSequence().first().ifBlank { null })
                            ?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 3) }
                        is UpdateState.Downloading -> Text("Descargando…", style = MaterialTheme.typography.bodyMedium)
                        else -> Text("Confirma la instalación", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (state !is UpdateState.Downloading) {
                    Button(onClick = onUpdate, modifier = Modifier.padding(start = 12.dp)) { Text("Actualizar") }
                }
            }
            if (state is UpdateState.Downloading) {
                LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
internal fun SearchField(query: String, hint: String, onQuery: (String) -> Unit) =
    TextField(
        value = query,
        onValueChange = onQuery,
        placeholder = { Text(hint) },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }) {
                    Icon(Icons.Filled.Clear, "Borrar búsqueda")
                }
            }
        },
        singleLine = true,
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    )

@Composable
private fun Header(
    top: Dp,
    state: LibraryState,
    filter: LibraryFilter,
    onFilter: ((LibraryFilter) -> LibraryFilter) -> Unit,
) {
    Logo(top)
    if (state.total > 0) Counts(state)
    if (state.total == 0) return

    SearchField(filter.query, "Buscar en tus bibliotecas") { text -> onFilter { it.copy(query = text) } }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = filter.onlyDuplicated,
            onClick = { onFilter { it.copy(onlyDuplicated = !it.onlyDuplicated) } },
            label = { Text("Repetidos (${state.duplicated})") },
            colors = FilterChipDefaults.filterChipColors(
                labelColor = MaterialTheme.colorScheme.tertiary,
                selectedContainerColor = MaterialTheme.colorScheme.tertiary,
                selectedLabelColor = MaterialTheme.colorScheme.onTertiary,
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary),
        )
        if (state.favorites > 0 || filter.onlyFavorites) {
            FilterChip(
                selected = filter.onlyFavorites,
                onClick = { onFilter { it.copy(onlyFavorites = !it.onlyFavorites) } },
                label = { Text("Favoritos (${state.favorites})") },
            )
        }
        ChoiceChip("Estado", Progress.entries, filter.progress, { it.label }) { value ->
            onFilter { it.copy(progress = value) }
        }
        ChoiceChip("Biblioteca", state.stores, filter.stores, { it.label }) { value ->
            onFilter { it.copy(stores = value) }
        }
        if (state.genres.isNotEmpty()) {
            ChoiceChip("Género", state.genres, filter.genres, { it }) { value -> onFilter { it.copy(genres = value) } }
        }
        ChoiceChip("Duración", DurationRange.entries, filter.durations, { it.label }) { value ->
            onFilter { it.copy(durations = value) }
        }
        LanguageChip("Voces", state.audio, filter.audio) { value -> onFilter { it.copy(audio = value) } }
        LanguageChip("Textos", state.text, filter.text) { value -> onFilter { it.copy(text = value) } }
        LanguageChip("Subtítulos", state.subtitles, filter.subtitles) { value -> onFilter { it.copy(subtitles = value) } }
        SortChip(filter.sortBy) { value -> onFilter { it.copy(sortBy = value) } }
        if (state.hidden > 0 || filter.hidden) {
            FilterChip(
                selected = filter.hidden,
                onClick = { onFilter { it.copy(hidden = !it.hidden) } },
                label = { Text("Ocultos (${state.hidden})") },
            )
        }
    }
    // Sin resultados ya lo dice el aviso del centro.
    if (filter.isActive && state.games.isNotEmpty()) {
        Text(
            counted(state.games.size, "resultado"),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

@Composable
private fun LanguageChip(name: String, options: List<Language>, selected: Set<Language>, onSelect: (Set<Language>) -> Unit) {
    if (options.isEmpty()) return
    ChoiceChip(name, options, selected, { it.label }, chipLabel = { "$name: ${it.label.lowercase()}" }, onSelect = onSelect)
}

/** Filtro desplegable con varias opciones a la vez. No se cierra al elegir, para poder seguir marcando. */
@Composable
internal fun <T> ChoiceChip(
    name: String,
    options: List<T>,
    selected: Set<T>,
    label: (T) -> String,
    /** Cómo se resume en el botón cuando solo hay una opción elegida. */
    chipLabel: (T) -> String = label,
    onSelect: (Set<T>) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected.isNotEmpty(),
            onClick = { open = true },
            label = {
                Text(
                    when (selected.size) {
                        0 -> name
                        1 -> chipLabel(selected.first())
                        else -> "$name (${selected.size})"
                    },
                )
            },
        )
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Todos") }, onClick = { onSelect(emptySet()); open = false })
            options.forEach { option ->
                val checked = option in selected
                DropdownMenuItem(
                    text = { Text(label(option)) },
                    leadingIcon = { Checkbox(checked, onCheckedChange = null) },
                    onClick = { onSelect(if (checked) selected - option else selected + option) },
                    modifier = Modifier.semantics { this.selected = checked },
                )
            }
        }
    }
}

@Composable
private fun SortChip(selected: SortBy, onSelect: (SortBy) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(selected = false, onClick = { open = true }, label = { Text("Orden: ${selected.label}") })
        DropdownMenu(open, onDismissRequest = { open = false }) {
            SortBy.entries.forEach { option ->
                DropdownMenuItem(text = { Text(option.label) }, onClick = { onSelect(option); open = false })
            }
        }
    }
}

internal val FavoriteColor = Color(0xFFC2185B)
private val CompletedColor = Color(0xFF3A9D55)
private val HalfwayColor = Color(0xFF2F7DD1)

/** Lo que se puede hacer con los juegos marcados. Si todos lo tienen ya, el botón lo quita. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectionBar(
    selected: List<GameWithCopies>,
    onAll: () -> Unit,
    onClose: () -> Unit,
    onHide: (List<Long>, Boolean) -> Unit,
    onQueue: (List<Long>, Boolean) -> Unit,
    onFavorite: (List<Long>, Boolean) -> Unit,
    onPlayed: (List<Long>, Boolean) -> Unit,
    onCompleted: (List<Long>, Boolean) -> Unit,
    onDone: (message: String, undo: (() -> Unit)?) -> Unit,
) = Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().neonEdge(top = true)) {
    Column(Modifier.navigationBarsPadding().padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Filled.Clear, "Dejar de seleccionar") }
            Text(
                if (selected.size == 1) "1 seleccionado" else "${selected.size} seleccionados",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            )
            TextButton(onClick = onAll) { Text("Seleccionar todos") }
        }
        // En los resultados, # es la «s» del plural.
        @Composable
        fun action(
            add: String, remove: String, added: String, removed: String,
            has: (Game) -> Boolean, change: (List<Long>, Boolean) -> Unit, canUndo: Boolean = false,
        ) {
            val on = !selected.all { has(it.game) }
            AssistChip(
                onClick = {
                    // Los que ya estaban así no se tocan, y deshacer tampoco los cambia.
                    val ids = selected.filter { has(it.game) != on }.map { it.game.id }
                    change(ids, on)
                    val result = (if (on) added else removed).replace("#", if (ids.size == 1) "" else "s")
                    onDone("${counted(ids.size, "juego")} $result", if (canUndo) ({ change(ids, !on) }) else null)
                },
                enabled = selected.isNotEmpty(),
                label = { Text(if (on) add else remove) },
            )
        }
        FlowRow(Modifier.padding(start = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            action("Ocultar", "Volver a mostrar", "oculto#", "otra vez a la vista", { it.hidden }, onHide, canUndo = true)
            action("Jugado", "Sin jugar", "jugado#", "sin jugar", { it.played }, onPlayed)
            action("Completado", "Sin completar", "completado#", "sin completar", { it.completed }, onCompleted)
            action("Añadir a favoritos", "Quitar de favoritos", "en favoritos", "fuera de favoritos", { it.favorite }, onFavorite, canUndo = true)
            action("Añadir a próximos", "Quitar de próximos", "en próximos", "fuera de próximos", { it.queuePosition != null }, onQueue)
        }
    }
}

/** @param selected nulo si no se están seleccionando juegos. */
@Composable
private fun GameCard(item: GameWithCopies, selected: Boolean?, onLongClick: () -> Unit, onClick: () -> Unit) {
    val game = item.game
    Column(
        Modifier.combinedClickable(
            onClickLabel = when (selected) {
                null -> "Abrir ficha"
                true -> "Quitar de la selección"
                false -> "Seleccionar"
            },
            onLongClickLabel = "Seleccionar varios",
            onLongClick = onLongClick,
            onClick = onClick,
        ).semantics { selected?.let { this.selected = it } },
    ) {
        Surface(
            shape = CoverShape,
            shadowElevation = 6.dp,
            border = when {
                selected == true -> BorderStroke(3.dp, MaterialTheme.colorScheme.primary)
                game.queuePosition != null -> BorderStroke(3.dp, MaterialTheme.colorScheme.secondary)
                else -> null
            },
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f),
        ) {
            Box {
                Cover(game, Modifier.fillMaxSize().alpha(if (game.hidden) 0.35f else 1f))
                game.metacritic?.let { MetacriticBadge(it, Modifier.align(Alignment.BottomEnd).padding(6.dp)) }
                if (game.favorite) {
                    CoverBadge(Icons.Filled.Favorite, "Favorito", FavoriteColor, Modifier.align(Alignment.BottomStart).padding(6.dp))
                }
                val corner = Modifier.align(Alignment.TopEnd).padding(6.dp)
                if (game.completed) {
                    CoverBadge(Icons.Filled.Check, "Completado", CompletedColor, corner)
                } else if (game.played) {
                    CoverBadge(Icons.Filled.PlayArrow, "Jugado, sin completar", HalfwayColor, corner)
                }
                selected?.let { SelectionMark(it) }
            }
        }
        Text(
            game.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp).semantics {
                if (game.queuePosition != null) stateDescription = "En próximos juegos"
            },
        )
        Text(
            item.libraries.joinToString(", ").ifEmpty { "Sin copias" },
            style = MaterialTheme.typography.bodySmall,
            color = if (item.isDuplicated) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (game.hidden) {
            Text(
                "Oculto",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (game.rating > 0) {
            Stars(game.rating, 14.dp, Modifier.padding(top = 2.dp))
        } else if (!game.completed) {
            Text(
                if (game.played) "Sin completar" else "Sin jugar",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BoxScope.SelectionMark(selected: Boolean) {
    val accent = MaterialTheme.colorScheme.primary
    if (selected) Box(Modifier.fillMaxSize().background(accent.copy(alpha = 0.3f)))
    Box(
        Modifier.align(Alignment.TopStart).padding(6.dp).size(26.dp)
            .background(if (selected) accent else Color.Black.copy(alpha = 0.5f), CircleShape)
            .border(2.dp, if (selected) accent else Color.White, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun CoverBadge(icon: ImageVector, description: String, color: Color, modifier: Modifier) = Icon(
    icon,
    description,
    tint = Color.White,
    modifier = modifier.background(color, CircleShape).padding(3.dp).size(16.dp),
)

@Composable
private fun EmptyLibrary(syncing: Boolean, onAccounts: () -> Unit, onAdd: () -> Unit) {
    if (syncing) return Message("Trayendo tus juegos…") {}
    Message("Tus estanterías están vacías") {
        Text(
            "Enlaza Steam, Epic o GOG para traer tus juegos, o añade a mano los que tienes en físico.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = onAccounts) { Text("Enlazar una tienda") }
        OutlinedButton(onClick = onAdd) { Text("Añadir un juego") }
    }
}

@Composable
private fun Message(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        content()
    }
}
