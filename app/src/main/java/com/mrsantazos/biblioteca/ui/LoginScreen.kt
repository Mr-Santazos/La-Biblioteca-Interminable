package com.mrsantazos.biblioteca.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.stores.EpicClient
import com.mrsantazos.biblioteca.stores.GogClient
import com.mrsantazos.biblioteca.stores.SteamClient
import kotlinx.serialization.json.Json

data class LoginState(val working: Boolean = false, val error: String? = null)

/**
 * Inicio de sesión en la web oficial de la tienda. La contraseña nunca pasa por la aplicación: solo se
 * recoge el código que la tienda entrega al terminar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    store: Store,
    state: LoginState,
    onCode: (String) -> Unit,
    onSteamKey: (steamId: String, key: String) -> Unit,
    onBack: () -> Unit,
) {
    var manual by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Enlazar ${store.label}") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
                actions = {
                    TextButton(onClick = { manual = !manual }) { Text(if (manual) "Usar la web" else "Otra forma") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).imePadding().fillMaxSize()) {
            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
            }
            when {
                state.working -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                manual && store == Store.STEAM -> SteamKeyForm(onSteamKey)
                manual -> PasteCodeForm(store, onCode)
                else -> LoginWebView(store, onCode)
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun LoginWebView(store: Store, onCode: (String) -> Unit) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    BackHandler(canGoBack) { webView?.goBack() }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                webViewClient = LoginWebClient(store, onCode) { canGoBack = it }
                loadUrl(loginUrl(store))
                webView = this
            }
        },
        onRelease = {
            CookieManager.getInstance().flush()
            it.destroy()
        },
    )
}

private fun loginUrl(store: Store) = when (store) {
    Store.STEAM -> SteamClient.LOGIN_URL
    Store.EPIC -> EpicClient.LOGIN_URL
    Store.GOG -> GogClient.LOGIN_URL
    else -> error("${store.label} no se puede enlazar")
}

/** Vigila la navegación hasta que la tienda entrega el código, y lo entrega una sola vez. */
private class LoginWebClient(
    private val store: Store,
    private val onCode: (String) -> Unit,
    private val onHistory: (canGoBack: Boolean) -> Unit,
) : WebViewClient() {
    private var done = false
    private var askedForToken = false

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url.toString()
        if (captureGog(url)) return true
        // Enlaces a aplicaciones (steam://, intent://): se ignoran y se sigue en la web.
        return request.url.scheme != "https" && request.url.scheme != "http"
    }

    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        captureGog(url)
    }

    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) =
        onHistory(view.canGoBack())

    override fun onPageFinished(view: WebView, url: String) {
        if (done) return
        val uri = Uri.parse(url)
        when (store) {
            Store.EPIC -> if (uri.host == "www.epicgames.com" && uri.path == EpicClient.CODE_PATH) {
                readBody(view) { body -> if (EpicClient.codeFrom(body) != null) finish(body) }
            }
            Store.STEAM -> when {
                url.startsWith(SteamClient.TOKEN_URL) -> readBody(view) { body ->
                    if (SteamClient.tokenFrom(body) != null) finish(body) else view.loadUrl(SteamClient.LOGIN_URL)
                }
                uri.host == "store.steampowered.com" && !askedForToken && hasSteamSession() -> {
                    askedForToken = true
                    view.loadUrl(SteamClient.TOKEN_URL)
                }
            }
            else -> Unit
        }
    }

    private fun captureGog(url: String): Boolean {
        if (store != Store.GOG || !GogClient.isRedirect(url) || GogClient.codeFrom(url) == null) return false
        finish(url)
        return true
    }

    private fun hasSteamSession() =
        CookieManager.getInstance().getCookie("https://store.steampowered.com")?.contains("steamLoginSecure=") == true

    private fun readBody(view: WebView, onText: (String) -> Unit) =
        view.evaluateJavascript("document.body.innerText") { quoted ->
            runCatching { Json.decodeFromString<String>(quoted) }.onSuccess(onText)
        }

    private fun finish(code: String) {
        if (done) return
        done = true
        onCode(code)
    }
}

@Composable
private fun PasteCodeForm(store: Store, onCode: (String) -> Unit) {
    val browser = LocalUriHandler.current
    var text by rememberSaveable { mutableStateOf("") }
    Form {
        Text("Útil si entras con Google, que no permite iniciar sesión dentro de otras aplicaciones.")
        OutlinedButton(onClick = { browser.openUri(loginUrl(store)) }, modifier = Modifier.fillMaxWidth()) {
            Text("1. Abrir ${store.label} en el navegador")
        }
        Text(
            if (store == Store.GOG) {
                "2. Inicia sesión. Cuando la página se quede en blanco, copia su dirección completa y pégala aquí."
            } else {
                "2. Inicia sesión. Verás un texto con «authorizationCode»: cópialo entero y pégalo aquí."
            },
        )
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(if (store == Store.GOG) "Dirección o código" else "Texto o código") },
            maxLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(enabled = text.isNotBlank(), onClick = { onCode(text) }, modifier = Modifier.fillMaxWidth()) {
            Text("Enlazar")
        }
    }
}

@Composable
private fun SteamKeyForm(onSteamKey: (String, String) -> Unit) {
    val browser = LocalUriHandler.current
    var steamId by rememberSaveable { mutableStateOf("") }
    var key by rememberSaveable { mutableStateOf("") }
    Form {
        Text("Con tu clave de la Web API no tendrás que renovar la sesión de Steam.")
        OutlinedButton(
            onClick = { browser.openUri("https://steamcommunity.com/dev/apikey") },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Conseguir la clave en Steam") }
        OutlinedTextField(
            value = key,
            onValueChange = { key = it },
            label = { Text("Clave de la Web API") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = steamId,
            onValueChange = { steamId = it },
            label = { Text("SteamID") },
            supportingText = { Text("17 cifras. Aparece en Steam, en «Detalles de la cuenta»") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            enabled = key.isNotBlank() && steamId.isNotBlank(),
            onClick = { onSteamKey(steamId, key) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Enlazar") }
    }
}

@Composable
private fun Form(content: @Composable () -> Unit) = Column(
    Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
) { content() }
