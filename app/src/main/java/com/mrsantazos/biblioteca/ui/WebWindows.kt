package com.mrsantazos.biblioteca.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Message
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

/**
 * Una web que puede abrir ventanas, como un navegador.
 *
 * «Entrar con Google» abre una, y al terminar avisa a la página que la abrió y se cierra. Sin esto, la ventana
 * sustituye a la página: nadie recibe el aviso y queda en blanco.
 */
@SuppressLint("ViewConstructor")
class WebWindows(context: Context, private val onHistory: (canGoBack: Boolean) -> Unit) : FrameLayout(context) {
    private val popups = mutableListOf<WebView>()
    val main: WebView = newWebView()

    init {
        addView(main)
    }

    fun open(url: String) {
        popups.toList().forEach(::close)
        main.loadUrl(url)
    }

    fun goBack() {
        val popup = popups.lastOrNull()
        when {
            popup == null -> main.goBack()
            popup.canGoBack() -> popup.goBack()
            else -> close(popup)
        }
    }

    fun destroy() {
        popups.toList().forEach(::close)
        main.destroy()
    }

    private fun close(popup: WebView) {
        if (!popups.remove(popup)) return
        removeView(popup)
        // La propia ventana puede estar pidiendo cerrarse: se destruye cuando acabe.
        post { popup.destroy() }
        reportHistory()
    }

    private fun reportHistory() = onHistory(popups.isNotEmpty() || main.canGoBack())

    @SuppressLint("SetJavaScriptEnabled")
    private fun newWebView(): WebView = WebView(context).apply {
        layoutParams = LayoutParams(MATCH_PARENT, MATCH_PARENT)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.setSupportMultipleWindows(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                request.url.scheme != "https" && request.url.scheme != "http"

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) = reportHistory()
        }
        webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                val popup = newWebView()
                popups += popup
                this@WebWindows.addView(popup)
                (resultMsg.obj as WebView.WebViewTransport).webView = popup
                resultMsg.sendToTarget()
                reportHistory()
                return true
            }

            override fun onCloseWindow(window: WebView) = close(window)
        }
    }
}
