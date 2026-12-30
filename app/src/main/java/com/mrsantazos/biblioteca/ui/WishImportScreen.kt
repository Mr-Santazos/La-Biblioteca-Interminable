package com.mrsantazos.biblioteca.ui

import android.webkit.CookieManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mrsantazos.biblioteca.data.Wish
import kotlinx.serialization.json.Json

/**
 * Cómo se lee la lista de deseos en la web de una tienda.
 *
 * @property listUrl la página de la lista, si se conoce.
 */
class WishWeb(
    val startUrl: String,
    val listUrl: String?,
    val help: String,
    val script: String,
    val parse: (String) -> List<Wish>,
)

/** La web de una tienda: el usuario entra, ve su lista y la importa. */
@Composable
fun WishImportScreen(
    title: String,
    web: WishWeb,
    previous: Int,
    onImport: (wishes: List<Wish>, keep: Boolean) -> Unit,
    onBack: () -> Unit,
) {
    var windows by remember { mutableStateOf<WebWindows?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<Wish>?>(null) }
    BackHandler(canGoBack) { windows?.goBack() }
    NeonScaffold(
        topBar = {
            NeonTopBar(title, onBack) {
                web.listUrl?.let { url -> TextButton(onClick = { windows?.open(url) }) { Text("Ir a mi lista") } }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).imePadding().fillMaxSize()) {
            Text(
                web.help,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            WishWebView(web.startUrl, Modifier.weight(1f).fillMaxWidth(), { canGoBack = it }) { windows = it }
            Button(
                onClick = {
                    windows?.main?.evaluateJavascript(web.script) { quoted ->
                        found = runCatching { web.parse(Json.decodeFromString<String>(quoted)) }.getOrDefault(emptyList())
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            ) { Text("Importar") }
        }
    }
    found?.let { wishes -> ImportDialog(wishes, previous, onImport) { found = null } }
}

/** Enseña lo que se ha leído para poder quitar lo que sobre: la página puede llevar también recomendaciones. */
@Composable
internal fun ImportDialog(
    wishes: List<Wish>,
    previous: Int,
    onImport: (wishes: List<Wish>, keep: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var keep by remember(wishes) { mutableStateOf(false) }
    var skipped by remember(wishes) { mutableStateOf(emptySet<Wish>()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (wishes.isEmpty()) "No se ha encontrado ningún juego" else "¿Qué juegos importo?") },
        text = {
            if (wishes.isEmpty()) {
                Text("Comprueba que has iniciado sesión y que en la página se ve tu lista de deseos.")
            } else {
                Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                    Text("Desmarca los que no sean de tu lista.")
                    if (previous > 0) {
                        CheckRow("Conservar también los $previous que importaste antes", keep) { keep = it }
                        HorizontalDivider()
                    }
                    wishes.forEach { wish ->
                        val checked = wish !in skipped
                        CheckRow(listOfNotNull(wish.title, wish.platform, wish.price?.let(::formatPrice)).joinToString(" · "), checked) {
                            skipped = if (it) skipped - wish else skipped + wish
                        }
                    }
                }
            }
        },
        confirmButton = {
            val chosen = wishes - skipped
            if (chosen.isNotEmpty()) TextButton(onClick = { onImport(chosen, keep) }) { Text("Importar ${chosen.size}") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (wishes.isEmpty()) "Cerrar" else "Cancelar") } },
    )
}

@Composable
private fun CheckRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(checked, onValueChange = onChange).padding(vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Checkbox(checked, onCheckedChange = null)
    Text(text)
}

@Composable
private fun WishWebView(startUrl: String, modifier: Modifier, onHistory: (Boolean) -> Unit, onReady: (WebWindows) -> Unit) = AndroidView(
    modifier = modifier,
    factory = { context ->
        WebWindows(context, onHistory).also {
            it.open(startUrl)
            onReady(it)
        }
    },
    onRelease = {
        CookieManager.getInstance().flush()
        it.destroy()
    },
)
