package com.mrsantazos.biblioteca.ui

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Google Imágenes, solo con las más altas que anchas, como las carátulas. */
internal fun googleCoversUrl(title: String): String =
    "https://www.google.com/search".toHttpUrl().newBuilder()
        .addQueryParameter("q", "$title carátula juego")
        .addQueryParameter("udm", "2")
        .addQueryParameter("imgar", "t")
        .addQueryParameter("tbs", "iar:t")
        .build().toString()

/**
 * Google no ofrece a las aplicaciones una forma de buscar imágenes, así que se abre su web y el usuario
 * elige una manteniéndola pulsada.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoverWebScreen(title: String, working: Boolean, error: String?, onPick: (String) -> Unit, onBack: () -> Unit) {
    var candidate by remember { mutableStateOf<String?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Buscar en Google") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Text(
                error ?: "Toca una imagen para verla grande. Mantenla pulsada para usarla como carátula.",
                color = if (error == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
            ImagesWebView(googleCoversUrl(title)) { candidate = it }
        }
    }
    candidate?.let { image ->
        UseImageDialog(image, onUse = { candidate = null; onPick(image) }, onDismiss = { candidate = null })
    }
}

@Composable
internal fun UseImageDialog(image: String, onUse: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("¿Usar esta imagen?") },
        text = {
            AsyncImage(
                model = image,
                contentDescription = "Imagen elegida",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 360.dp),
            )
        },
        confirmButton = { TextButton(onClick = onUse) { Text("Usar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/**
 * La imagen que hay bajo el dedo, aunque la página tenga otra cosa encima. Recibe la posición como parte
 * del ancho y del alto visibles.
 */
internal fun imageAtScript(x: Float, y: Float) = """
    (function () {
      var v = window.visualViewport;
      var x = v.offsetLeft + $x * v.width, y = v.offsetTop + $y * v.height;
      var image = document.elementsFromPoint(x, y).find(function (e) { return e.tagName === 'IMG' && e.src; });
      return image ? (image.currentSrc || image.src) : null;
    })()
""".trimIndent()

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
private fun ImagesWebView(url: String, onImage: (String) -> Unit) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    BackHandler(canGoBack) { webView?.goBack() }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                        request.url.scheme != "https" && request.url.scheme != "http"

                    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                        canGoBack = view.canGoBack()
                    }
                }
                var x = 0f
                var y = 0f
                setOnTouchListener { view, event ->
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        x = event.x / view.width
                        y = event.y / view.height
                    }
                    false
                }
                setOnLongClickListener {
                    evaluateJavascript(imageAtScript(x, y)) { quoted ->
                        runCatching { Json.decodeFromString<String?>(quoted) }.getOrNull()
                            ?.takeIf { it.startsWith("https:") || it.startsWith("data:image/") }
                            ?.let(onImage)
                    }
                    true
                }
                loadUrl(url)
                webView = this
            }
        },
        onRelease = { it.destroy() },
    )
}
