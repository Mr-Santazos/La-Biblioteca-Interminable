package com.mrsantazos.biblioteca

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.mrsantazos.biblioteca.info.CoverFiles
import com.mrsantazos.biblioteca.stores.StoreException
import com.mrsantazos.biblioteca.ui.googleCoversUrl
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CoverFilesTest {
    @get:Rule val server = FakeServer()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val files = CoverFiles(context, OkHttpClient()) { "Navegador" }

    private fun png(width: Int, height: Int) = ByteArrayOutputStream().also {
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
    }.toByteArray()

    private fun size(url: String): Pair<Int, Int> {
        val bitmap = BitmapFactory.decodeFile(Uri.parse(url).path)
        return bitmap.width to bitmap.height
    }

    @Test fun `copia y reduce una foto del movil`() = runBlocking {
        val photo = File(context.cacheDir, "foto.png").apply { writeBytes(png(1800, 1800)) }
        val saved = files.fromDevice(Uri.fromFile(photo))
        photo.delete()
        assertEquals(900 to 900, size(saved))
    }

    @Test fun `copia imagenes de una web y las incluidas en la pagina`() = runBlocking {
        val image = png(200, 300)
        server.on("/a.png") { MockResponse.Builder().body(Buffer().write(image)).build() }
        assertEquals(200 to 300, size(files.fromWeb("${server.url}/a.png")))
        assertEquals("Navegador", server.last("/a.png").headers["User-Agent"])
        val data = "data:image/png;base64," + Base64.getEncoder().encodeToString(image)
        assertEquals(200 to 300, size(files.fromWeb(data)))
    }

    @Test fun `avisa si no es una imagen`() {
        server.on("/no", "<html></html>")
        listOf("${server.url}/no", "${server.url}/404", "data:image/png;base64,%%%", "blob:x").forEach {
            assertThrows(StoreException::class.java) { runBlocking { files.fromWeb(it) } }
        }
        val gone = Uri.fromFile(File("/no/existe.png"))
        assertThrows(StoreException::class.java) { runBlocking { files.fromDevice(gone) } }
    }

    @Test fun `Google busca solo imagenes verticales`() {
        val url = googleCoversUrl("Ratchet & Clank").toHttpUrl()
        assertEquals("Ratchet & Clank carátula juego", url.queryParameter("q"))
        assertTrue(url.queryParameter("tbs") == "iar:t" && url.queryParameter("imgar") == "t")
    }
}
