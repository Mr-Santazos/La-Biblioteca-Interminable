package com.mrsantazos.biblioteca

import com.mrsantazos.biblioteca.info.GameInfoClient
import com.mrsantazos.biblioteca.stores.StoreException
import com.mrsantazos.biblioteca.update.UpdateClient
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class InfoAndUpdateTest {
    @get:Rule val server = FakeServer()
    private val http = OkHttpClient()
    private val info get() = GameInfoClient(http, server.url, server.url) { "${server.url}/$it" }

    @Test fun `ficha completa desde Steam`() = runBlocking {
        server.on("/api/storesearch/", """{"items":[{"id":400,"name":"Portal"},{"id":620,"name":"Portal 2"}]}""")
        server.on(
            "/api/appdetails",
            """{"620":{"success":true,"data":{"name":"Portal 2","short_description":"Ciencia &amp; portales",
                "header_image":"https://img/h.jpg","genres":[{"description":"Acción"},{"description":"Aventura"}],
                "developers":["Valve"],"publishers":["Valve"],"release_date":{"date":"18 ABR 2011"},
                "screenshots":[{"path_full":"https://img/1.jpg"}],"metacritic":{"score":95}}}}""",
        )
        server.on(
            "/IStoreBrowseService/GetItems/v1/",
            """{"response":{"store_items":[{"assets":{"asset_url_format":"steam/apps/620/${'$'}{FILENAME}?t=1",
                "library_capsule":"library_600x900.jpg"}}]}}""",
        )
        val found = info.find("Portal II", null)!!
        assertEquals(620L, found.steamAppId)
        assertEquals(95, found.metacritic)
        assertEquals(
            "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/620/library_600x900.jpg?t=1",
            found.coverUrl,
        )
        assertEquals("Ciencia & portales", found.info!!.description)
        assertEquals("Acción, Aventura", found.info.genres)
    }

    @Test fun `los exclusivos de consola salen de Wikipedia`() = runBlocking {
        server.on("/api/storesearch/", """{"items":[{"id":1,"name":"Otro juego"}]}""")
        server.on(
            "/en/w/api.php",
            """{"query":{"pages":[
                {"index":2,"title":"Bloodborne: The Card Game","extract":"A card game"},
                {"index":1,"title":"Bloodborne","extract":"Bloodborne is a video game","fullurl":"https://en/B",
                 "thumbnail":{"source":"https://img/b.jpg"},"langlinks":[{"lang":"es","title":"Bloodborne"}]}]}}""",
        )
        server.on("/es/w/api.php", """{"query":{"pages":[{"extract":"Bloodborne es un videojuego","fullurl":"https://es/B"}]}}""")
        val found = info.find("Bloodborne™", null)!!
        assertEquals("https://img/b.jpg", found.coverUrl)
        assertEquals("Bloodborne es un videojuego", found.info!!.description)
        assertEquals("https://es/B", found.info.sourceUrl)
        assertNull(info.find("No existe", null))
    }

    private fun release(version: String, digest: String) = """{"tag_name":"v$version","body":"Novedades",
        "assets":[{"name":"app.apk","url":"${server.url}/apk","digest":"sha256:$digest"}]}"""

    @Test fun `ofrece solo versiones posteriores`() = runBlocking {
        val client = UpdateClient(http, "0.2.0", server.url)
        assertNull(client.check()) // Sin versiones publicadas.
        server.on("/releases/latest", release("0.2.0", ""))
        assertNull(client.check())
        server.on("/releases/latest", release("0.10.0", ""))
        assertEquals("0.10.0", client.check()!!.version)
        assertTrue(UpdateClient.isNewer("1.0", "0.9.9"))
        assertFalse(UpdateClient.isNewer("0.2", "0.2.0"))
        assertFalse(UpdateClient.isNewer("raro", "0.2.0"))
    }

    @Test fun `descarta una descarga corrupta`() = runBlocking {
        val good = MessageDigest.getInstance("SHA-256").digest("apk".toByteArray()).joinToString("") { "%02x".format(it) }
        server.on("/releases/latest", release("0.3.0", good))
        server.on("/apk", "apk")
        val client = UpdateClient(http, "0.2.0", server.url)
        val update = client.check()!!
        val file = File.createTempFile("update", ".apk")
        var progress = 0f
        client.download(update, file) { progress = it }
        assertEquals("apk", file.readText())
        assertEquals(1f, progress)
        server.on("/apk") { MockResponse(body = "otra cosa") }
        assertThrows(StoreException::class.java) { runBlocking { client.download(update, file) {} } }
        assertFalse(file.exists())
    }
}
