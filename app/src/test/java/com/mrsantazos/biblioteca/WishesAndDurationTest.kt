package com.mrsantazos.biblioteca

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mrsantazos.biblioteca.data.BibliotecaDatabase
import com.mrsantazos.biblioteca.data.GameInfo
import com.mrsantazos.biblioteca.data.Language
import com.mrsantazos.biblioteca.data.LibraryRepository
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.data.Wish
import com.mrsantazos.biblioteca.data.WishSource
import com.mrsantazos.biblioteca.info.Duration
import com.mrsantazos.biblioteca.info.DurationClient
import com.mrsantazos.biblioteca.info.FoundInfo
import com.mrsantazos.biblioteca.info.GameLookup
import com.mrsantazos.biblioteca.info.LanguageClient
import com.mrsantazos.biblioteca.info.SourceHealth
import com.mrsantazos.biblioteca.info.SpanishDetails
import com.mrsantazos.biblioteca.stores.Credentials
import com.mrsantazos.biblioteca.stores.InstantGamingClient
import com.mrsantazos.biblioteca.stores.SteamClient
import com.mrsantazos.biblioteca.stores.StoreException
import com.mrsantazos.biblioteca.sync.WishlistSync
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

@RunWith(RobolectricTestRunner::class)
class WishesAndDurationTest {
    private val server = MockWebServer()
    private val http = OkHttpClient()
    private val requests = mutableListOf<RecordedRequest>()
    private var answer: (RecordedRequest) -> MockResponse = { MockResponse(code = 404) }
    private val url get() = server.url("").toString().trimEnd('/')
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext(),
        BibliotecaDatabase::class.java,
    ).build()
    private val repository = LibraryRepository(db)

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                synchronized(requests) { requests += request }
                return answer(request)
            }
        }
        server.start()
    }

    @After fun stop() {
        server.close()
        db.close()
    }

    private fun ok(body: String) = MockResponse(body = body)

    @Test fun `la duracion se busca con permiso y se renueva si caduca`() = runBlocking {
        var tokens = 0
        var expired = false
        answer = { request ->
            when {
                request.url.encodedPath.endsWith("/init") -> ok("""{"token":"t${++tokens}"}""")
                expired && request.headers["x-auth-token"] == "t1" -> MockResponse(code = 403)
                else -> ok(
                    """{"data":[{"game_name":"Hades II","game_alias":"","comp_main":90000},""" +
                        """{"game_name":"Hades","game_alias":"","comp_main":83520,"comp_plus":172800,"comp_100":0}]}""",
                )
            }
        }
        val client = DurationClient(http, SourceHealth(), url)
        assertEquals(Duration(1392, 2880, null), client.find("Hades™"))
        assertEquals("t1", requests.last().headers["x-auth-token"])
        expired = true
        assertEquals(1392, client.find("Hades")?.main)
        assertEquals("t2", requests.last().headers["x-auth-token"])
        assertNull(client.find("Celeste"))
    }

    @Test fun `la lista de deseos de Steam trae los precios de Espana`() = runBlocking {
        answer = { request ->
            when {
                request.url.encodedPath.contains("GetWishlist") ->
                    ok("""{"response":{"items":[{"appid":1,"priority":0},{"appid":2,"priority":1},{"appid":3}]}}""")
                else -> ok(
                    """{"response":{"store_items":[
                    {"appid":1,"name":"Elden Ring","best_purchase_option":{"final_price_in_cents":"3599","original_price_in_cents":"5999","discount_pct":40}},
                    {"appid":2,"name":"Dota 2","is_free":true},
                    {"appid":3,"name":"Silksong","best_purchase_option":{"final_price_in_cents":"1999"}}]}}""",
                )
            }
        }
        val wishes = SteamClient(http, url, url, url).wishlist(Credentials(accountId = "7", apiKey = "k"))
        assertEquals(listOf("Elden Ring", "Dota 2", "Silksong"), wishes.map { it.title })
        assertEquals(listOf(3599, null, 1999), wishes.map { it.price })
        assertEquals(listOf(40, 0, 0), wishes.map { it.discount })
        assertEquals(true, wishes[1].free)
        assertEquals("7", requests.first().url.queryParameter("steamid"))
        assertEquals(true, requests.last().url.queryParameter("input_json")!!.contains("\"country_code\":\"ES\""))
    }

    private val read = """[{"id":"4824","title":"Elden Ring","url":"https://www.instant-gaming.com/es/4824-elden-ring/",
        "cover":"","price":35.5},{"id":"77","title":"Celeste","url":"https://x","cover":"https://img/c.jpg","price":null}]"""

    @Test fun `los precios de Instant Gaming se actualizan por su numero de producto`() = runBlocking {
        answer = { request ->
            if (request.url.queryParameter("query")!!.contains("elden")) {
                ok(
                    """<script>window.searchResults = {"hits":[{"prod_id":1,"name":"Otro {\"}","price_eur":1},""" +
                        """{"prod_id":4824,"name":"Elden Ring","price_eur":32.49,"retail":"59.99","has_stock":true}]};</script>{""",
                )
            } else {
                ok("""<script>window.searchResults = {"hits":[]};</script>""")
            }
        }
        val client = InstantGamingClient(http, url) {}
        val (elden, celeste) = client.refresh(client.parse(read))
        assertEquals(3249, elden.price)
        assertEquals(5999, elden.fullPrice)
        assertNull(celeste.price)
        assertEquals("https://img/c.jpg", celeste.coverUrl)

        answer = { ok("<html>Otra cosa</html>") }
        assertThrows(StoreException::class.java) { runBlocking { client.refresh(client.parse(read)) } }
        Unit
    }

    @Test fun `la informacion de un deseo se recuerda, salvo si falla`() = runBlocking {
        var asked = 0
        val lookup = GameLookup({ _, _ -> asked++; null }, { asked++; if (asked < 3) throw IOException() else Duration(60, null, null) })
        repeat(2) { assertNull(lookup.info("Hades", 1)) }
        assertEquals(1, asked)
        assertNull(lookup.duration("Hades"))
        repeat(2) { assertEquals(60, lookup.duration("Hades")?.main) }
        assertEquals(3, asked)
    }

    @Test fun `los idiomas se piden por tandas y las descripciones se traducen`() = runBlocking {
        answer = {
            ok(
                """{"response":{"store_items":[{"appid":620,"supported_languages":[
                {"elanguage":0,"supported":true,"full_audio":true,"subtitles":true},
                {"elanguage":5,"supported":true,"full_audio":true},{"elanguage":-1,"eadditionallanguage":3,"supported":true}]}]}}""",
            )
        }
        suspend fun add(title: String, appId: Long, description: String): Long {
            val id = repository.addManual(title, Store.PHYSICAL, "PS3")
            repository.setFoundInfo(id, FoundInfo(appId, info = GameInfo(0, description, source = "Steam", sourceUrl = "")))
            return id
        }
        val portal = add("Portal 2", 620, "The sequel to the acclaimed Portal")
        val other = add("Otro", 7, "El juego de la vida")
        val translated = mutableListOf<String>()
        val client = LanguageClient(http, SourceHealth(), url)
        val details = SpanishDetails(repository, client::find, { translated += it; "La secuela" }, {})
        details.refresh()
        val languages = repository.languages.first()
        assertEquals(setOf(Language.SPANISH, Language.ENGLISH), languages[portal]?.audioLanguages)
        assertEquals(setOf(Language.ENGLISH), languages[portal]?.subtitleLanguages)
        assertEquals("", languages[other]?.text)
        assertEquals(listOf("The sequel to the acclaimed Portal"), translated)
        assertEquals("La secuela", repository.info(portal).first()?.descriptionEs)
        details.refresh()
        assertEquals(1, requests.size) // Lo que Steam no sabe no se pide cada vez.
        assertEquals(1, translated.size)
    }

    @Test fun `si una lista falla se conserva lo que habia`() = runBlocking {
        val saved = Wish(WishSource.STEAM, "1", "Hades", "https://x", price = 612)
        repository.replaceWishes(WishSource.STEAM, listOf(saved))
        val imported = Wish(WishSource.INSTANT_GAMING, "9", "Okami", "https://y", price = 500)
        val sync = WishlistSync(repository, { null }, { emptyList() }, { all -> all.map { it.copy(price = 400) } })
        sync.import(listOf(imported))
        sync.refresh()
        assertEquals(setOf(saved, imported.copy(price = 400)), repository.wishes.first().toSet())
        val status = repository.wishStatus.first().associateBy { it.source }
        assertEquals("Enlaza Steam en Cuentas para ver tu lista", status[WishSource.STEAM]?.error)
        assertNull(status[WishSource.INSTANT_GAMING]?.error)
        assertEquals(false, sync.refreshing.value)
    }
}
