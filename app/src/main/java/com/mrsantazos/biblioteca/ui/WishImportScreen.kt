package com.mrsantazos.biblioteca.ui

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import com.mrsantazos.biblioteca.stores.InstantGamingClient
import kotlinx.serialization.json.Json

/** La web de Instant Gaming: el usuario entra, ve su lista y la importa. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WishImportScreen(parse: (String) -> List<Wish>, onImport: (List<Wish>) -> Unit, onBack: () -> Unit) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<Wish>?>(null) }
    BackHandler(canGoBack) { webView?.goBack() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Instant Gaming") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
                actions = {
                    TextButton(onClick = { webView?.loadUrl(InstantGamingClient.WISHLIST_URL) }) { Text("Ir a mi lista") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).imePadding().fillMaxSize()) {
            Text(
                "Inicia sesión y abre tu lista de deseos. Cuando la veas, pulsa «Importar».",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            WishWebView(Modifier.weight(1f).fillMaxWidth(), { canGoBack = it }) { webView = it }
            Button(
                onClick = {
                    webView?.evaluateJavascript(InstantGamingClient.READ_SCRIPT) { quoted ->
                        found = runCatching { parse(Json.decodeFromString<String>(quoted)) }.getOrDefault(emptyList())
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            ) { Text("Importar") }
        }
    }
    found?.let { wishes -> ImportDialog(wishes, onImport) { found = null } }
}

/** Enseña lo que se ha leído para poder quitar lo que sobre: la página puede llevar también recomendaciones. */
@Composable
internal fun ImportDialog(wishes: List<Wish>, onImport: (List<Wish>) -> Unit, onDismiss: () -> Unit) {
    var skipped by remember(wishes) { mutableStateOf(emptySet<Wish>()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (wishes.isEmpty()) "No se ha encontrado ningún juego" else "¿Qué juegos importo?") },
        text = {
            if (wishes.isEmpty()) {
                Text("Comprueba que has iniciado sesión y que en la página se ve tu lista de deseos.")
            } else {
                Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                    Text("Sustituyen a los que importaste antes. Desmarca los que no sean de tu lista.")
                    wishes.forEach { wish ->
                        val checked = wish !in skipped
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp)
                                .toggleable(checked) { skipped = if (it) skipped - wish else skipped + wish },
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked, onCheckedChange = null)
                            Text(listOfNotNull(wish.title, wish.price?.let(::formatPrice)).joinToString(" · "))
                        }
                    }
                }
            }
        },
        confirmButton = {
            val chosen = wishes - skipped
            if (chosen.isNotEmpty()) TextButton(onClick = { onImport(chosen) }) { Text("Importar ${chosen.size}") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (wishes.isEmpty()) "Cerrar" else "Cancelar") } },
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WishWebView(modifier: Modifier, onHistory: (Boolean) -> Unit, onReady: (WebView) -> Unit) = AndroidView(
    modifier = modifier,
    factory = { context ->
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                    request.url.scheme != "https" && request.url.scheme != "http"

                override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) =
                    onHistory(view.canGoBack())
            }
            loadUrl(InstantGamingClient.WISHLIST_URL)
            onReady(this)
        }
    },
    onRelease = {
        CookieManager.getInstance().flush()
        it.destroy()
    },
)
