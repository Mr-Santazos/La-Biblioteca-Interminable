package com.mrsantazos.biblioteca

import com.mrsantazos.biblioteca.data.TitleNormalizer
import com.mrsantazos.biblioteca.info.CoverClient
import com.mrsantazos.biblioteca.info.GameInfoClient
import com.mrsantazos.biblioteca.info.SourceFailedException
import com.mrsantazos.biblioteca.info.SourceHealth
import com.mrsantazos.biblioteca.info.SteamBusyException
import com.mrsantazos.biblioteca.info.getPublic
import com.mrsantazos.biblioteca.info.userAgentFor
import com.mrsantazos.biblioteca.stores.HttpStatusException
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
    private val info get() = GameInfoClient(http, server.url, server.url, { "${server.url}/$it" }, SourceHealth(pause = {}))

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

    private val covers get() = CoverClient(http, server.url, server.url, server.url, server.url, server.url, server.url, SourceHealth(pause = {}))

    @Test fun `la caratula se busca sin la edicion ni la plataforma`() = runBlocking {
        server.on("/v1/catalog") {
            val asked = it.url.queryParameter("query")
            MockResponse(
                body = if (asked == "like:control") {
                    """{"products":[{"title":"Control Room","coverVertical":"https://img/no.jpg"},
                        {"title":"Control","coverVertical":"https://img/c.jpg"}]}"""
                } else {
                    """{"products":[]}"""
                },
            )
        }
        // Steam, Nintendo y Wikipedia contestan 404: no impiden usar GOG.
        assertEquals("https://img/c.jpg", covers.find("Control Ultimate Edition (PS5)"))
        assertEquals("https://img/c.jpg", covers.find("Control for Xbox One"))
        assertNull(covers.find("Alan Wake"))
        server.on("/api/storesearch/") { MockResponse(code = 429) }
        assertThrows(SteamBusyException::class.java) { runBlocking { covers.find("Alan Wake") } }
        assertTrue(covers.options("Alan Wake").isEmpty())
    }

    @Test fun `para elegir caratula se ven las de todas las webs`() = runBlocking {
        server.on("/api/storesearch/", """{"items":[{"type":"app","id":7,"name":"Zelda-like"},{"type":"app","id":8,"name":"Sin"}]}""")
        server.on(
            "/IStoreBrowseService/GetItems/v1/",
            """{"response":{"store_items":[{"appid":7,"assets":{"asset_url_format":"steam/apps/7/${'$'}{FILENAME}",
                "library_capsule":"a.jpg"}},{"appid":8,"assets":{}}]}}""",
        )
        server.on("/es/select", """{"response":{"docs":[{"title":"Zelda","image_url_sq_s":"//img/z.jpg"},{"title":"X"}]}}""")
        server.on("/v7.0/productFamilies/autosuggest", """{"Results":[{"Products":[{"ProductId":"A1"},{"ProductId":"B2"}]}]}""")
        server.on(
            "/v7.0/products",
            """{"Products":[{"LocalizedProperties":[{"ProductTitle":"Zelda-no","Images":[
                {"ImagePurpose":"Logo","Uri":"//img/logo"},{"ImagePurpose":"Poster","Uri":"//img/poster"}]}]},
                {"LocalizedProperties":[{"ProductTitle":"Sin cartel","Images":[]}]}]}""",
        )
        val found = covers.options("Zelda")
        assertEquals(listOf("Steam", "Xbox", "Nintendo"), found.map { it.source })
        assertEquals("A1,B2", server.last("/v7.0/products").url.queryParameter("bigIds"))
        assertEquals("https://img/poster?w=600", found[1].url)
        assertEquals("https://img/z.jpg", found.last().url)
    }

    @Test fun `variantes del titulo`() {
        assertEquals(listOf("hades"), TitleNormalizer.searchVariants("Hades™"))
        assertEquals("fifa 23", TitleNormalizer.searchVariants("FIFA 23 PS4 & PS5").last())
        assertTrue(TitleNormalizer.searchVariants("PC").isNotEmpty())
    }

    @Test fun `una web que rechaza o no contesta no impide usar las demas`() = runBlocking {
        val health = SourceHealth(pause = {})
        val dead = "http://127.0.0.1:1"
        val client = CoverClient(http, server.url, server.url, server.url, dead, dead, server.url, health)
        server.on("/w/api.php") { MockResponse(code = 403) }
        server.on("/v1/catalog", """{"products":[{"title":"Control","coverVertical":"https://img/c.jpg"}]}""")
        assertEquals("https://img/c.jpg", client.find("Control"))
        repeat(4) { assertNull(client.find("Alan Wake")) }
        assertEquals(mapOf("Xbox" to "no se puede conectar", "Nintendo" to "no se puede conectar", "Wikipedia" to "error 403"), health.problems.value)
        assertEquals(1, server.requests.count { it.url.encodedPath == "/w/api.php" }) // No se insiste.
        assertEquals(listOf("GOG"), client.options("Control").map { it.source })

        val offline = CoverClient(http, dead, dead, dead, dead, dead, dead, SourceHealth(pause = {}))
        repeat(5) {
            val error = assertThrows(SourceFailedException::class.java) { runBlocking { offline.find("Control") } }
            assertTrue(error.offline)
        }
    }

    @Test fun `si Wikipedia rechaza la ficha se queda sin ella`() = runBlocking<Unit> {
        server.on("/api/storesearch/", """{"items":[]}""")
        server.on("/en/w/api.php") { MockResponse(code = 403) }
        assertNull(info.find("Bloodborne", null))
        server.on("/api/storesearch/") { MockResponse(code = 500) }
        assertThrows(SourceFailedException::class.java) { runBlocking { info.find("Bloodborne", null) } }
    }

    @Test fun `con Wikipedia se guarda el turno y se espera lo que pida`() = runBlocking {
        var clock = 0L
        val pauses = mutableListOf<Long>()
        val health = SourceHealth({ clock }) { pauses += it; clock += it }
        repeat(3) { health.wikipediaTurn() }
        assertEquals(listOf(10_000L, 10_000L), pauses)

        pauses.clear()
        var asked = 0
        server.on("/w") { MockResponse.Builder().code(429).addHeader("Retry-After", "90").build() }
        val answer = health.ask(SourceHealth.WIKIPEDIA) {
            if (asked++ == 0) http.getPublic("${server.url}/w") {}
            "ya"
        }
        assertEquals("ya", answer)
        assertTrue(90_000L in pauses)

        // Si insiste, se la deja descansar el tiempo que pida.
        repeat(2) {
            assertThrows(SourceFailedException::class.java) {
                runBlocking { health.ask(SourceHealth.WIKIPEDIA) { asked++; throw HttpStatusException(429, "x", retryAfterSeconds = 3_600) } }
            }
        }
        assertEquals(3, asked)
        clock += 3_600_000
        assertEquals("ya", health.ask(SourceHealth.WIKIPEDIA) { "ya" })
    }

    @Test fun `el contacto solo se da a Wikipedia`() {
        assertEquals("GameLibraryAndroid/1.0 (https://x)", userAgentFor("en.wikipedia.org", "https://x"))
        assertEquals("GameLibraryAndroid/1.0 (https://x)", userAgentFor("upload.wikimedia.org", "https://x"))
        assertEquals("GameLibraryAndroid/1.0", userAgentFor("store.steampowered.com", "https://x"))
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
