package com.mrsantazos.biblioteca.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mrsantazos.biblioteca.data.Copy
import com.mrsantazos.biblioteca.data.Game
import com.mrsantazos.biblioteca.data.GameInfo
import com.mrsantazos.biblioteca.data.GameLanguages
import com.mrsantazos.biblioteca.data.GameWithCopies
import com.mrsantazos.biblioteca.data.Language
import com.mrsantazos.biblioteca.data.Merge
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.data.TitleNormalizer
import com.mrsantazos.biblioteca.info.CoverOption
import com.mrsantazos.biblioteca.info.looksEnglish
import com.mrsantazos.biblioteca.sync.readableMessage
import java.io.IOException

interface GameActions {
    fun setPlayed(played: Boolean)
    fun setCompleted(completed: Boolean)
    fun setRating(rating: Int)
    fun setNotes(notes: String)
    fun setMetacritic(score: Int?)
    fun setHidden(hidden: Boolean)
    fun setFavorite(favorite: Boolean)
    fun setQueued(queued: Boolean)
    /** Sin ninguno, se vuelven a buscar en las tiendas. */
    fun setLanguages(audio: Set<Language>, text: Set<Language>, subtitles: Set<Language>)
    fun rename(title: String)
    fun mergeInto(other: Long)
    fun split(copy: Copy)
    fun unmerge(merge: Merge)
    suspend fun findCovers(text: String): List<CoverOption>
    fun chooseCover(url: String)
    fun useDevicePhoto(uri: Uri)
    fun searchCoverOnGoogle(title: String)
    fun deleteCopy(copy: Copy)
    fun deleteGame()
}

private enum class GameDialog { RENAME, METACRITIC, MERGE, UNMERGE, COVER, LANGUAGES }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameScreen(
    item: GameWithCopies,
    info: GameInfo?,
    languages: GameLanguages?,
    others: List<Game>,
    merges: List<Merge>,
    actions: GameActions,
    onBack: () -> Unit,
) {
    val game = item.game
    // Si sus copias ya se han separado una a una, no queda nada que desunir.
    val undoable = merges.filter { it.copiesIn(item).isNotEmpty() }
    var dialog by rememberSaveable { mutableStateOf<GameDialog?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
                actions = {
                    IconButton(onClick = { actions.setFavorite(!game.favorite) }) {
                        if (game.favorite) {
                            Icon(Icons.Filled.Favorite, "Quitar de favoritos", tint = MaterialTheme.colorScheme.error)
                        } else {
                            Icon(Icons.Filled.FavoriteBorder, "Añadir a favoritos")
                        }
                    }
                    var open by remember { mutableStateOf(false) }
                    IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, "Más opciones") }
                    DropdownMenu(open, onDismissRequest = { open = false }) {
                        @Composable
                        fun option(text: String, action: () -> Unit) =
                            DropdownMenuItem(text = { Text(text) }, onClick = { open = false; action() })
                        option("Cambiar el título") { dialog = GameDialog.RENAME }
                        option("Cambiar la carátula") { dialog = GameDialog.COVER }
                        option("Unir con otro juego") { dialog = GameDialog.MERGE }
                        if (undoable.isNotEmpty() || item.copies.size > 1) {
                            option("Desunir") { dialog = GameDialog.UNMERGE }
                        }
                        option(if (game.hidden) "Volver a mostrar" else "Ocultar") { actions.setHidden(!game.hidden) }
                        // Los de una tienda enlazada volverían en la siguiente sincronización.
                        if (item.copies.isEmpty()) option("Eliminar") { actions.deleteGame() }
                    }
                },
            )
        },
    ) { padding ->
        val scroll = rememberScrollState()
        Backdrop(game, scroll)
        Column(
            Modifier
                .padding(padding)
                .imePadding()
                .verticalScroll(scroll)
                .padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Cover(game, Modifier.width(128.dp).aspectRatio(2f / 3f).shadow(10.dp, CoverShape).clip(CoverShape))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(game.title, style = MaterialTheme.typography.headlineSmall)
                    if (item.playtimeMinutes > 0) {
                        Text(
                            "${formatPlaytime(item.playtimeMinutes)} jugadas",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    info?.releaseDate?.ifBlank { null }?.let {
                        Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    MetacriticRow(game) { dialog = GameDialog.METACRITIC }
                }
            }
            if (item.isDuplicated) DuplicateNotice(item)

            Panel {
                Text("Tu partida", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToggleChip("Jugado", game.played) { actions.setPlayed(!game.played) }
                    ToggleChip("Completado", game.completed) { actions.setCompleted(!game.completed) }
                }
                val queued = game.queuePosition != null
                ToggleChip("En próximos juegos", queued) { actions.setQueued(!queued) }
                StarPicker(game.rating, actions::setRating)
            }

            DurationSection(game.durationMain, game.durationExtra, game.durationFull)

            Panel {
                Text("En tus bibliotecas", style = MaterialTheme.typography.titleMedium)
                if (item.copies.isEmpty()) {
                    Text(
                        "Ya no está en ninguna. Se conserva por lo que anotaste.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                item.copies.sortedBy { it.store }.forEachIndexed { index, copy ->
                    if (index > 0) HorizontalDivider()
                    CopyRow(copy, canSplit = item.copies.size > 1, actions)
                }
            }

            val automatic = undoable.filter { it.automatic }
            if (automatic.isNotEmpty()) AutomaticMerges(item, automatic, actions::unmerge)

            val languageSection = @Composable { LanguageSection(languages) { dialog = GameDialog.LANGUAGES } }
            if (info != null) InfoSection(info, languageSection) else Panel { languageSection() }

            Notes(game, actions::setNotes)
        }
    }

    when (dialog) {
        GameDialog.RENAME -> TextDialog("Cambiar el título", game.title, { it.isNotBlank() }, { dialog = null }) {
            actions.rename(it)
        }
        GameDialog.METACRITIC -> TextDialog(
            title = "Nota de Metacritic",
            initial = game.metacritic?.toString().orEmpty(),
            isValid = { text -> text.isBlank() || text.trim().toIntOrNull() in 0..100 },
            onDismiss = { dialog = null },
            label = "De 0 a 100, o vacío para quitarla",
            keyboard = KeyboardType.Number,
        ) { actions.setMetacritic(it.trim().toIntOrNull()) }
        GameDialog.MERGE -> MergeDialog(others, { dialog = null }, actions::mergeInto)
        GameDialog.UNMERGE -> UnmergeDialog(item, undoable, { dialog = null }, actions)
        GameDialog.LANGUAGES -> LanguageDialog(languages, { dialog = null }, actions::setLanguages)
        GameDialog.COVER -> CoverDialog(game.title, { dialog = null }, actions)
        null -> Unit
    }
}

@Composable
internal fun DurationSection(main: Int?, extra: Int?, full: Int?) {
    val times = listOf("Historia" to main, "Con extras" to extra, "Al 100 %" to full)
        .mapNotNull { (label, minutes) -> minutes?.let { label to it } }
    if (times.isEmpty()) return
    Panel {
        Text("Duración estimada", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            times.forEach { (label, minutes) ->
                Column {
                    Text(formatDuration(minutes), style = NumberStyle)
                    Text(
                        label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Text(
            "Según HowLongToBeat",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Qué juegos ha juntado la aplicación en este, para corregirlo si está mal. */
@Composable
private fun AutomaticMerges(item: GameWithCopies, merges: List<Merge>, onUnmerge: (Merge) -> Unit) {
    Panel {
        Text("Unidos automáticamente", style = MaterialTheme.typography.titleMedium)
        merges.forEach { merge ->
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(merge.title, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        merge.copiesIn(item).joinToString(", ") { it.libraryLabel } + ". ${merge.reason}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { onUnmerge(merge) }) { Text("No es el mismo") }
            }
        }
    }
}

@Composable
private fun UnmergeDialog(item: GameWithCopies, merges: List<Merge>, onDismiss: () -> Unit, actions: GameActions) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Desunir") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                @Composable
                fun option(title: String, detail: String, action: () -> Unit) = Column(
                    Modifier.fillMaxWidth().clickable { action(); onDismiss() }.padding(vertical = 10.dp),
                ) {
                    Text(title, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (merges.isNotEmpty()) {
                    Text("Juegos unidos. Vuelven como estaban antes, con su valoración y sus notas.")
                    merges.forEach { merge ->
                        val copies = merge.copiesIn(item).joinToString(", ") { it.libraryLabel }
                        option(merge.title, if (merge.automatic) "$copies. Unido automáticamente" else copies) {
                            actions.unmerge(merge)
                        }
                    }
                }
                if (item.copies.size > 1) {
                    Text(
                        "También puedes sacar una sola copia a un juego aparte:",
                        modifier = Modifier.padding(top = if (merges.isEmpty()) 0.dp else 12.dp),
                    )
                    item.copies.sortedBy { it.store }.forEach { copy ->
                        option(copy.title, "Copia de ${copy.libraryLabel}") { actions.split(copy) }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun CoverDialog(title: String, onDismiss: () -> Unit, actions: GameActions) {
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            actions.useDevicePhoto(uri)
            onDismiss()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cambiar la carátula") },
        text = {
            CoverPicker(
                title = title,
                findCovers = actions::findCovers,
                onChoose = { actions.chooseCover(it); onDismiss() },
                onGoogle = { actions.searchCoverOnGoogle(it); onDismiss() },
                onDevice = { gallery.launch("image/*") },
            )
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
fun CoverPicker(
    title: String,
    findCovers: suspend (String) -> List<CoverOption>,
    onChoose: (String) -> Unit,
    onGoogle: (String) -> Unit,
    onDevice: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(title) }
    var search by rememberSaveable { mutableStateOf(title) }
    var found by remember { mutableStateOf<List<CoverOption>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(search) {
        found = null
        error = null
        try {
            found = findCovers(search)
        } catch (e: IOException) {
            error = readableMessage(e)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("Buscar por título") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search = text }),
            trailingIcon = {
                IconButton(onClick = { search = text }) { Icon(Icons.Filled.Search, "Buscar") }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onGoogle(text) }, modifier = Modifier.weight(1f)) { Text("Google") }
            OutlinedButton(onClick = onDevice, modifier = Modifier.weight(1f)) { Text("Foto del móvil") }
        }
        val options = found
        when {
            error != null -> Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
            options == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            options.isEmpty() -> Text("No hay ninguna. Prueba con un título más corto o en inglés, o búscala en Google.")
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.heightIn(max = 400.dp),
            ) {
                gridItems(options, key = { it.url }) { option ->
                    Column(Modifier.clickable { onChoose(option.url) }) {
                        AsyncImage(
                            model = option.url,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        )
                        Text(
                            option.title,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            option.source,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetacriticRow(game: Game, onEdit: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        game.metacritic?.let { MetacriticBadge(it, large = true) }
        TextButton(onClick = onEdit) {
            Text(
                when {
                    game.metacritic != null -> "Metacritic"
                    game.infoCheckedAt == null && game.metacriticCheckedAt == null -> "Buscando nota…"
                    else -> "Poner nota de Metacritic"
                },
            )
        }
    }
}

/** @param languages va después del editor. */
@Composable
internal fun InfoSection(info: GameInfo, languages: @Composable () -> Unit = {}) {
    val browser = LocalUriHandler.current
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Sobre el juego", style = MaterialTheme.typography.titleMedium)
            if (info.description.isNotBlank()) Description(info)
            val screenshots = info.screenshots.lines().filter { it.isNotBlank() }
            if (screenshots.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(screenshots) { url ->
                        AsyncImage(
                            model = url,
                            contentDescription = "Captura del juego",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .height(150.dp)
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        )
                    }
                }
            }
            listOf("Género" to info.genres, "Desarrollador" to info.developers, "Editor" to info.publishers)
                .filter { it.second.isNotBlank() }
                .forEach { (label, value) ->
                    Column {
                        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(value)
                    }
                }
            languages()
            TextButton(onClick = { browser.openUri(info.sourceUrl) }, contentPadding = PaddingValues(0.dp)) {
                Text("Ver en ${info.source}")
            }
        }
    }
}

@Composable
private fun Description(info: GameInfo) {
    var original by rememberSaveable { mutableStateOf(false) }
    val translated = info.descriptionEs.isNotBlank()
    Column {
        ExpandableText(if (translated && !original) info.descriptionEs else info.description)
        if (translated) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Caption("Traducido por Google", Modifier.weight(1f))
                TextButton(onClick = { original = !original }) { Text(if (original) "Ver traducción" else "Ver original") }
            }
        } else if (looksEnglish(info.description)) {
            Caption("Se verá en castellano cuando se descargue el traductor.")
        }
    }
}

@Composable
private fun Caption(text: String, modifier: Modifier = Modifier) = Text(
    text,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = modifier,
)

/** Primero, qué hay en castellano; después, los idiomas que interesan. Sin [onEdit] no se pueden cambiar. */
@Composable
internal fun LanguageSection(languages: GameLanguages?, onEdit: (() -> Unit)? = null) {
    if (languages == null || languages.isEmpty) {
        if (onEdit == null) return
        Column {
            Text("Idiomas", style = MaterialTheme.typography.titleMedium)
            Text(
                "No se sabe en qué idiomas está.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            TextButton(onClick = onEdit, contentPadding = PaddingValues(0.dp)) { Text("Poner idiomas") }
        }
        return
    }
    val kinds = when {
        languages.source == Store.NINTENDO.label -> listOf("Disponible en" to languages.textLanguages)
        languages.textsIncludeSubtitles ->
            listOf("Voces" to languages.audioLanguages, "Textos y subtítulos" to languages.textLanguages)
        else -> listOf(
            "Voces" to languages.audioLanguages,
            "Textos" to languages.textLanguages,
            "Subtítulos" to languages.subtitleLanguages,
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Idiomas", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val any = kinds.any { Language.SPANISH in it.second }
            Icon(
                if (any) Icons.Filled.Check else Icons.Filled.Clear,
                null,
                tint = if (any) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
            Text(spanishSummary(languages), style = MaterialTheme.typography.bodyLarge)
        }
        kinds.filter { it.second.isNotEmpty() }.forEach { (label, list) ->
            Column {
                Caption(label)
                Text(Language.relevant(list).joinToString(", ") { it.label })
            }
        }
        Caption(
            when (languages.source) {
                GameLanguages.BY_HAND -> "Los has puesto tú."
                Store.NINTENDO.label -> "Según Nintendo, que no distingue las voces de los textos. En otras tiendas puede cambiar."
                else -> "Según ${languages.source.ifEmpty { "Steam" }}. En otras tiendas puede cambiar."
            },
        )
        onEdit?.let { TextButton(onClick = it, contentPadding = PaddingValues(0.dp)) { Text("Cambiar idiomas") } }
    }
}

/** Para marcar a mano los idiomas de las voces, los textos y los subtítulos. */
@Composable
private fun LanguageDialog(
    current: GameLanguages?,
    onDismiss: () -> Unit,
    onSave: (audio: Set<Language>, text: Set<Language>, subtitles: Set<Language>) -> Unit,
) {
    // Con sus números, como en la base de datos, para que no se pierdan al girar el móvil.
    val audio = rememberSaveable { mutableStateOf(current?.audio.orEmpty()) }
    val text = rememberSaveable { mutableStateOf(current?.text.orEmpty()) }
    val subtitles = rememberSaveable {
        mutableStateOf(current?.subtitleLanguages.orEmpty().joinToString(",") { it.code.toString() })
    }
    val columns = listOf("Voces" to audio, "Textos" to text, "Subtítulos" to subtitles)
    var all by rememberSaveable { mutableStateOf(false) }
    fun save() = onSave(Language.parse(audio.value), Language.parse(text.value), Language.parse(subtitles.value))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Idiomas") },
        text = {
            Column {
                Row {
                    Box(Modifier.weight(1f))
                    columns.forEach { (label, _) ->
                        Text(
                            if (label == "Subtítulos") "Subt." else label,
                            style = MaterialTheme.typography.labelMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.width(48.dp),
                        )
                    }
                }
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    items(if (all) Language.entries else Language.MAIN) { language ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(language.label, Modifier.weight(1f))
                            columns.forEach { (label, codes) ->
                                val chosen = Language.parse(codes.value)
                                Checkbox(
                                    checked = language in chosen,
                                    onCheckedChange = { checked ->
                                        val now = if (checked) chosen + language else chosen - language
                                        codes.value = now.joinToString(",") { it.code.toString() }
                                    },
                                    modifier = Modifier.width(48.dp).semantics { contentDescription = "$label: ${language.label}" },
                                )
                            }
                        }
                    }
                    if (!all) item { TextButton(onClick = { all = true }) { Text("Ver más idiomas") } }
                }
                if (current?.byHand == true) {
                    TextButton(onClick = { onSave(emptySet(), emptySet(), emptySet()); onDismiss() }) {
                        Text("Volver a buscarlos en las tiendas")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { save(); onDismiss() }) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

internal fun spanishSummary(languages: GameLanguages): String {
    val audio = Language.SPANISH in languages.audioLanguages
    val text = Language.SPANISH in languages.textLanguages
    val subtitles = Language.SPANISH in languages.subtitleLanguages
    return when {
        languages.source == Store.NINTENDO.label && text -> "En castellano, aunque no se sabe si las voces también"
        audio && text -> "Completamente en castellano, con voces dobladas"
        audio -> "Voces en castellano, con los textos en otro idioma"
        text && subtitles -> "Textos y subtítulos en castellano, sin doblar"
        text -> "Textos en castellano, sin doblar"
        subtitles -> "Solo los subtítulos en castellano"
        listOf(languages.audioLanguages, languages.textLanguages, languages.subtitleLanguages)
            .any { Language.LATIN_AMERICAN in it } -> "No está en castellano, pero sí en español de Latinoamérica"
        else -> "No está en castellano"
    }
}

@Composable
private fun ExpandableText(text: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Text(
        text,
        maxLines = if (expanded) Int.MAX_VALUE else 6,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clickable(onClickLabel = if (expanded) "Ver menos" else "Ver más") { expanded = !expanded },
    )
}

@Composable
private fun DuplicateNotice(item: GameWithCopies) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Lo tienes en ${item.libraries.size} bibliotecas", style = MaterialTheme.typography.titleMedium)
            Text(item.libraries.joinToString(", "))
        }
    }
}

@Composable
private fun ToggleChip(label: String, selected: Boolean, onClick: () -> Unit) = FilterChip(
    selected = selected,
    onClick = onClick,
    label = { Text(label) },
    leadingIcon = if (selected) ({ Icon(Icons.Filled.Check, null) }) else null,
)

@Composable
private fun CopyRow(copy: Copy, canSplit: Boolean, actions: GameActions) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(copy.libraryLabel, style = MaterialTheme.typography.bodyLarge)
            val details = listOfNotNull(
                if (copy.manual) "Añadido a mano" else null,
                copy.playtimeMinutes.takeIf { it > 0 }?.let(::formatPlaytime),
            )
            if (details.isNotEmpty()) {
                Text(
                    details.joinToString(", "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (canSplit) TextButton(onClick = { actions.split(copy) }) { Text("Separar") }
        if (copy.manual) TextButton(onClick = { actions.deleteCopy(copy) }) { Text("Quitar") }
    }
}

@Composable
private fun Notes(game: Game, onSave: (String) -> Unit) {
    var text by rememberSaveable(game.id) { mutableStateOf(game.notes) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it; onSave(it) },
        label = { Text("Notas") },
        shape = RoundedCornerShape(20.dp),
        minLines = 3,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun TextDialog(
    title: String,
    initial: String,
    isValid: (String) -> Boolean,
    onDismiss: () -> Unit,
    label: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    onSave: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = label?.let { { Text(it) } },
                isError = !isValid(text),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            )
        },
        confirmButton = {
            TextButton(enabled = isValid(text), onClick = { onSave(text); onDismiss() }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun MergeDialog(others: List<Game>, onDismiss: () -> Unit, onMerge: (Long) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val found = remember(query, others) {
        val wanted = TitleNormalizer.searchable(query)
        others.filter { wanted in TitleNormalizer.searchable(it.title) }.sortedBy { it.title.lowercase() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Unir con otro juego") },
        text = {
            Column {
                Text("Elige el juego que se queda. Tendrá las copias, la valoración y las notas de los dos.")
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Buscar") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                )
                LazyColumn(Modifier.heightIn(max = 280.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
                    items(found, key = { it.id }) { game ->
                        Box(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .clickable { onMerge(game.id); onDismiss() },
                            contentAlignment = Alignment.CenterStart,
                        ) { Text(game.title, style = MaterialTheme.typography.bodyLarge) }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
