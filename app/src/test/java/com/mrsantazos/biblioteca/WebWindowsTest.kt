package com.mrsantazos.biblioteca

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import com.mrsantazos.biblioteca.ui.WebWindows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class WebWindowsTest {
    private var canGoBack = false
    private val windows = WebWindows(ApplicationProvider.getApplicationContext<Context>()) { canGoBack = it }

    /** Lo que hace el navegador cuando la página llama a window.open. */
    private fun openPopup(): WebView {
        val transport = windows.main.WebViewTransport()
        val message = Handler(Looper.getMainLooper()).obtainMessage(0, transport)
        assertTrue(shadowOf(windows.main).webChromeClient.onCreateWindow(windows.main, false, true, message))
        return transport.webView!!
    }

    @Test fun `la ventana de Google se abre encima y al cerrarse sigue la pagina`() {
        windows.open("https://tienda")
        val popup = openPopup()
        assertSame(popup, windows.getChildAt(1))
        assertTrue(canGoBack)
        shadowOf(popup).webChromeClient.onCloseWindow(popup)
        assertEquals(1, windows.childCount)
        assertSame(windows.main, windows.getChildAt(0))
        assertEquals("https://tienda", shadowOf(windows.main).lastLoadedUrl)
    }

    @Test fun `atras y abrir la lista cierran la ventana`() {
        openPopup()
        windows.goBack()
        assertEquals(1, windows.childCount)
        openPopup()
        windows.open("https://lista")
        assertEquals(1, windows.childCount)
        assertEquals("https://lista", shadowOf(windows.main).lastLoadedUrl)
    }
}
