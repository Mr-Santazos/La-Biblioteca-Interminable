package com.mrsantazos.biblioteca.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mrsantazos.biblioteca.scan.ScanSession
import com.mrsantazos.biblioteca.scan.ScanStatus
import com.mrsantazos.biblioteca.scan.ScannedGame
import com.mrsantazos.biblioteca.scan.TextLine
import com.mrsantazos.biblioteca.scan.TitlePick
import com.mrsantazos.biblioteca.scan.consoles
import com.mrsantazos.biblioteca.scan.ownedKey

private typealias Camera = @Composable (photo: Int, onBarcode: (String) -> Unit, onCover: (List<TextLine>?) -> Unit, modifier: Modifier) -> Unit

/** Escanear un juego físico tras otro y revisarlos antes de guardarlos. */
@Composable
fun ScanScreen(
    session: ScanSession,
    /** En qué bibliotecas está cada juego que ya se tiene. */
    owned: Map<String, List<String>>,
    onSave: () -> Unit,
    onBack: () -> Unit,
    camera: Camera = { photo, onBarcode, onCover, modifier -> ScanCamera(photo, onBarcode, onCover, modifier) },
) {
    val pick by session.pick.collectAsStateWithLifecycle()
    val games by session.games.collectAsStateWithLifecycle()
    var leaving by rememberSaveable { mutableStateOf(false) }
    pick?.let {
        PickScreen(it, session::choose, session::cancelPick)
        return
    }
    val back = { if (games.isEmpty()) onBack() else leaving = true }
    BackHandler(games.isNotEmpty()) { back() }
    val ready = games.count { it.status == ScanStatus.READY }
    NeonScaffold(
        topBar = { NeonTopBar("Escanear juegos", back) },
        bottomBar = {
            if (games.isNotEmpty()) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.neonEdge(top = true)) {
                    Button(
                        onClick = onSave,
                        enabled = ready > 0,
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                    ) {
                        Text(if (ready == 1) "Guardar 1 juego" else "Guardar $ready juegos")
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Viewfinder(session, games, camera)
            Platforms(session)
            GameList(games, owned, session)
        }
    }
    if (leaving) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text("¿Salir sin guardar?") },
            text = { Text(if (games.size == 1) "Se perderá el juego de la lista." else "Se perderán los ${games.size} juegos de la lista.") },
            confirmButton = { TextButton(onClick = { leaving = false; onBack() }) { Text("Salir") } },
            dismissButton = { TextButton(onClick = { leaving = false }) { Text("Seguir escaneando") } },
        )
    }
}

@Composable
private fun Viewfinder(session: ScanSession, games: List<ScannedGame>, camera: Camera) {
    val target by session.target.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    var photo by remember { mutableIntStateOf(0) }
    var reading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            shape = shape,
            color = Color.Black,
            border = BorderStroke(2.dp, MaterialTheme.colorScheme.secondary),
            modifier = Modifier.fillMaxWidth().height(230.dp),
        ) {
            Box(Modifier.padding(2.dp).clip(shape)) {
                camera(
                    photo,
                    { if (session.onBarcode(it)) haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                    { lines ->
                        reading = false
                        failed = lines == null
                        lines?.let(session::onCover)
                    },
                    Modifier.fillMaxSize(),
                )
                Text(
                    when {
                        reading -> "Leyendo la portada. No muevas el móvil."
                        failed -> "No se ha podido hacer la foto. Prueba otra vez."
                        target != null -> {
                            val code = games.find { it.key == target }?.code
                            "Enfoca la portada del juego" + (code?.let { " con código $it" } ?: "") + " y pulsa «Leer portada»"
                        }
                        else -> "Enfoca el código de barras. Si no tiene, enfoca la portada."
                    },
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.65f)).padding(8.dp),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { reading = true; failed = false; photo++ },
                enabled = !reading,
                modifier = Modifier.weight(1f),
            ) { Text("Leer portada") }
            if (target == null) {
                OutlinedButton(onClick = { session.edit(null) }, modifier = Modifier.weight(1f)) { Text("Escribir título") }
            } else {
                OutlinedButton(onClick = { session.aimAt(null) }, modifier = Modifier.weight(1f)) { Text("Cancelar") }
            }
        }
    }
}

/** La consola de los siguientes. Se elige una vez y vale para todos los que se escaneen después. */
@Composable
private fun Platforms(session: ScanSession) {
    val platform by session.platform.collectAsStateWithLifecycle()
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(selected = platform.isEmpty(), onClick = { session.setPlatform("") }, label = { Text("Detectar consola") })
        consoles.forEach {
            FilterChip(selected = it == platform, onClick = { session.setPlatform(it) }, label = { Text(it) })
        }
    }
}

@Composable
private fun GameList(games: List<ScannedGame>, owned: Map<String, List<String>>, session: ScanSession) {
    if (games.isEmpty()) {
        Text(
            "Escanea un juego tras otro. Aquí podrás revisarlos antes de guardarlos.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp),
        )
        return
    }
    val list = rememberLazyListState()
    // El nuevo entra por arriba, y sin esto quedaría fuera de la vista.
    BackToTopWhenChanged(games.first().key) { list.animateScrollToItem(0) }
    LazyColumn(state = list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(games, key = { it.key }) { game ->
            ScannedRow(
                game,
                owned[ownedKey(game.title)].orEmpty(),
                onEdit = { session.edit(game.key) },
                onRemove = { session.remove(game.key) },
                onRetry = { session.retry(game.key) },
                onPhoto = { session.aimAt(game.key) },
                modifier = Modifier.animateItem(),
            )
        }
    }
}

@Composable
private fun ScannedRow(
    game: ScannedGame,
    owned: List<String>,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
    onRetry: () -> Unit,
    onPhoto: () -> Unit,
    modifier: Modifier,
) = Surface(
    color = MaterialTheme.colorScheme.surfaceContainer,
    shape = RoundedCornerShape(16.dp),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = modifier.fillMaxWidth(),
) {
    Column(Modifier.clickable(onClickLabel = "Corregir", onClick = onEdit).padding(start = 16.dp, top = 4.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when (game.status) {
                    ScanStatus.READY -> game.title
                    ScanStatus.SEARCHING -> "Buscando…"
                    ScanStatus.UNKNOWN -> "Código desconocido"
                    ScanStatus.FAILED -> game.problem
                },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onRemove) { Icon(Icons.Filled.Clear, "Quitar de la lista") }
        }
        val ready = game.status == ScanStatus.READY
        Text(
            listOfNotNull(
                game.platform.ifEmpty { if (ready) "Sin consola" else null },
                game.code.takeIf { !ready },
            ).joinToString(" · ").ifEmpty { "Leído de la portada" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (ready && owned.isNotEmpty()) {
            Text(
                "Ya lo tienes en ${owned.joinToString(", ")}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }
        if (game.status == ScanStatus.SEARCHING) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(end = 16.dp, top = 8.dp, bottom = 4.dp))
        }
        if (game.status == ScanStatus.UNKNOWN || game.status == ScanStatus.FAILED) {
            Row {
                TextButton(onClick = onPhoto) { Text("Leer portada") }
                TextButton(onClick = onEdit) { Text("Escribir") }
                if (game.status == ScanStatus.FAILED) TextButton(onClick = onRetry) { Text("Reintentar") }
            }
        }
    }
}

/** Elegir el título leído en una portada, o corregirlo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PickScreen(pick: TitlePick, onChoose: (title: String, platform: String) -> Unit, onCancel: () -> Unit) {
    var title by rememberSaveable(pick.key, pick.title) { mutableStateOf(pick.title) }
    var platform by rememberSaveable(pick.key, pick.platform) { mutableStateOf(pick.platform) }
    BackHandler(onBack = onCancel)
    NeonScaffold(topBar = { NeonTopBar("¿Qué juego es?", onCancel) }) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (pick.searching) {
                Text("Buscando juegos parecidos…")
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (pick.message.isNotEmpty()) Text(pick.message, color = MaterialTheme.colorScheme.onSurfaceVariant)
            pick.options.forEach { option ->
                Surface(
                    onClick = { onChoose(option, platform) },
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(option, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp)) }
            }
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(if (pick.options.isEmpty()) "Título" else "O escribe el título") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { onChoose(title, platform) }, enabled = title.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text("Usar este título")
            }
            Text("Consola", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                consoles.forEach {
                    FilterChip(selected = it == platform, onClick = { platform = if (it == platform) "" else it }, label = { Text(it) })
                }
            }
        }
    }
}
