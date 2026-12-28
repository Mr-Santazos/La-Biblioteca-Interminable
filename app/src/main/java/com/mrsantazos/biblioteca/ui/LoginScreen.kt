package com.mrsantazos.biblioteca.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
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
import com.mrsantazos.biblioteca.stores.SessionCookies
import com.mrsantazos.biblioteca.stores.WebLogin
import kotlinx.serialization.json.Json

data class LoginState(val working: Boolean = false, val error: String? = null)

/**
 * Inicio de sesión en la web oficial de la tienda. La contraseña nunca pasa por la aplicación: solo se
 * recoge la sesión que la tienda entrega al terminar.
 *
 * @param webLogin nulo si la tienda solo admite una clave.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    store: Store,
    webLogin: WebLogin?,
    cookies: SessionCookies,
    state: LoginState,
    onCode: (String) -> Unit,
    onSteamKey: (steamId: String, key: String) -> Unit,
    onBack: () -> Unit,
) {
    val hasAlternative = webLogin != null && (store == Store.STEAM || store in pasteable)
    var manual by rememberSaveable { mutableStateOf(webLogin == null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Enlazar ${store.label}") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
                actions = {
                    if (hasAlternative) {
                        TextButton(onClick = { manual = !manual }) { Text(if (manual) "Usar la web" else "Otra forma") }
                    }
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
                webLogin == null -> ItchKeyForm(onCode)
                manual && store == Store.STEAM -> SteamKeyForm(onSteamKey)
                manual -> PasteCodeForm(store, webLogin.url, onCode)
                else -> LoginWebView(webLogin, cookies, onCode)
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun LoginWebView(login: WebLogin, cookies: SessionCookies, onCode: (String) -> Unit) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    BackHandler(canGoBack) { webView?.goBack() }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                // Sin esto la altura depende del contenido, y las páginas que ocupan «toda la pantalla» miden cero.
                layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                webViewClient = LoginWebClient(login, cookies, onCode) { canGoBack = it }
                loadUrl(login.url)
                webView = this
            }
        },
        onRelease = {
            CookieManager.getInstance().flush()
            it.destroy()
        },
    )
}

/** Vigila la navegación hasta que la tienda da la sesión por iniciada, y avisa una sola vez. */
private class LoginWebClient(
    private val login: WebLogin,
    private val cookies: SessionCookies,
    private val onCode: (String) -> Unit,
    private val onHistory: (canGoBack: Boolean) -> Unit,
) : WebViewClient() {
    private var done = false

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        // Enlaces a aplicaciones (steam://, intent://): se ignoran y se sigue en la web.
        return request.url.scheme != "https" && request.url.scheme != "http"
    }

    // Las tiendas que devuelven el código en la dirección pueden acabar en una página que no carga.
    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        if (url.contains("code=")) check(view, url)
    }

    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) =
        onHistory(view.canGoBack())

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val blank = login.blankPage ?: return null
        if (!request.isForMainFrame || !request.url.toString().startsWith(blank)) return null
        return WebResourceResponse("text/html", "utf-8", "<!DOCTYPE html><html></html>".byteInputStream())
    }

    override fun onPageFinished(view: WebView, url: String) {
        if (login.settleMillis == 0L) {
            check(view, url)
        } else if (!done && login.isDone(url, cookies)) {
            view.postDelayed({ view.url?.let { check(view, it) } }, login.settleMillis)
        }
    }

    private fun check(view: WebView, url: String) {
        if (done || !login.isDone(url, cookies)) return
        val script = login.script ?: return finish(url)
        view.evaluateJavascript(script) { quoted ->
            runCatching { Json.decodeFromString<String>(quoted) }.getOrNull()
                ?.takeIf { it.trimStart().startsWith("{") || it.trimStart().startsWith("[") }
                ?.let(::finish)
        }
    }

    private fun finish(code: String) {
        if (done) return
        done = true
        onCode(code)
    }
}

/** Tiendas en las que se puede copiar el resultado desde otro navegador. */
private val pasteable = setOf(Store.EPIC, Store.GOG, Store.AMAZON, Store.XBOX)

@Composable
private fun PasteCodeForm(store: Store, url: String, onCode: (String) -> Unit) {
    val browser = LocalUriHandler.current
    var text by rememberSaveable { mutableStateOf("") }
    Form {
        Text("Útil si entras con Google, que no permite iniciar sesión dentro de otras aplicaciones.")
        OutlinedButton(onClick = { browser.openUri(url) }, modifier = Modifier.fillMaxWidth()) {
            Text("1. Abrir ${store.label} en el navegador")
        }
        Text(
            if (store == Store.EPIC) {
                "2. Inicia sesión. Verás un texto con «authorizationCode»: cópialo entero y pégalo aquí."
            } else {
                "2. Inicia sesión. Cuando termine, copia la dirección completa de la página y pégala aquí."
            },
        )
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(if (store == Store.EPIC) "Texto o código" else "Dirección") },
            maxLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(enabled = text.isNotBlank(), onClick = { onCode(text) }, modifier = Modifier.fillMaxWidth()) {
            Text("Enlazar")
        }
    }
}

@Composable
private fun ItchKeyForm(onKey: (String) -> Unit) {
    val browser = LocalUriHandler.current
    var key by rememberSaveable { mutableStateOf("") }
    Form {
        Text("itch.io se enlaza con una clave que creas en tu cuenta. Pulsa «Generate new API key» y cópiala.")
        OutlinedButton(
            onClick = { browser.openUri("https://itch.io/user/settings/api-keys") },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Crear la clave en itch.io") }
        OutlinedTextField(
            value = key,
            onValueChange = { key = it },
            label = { Text("Clave") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(enabled = key.isNotBlank(), onClick = { onKey(key) }, modifier = Modifier.fillMaxWidth()) {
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
