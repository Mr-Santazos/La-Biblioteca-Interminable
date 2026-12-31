package com.mrsantazos.biblioteca

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mrsantazos.biblioteca.data.BibliotecaDatabase
import com.mrsantazos.biblioteca.data.GameInfo
import com.mrsantazos.biblioteca.data.Language
import com.mrsantazos.biblioteca.data.LibraryRepository
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.data.Wish
import com.mrsantazos.biblioteca.data.TitleNormalizer
import com.mrsantazos.biblioteca.data.WishSource
import com.mrsantazos.biblioteca.ui.WishedGame
import com.mrsantazos.biblioteca.info.Duration
import com.mrsantazos.biblioteca.info.DurationClient
import com.mrsantazos.biblioteca.info.FoundInfo
import com.mrsantazos.biblioteca.info.GameLookup
import com.mrsantazos.biblioteca.info.LanguageClient
import com.mrsantazos.biblioteca.info.SourceHealth
import com.mrsantazos.biblioteca.info.SpanishDetails
import com.mrsantazos.biblioteca.stores.CexClient
import com.mrsantazos.biblioteca.stores.Credentials
import com.mrsantazos.biblioteca.stores.InstantGamingClient
import com.mrsantazos.biblioteca.stores.ManualWishes
import com.mrsantazos.biblioteca.stores.SteamClient
import com.mrsantazos.biblioteca.stores.StoreException
import com.mrsantazos.biblioteca.stores.readPages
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
        val sync = WishlistSync(repository, { null }, { emptyList() }, mapOf(WishSource.INSTANT_GAMING to { all -> all.map { it.copy(price = 400) } }))
        sync.import(WishSource.INSTANT_GAMING, listOf(imported), keep = false)
        sync.refresh()
        assertEquals(setOf(saved, imported.copy(price = 400)), repository.wishes.first().toSet())
        val status = repository.wishStatus.first().associateBy { it.source }
        assertEquals("Enlaza Steam en Cuentas para ver tu lista", status[WishSource.STEAM]?.error)
        assertNull(status[WishSource.INSTANT_GAMING]?.error)
        assertEquals(false, sync.refreshing.value)

        val more = Wish(WishSource.INSTANT_GAMING, "10", "Hades", "https://z")
        sync.import(WishSource.INSTANT_GAMING, listOf(more), keep = true)
        assertEquals(setOf("9", "10"), repository.currentWishes(WishSource.INSTANT_GAMING).map { it.externalId }.toSet())
        sync.import(WishSource.INSTANT_GAMING, listOf(more), keep = false)
        assertEquals(listOf(more), repository.currentWishes(WishSource.INSTANT_GAMING))
    }

    @Test fun `un deseo con el articulo al final se reconoce y conserva su corazon`() = runBlocking {
        val guardian = Wish(WishSource.CEX, "1", "Last Guardian, The", "", platform = "PS4")
        val order = Wish(WishSource.CEX, "2", "Order: 1886, The", "", platform = "PS4")
        val steam = Wish(WishSource.STEAM, "3", "The Order: 1886", "")
        repository.replaceWishes(WishSource.CEX, listOf(guardian, order))
        repository.replaceWishes(WishSource.STEAM, listOf(steam))
        repository.setFavoriteWish(listOf("last guardian the"), true)
        repository.mergeWishes("order 1886 the", "order 1886")
        repository.renameWishKeys({ TitleNormalizer.coreBeforeArticles(it.title) }, { TitleNormalizer.core(it.title) })
        repository.addManual("The Last Guardian™", Store.PHYSICAL, "PS4")
        assertEquals(emptyList<Any>(), repository.wishMerges.first())
        val wished = WishedGame.group(repository.wishes.first(), repository.games.first(), repository.favoriteWishes.first())
            .associateBy { it.title }
        assertEquals(setOf("The Last Guardian", "The Order: 1886"), wished.keys)
        assertEquals(true, wished["The Last Guardian"]!!.favorite)
        assertEquals(listOf("Físico · PS4"), wished["The Last Guardian"]!!.owned?.libraries)
        assertEquals(2, wished["The Order: 1886"]!!.offers.size)
    }

    @Test fun `un deseo sin su articulo se junta y conserva el corazon`() = runBlocking {
        repository.replaceWishes(WishSource.CEX, listOf(Wish(WishSource.CEX, "1", "Space for the Unbound", "", platform = "Switch", price = 2500)))
        repository.replaceWishes(WishSource.STEAM, listOf(Wish(WishSource.STEAM, "2", "A Space for the Unbound", "", price = 975)))
        repository.setFavoriteWish(listOf("a space for the unbound"), true)
        repository.renameWishKeys({ TitleNormalizer.coreWithArticles(it.title) }, { TitleNormalizer.core(it.title) })
        val game = WishedGame.group(repository.wishes.first(), emptyList(), repository.favoriteWishes.first()).single()
        assertEquals("A Space for the Unbound", game.title)
        assertEquals(true, game.favorite)
        assertEquals(listOf(null, null), game.editions)
    }

    @Test fun `un deseo borrado no reaparece y se puede recuperar`() = runBlocking {
        val hades = Wish(WishSource.STEAM, "1", "Hades", "https://x", price = 612)
        val okami = Wish(WishSource.STEAM, "2", "Okami", "https://y")
        suspend fun titles() = repository.wishes.first().map { it.title }.sorted()
        repository.replaceWishes(WishSource.STEAM, listOf(hades, okami))
        repository.setWishesRemoved(listOf(hades), true)
        repository.updateWishes(WishSource.STEAM, listOf(hades, okami)) // Precios que ya se estaban buscando.
        assertEquals(listOf("Okami"), titles())
        repository.replaceWishes(WishSource.STEAM, listOf(hades, okami))
        assertEquals(listOf("Okami"), titles())
        assertEquals(listOf("Hades"), repository.removedWishes.first().map { it.title })
        repository.setWishesRemoved(repository.removedWishes.first(), false)
        assertEquals(listOf("Hades", "Okami"), titles())

        // Importar sin elegirlo tampoco lo trae; elegirlo, sí. Y escribirlo a mano otra vez también.
        repository.setWishesRemoved(listOf(hades), true)
        repository.importWishes(WishSource.STEAM, listOf(okami), keep = false)
        assertEquals(1, repository.removedWishes.first().size)
        repository.importWishes(WishSource.STEAM, listOf(hades), keep = true)
        assertEquals(listOf("Hades", "Okami"), titles())
        repository.addWishes(listOf("Celeste"))
        repository.setWishesRemoved(repository.currentWishes(WishSource.MANUAL), true)
        repository.addWishes(listOf("Celeste"))
        assertEquals(listOf("Celeste", "Hades", "Okami"), titles())
        assertEquals(0, repository.removedWishes.first().size)
    }

    @Test fun `la lista de CeX separa el titulo de la consola`() {
        val wishes = CexClient(http, url).parse(
            """[{"id":"711719","title":"Elden Ring (No DLC)","url":"https://es.webuy.com/product-detail?id=711719",
            "category":"Playstation4 Juegos","cover":"https://es.static.webuy.com/a.jpg","price":24},
            {"id":"SNES1","title":"Super Mario World, Con Caja","url":"","category":"Super Nintendo Juegos","cover":"","price":null},
            {"id":"X","title":"Halo: Reach","url":"","category":"Xbox%20360 Software"},
            {"id":"Y","title":"Assassin's Creed III (3) 2 Discos","url":"","category":"Wii U Juegos"},
            {"id":"Z","title":"Nintendo Wii Oficial Nunchuk","url":"","category":"Wii Accesorios"},{"id":"","title":"Nada"}]""",
        )
        assertEquals(listOf("Elden Ring", "Super Mario World", "Halo: Reach", "Assassin's Creed III", "Nintendo Wii Oficial Nunchuk"), wishes.map { it.title })
        assertEquals(listOf("PS4", "SNES", "Xbox 360", "Wii U", "Wii · accesorio"), wishes.map { it.platform })
        assertEquals(listOf(2400, null, null, null, null), wishes.map { it.price })
        assertEquals("https://es.webuy.com/product-detail?id=SNES1", wishes[1].url)
    }

    @Test fun `la lista de CeX se lee pagina a pagina`() = runBlocking {
        fun page(vararg ids: String) = ids.map { Wish(WishSource.CEX, it, it, "") }
        val pages = listOf(page("1", "2"), page("3", "4"), page("4", "5"))
        var open = 0
        var loading = 0
        val progress = mutableListOf<Int>()
        suspend fun read(next: () -> Boolean) = readPages(
            // Al cambiar de página se ve un momento la anterior y luego nada.
            { if (loading-- > 0) (if (loading == 1) pages[open - 1] else emptyList()) else pages[open] },
            { next().also { if (it) loading = 2 } },
            { progress += it },
        ) {}
        assertEquals(listOf("1", "2", "3", "4", "5"), read { (open < 2).also { if (it) open++ } }.map { it.externalId })
        assertEquals(listOf(2, 4, 5), progress)
        // Si el botón sigue ahí en la última página pero no cambia nada, se acaba igual.
        loading = 0
        assertEquals(listOf("4", "5"), readPages({ pages[2] }, { true }) {}.map { it.externalId })
        assertEquals(emptyList<Wish>(), readPages({ emptyList() }, { true }) {})
    }

    @Test fun `los precios de CeX se piden uno a uno y se para si no deja`() = runBlocking {
        fun box(price: String, out: Int) = ok("""{"response":{"ack":"Success","data":{"boxDetails":[{"sellPrice":$price,"outOfStock":$out}]}}}""")
        answer = { request ->
            when (request.url.encodedPath) {
                "/v3/boxes/A/detail" -> box("18.5", 0)
                "/v3/boxes/B/detail" -> box("30", 1)
                else -> MockResponse(code = 404)
            }
        }
        val wishes = listOf("A", "B", "C").map { Wish(WishSource.CEX, it, it, "", price = 100) }
        assertEquals(listOf(1850, null, 100), CexClient(http, url) {}.refresh(wishes).map { it.price })
        requests.clear()
        answer = { MockResponse(code = 403) }
        assertThrows(StoreException::class.java) { runBlocking { CexClient(http, url) {}.refresh(wishes) } }
        assertEquals(1, requests.size)
    }

    @Test fun `los deseos a mano toman el precio de Steam y se pueden quitar`() = runBlocking {
        var searches = 0
        val manual = ManualWishes(
            { title, _ -> searches++; if (title == "Balatro") FoundInfo(7, coverUrl = "c") else null },
            { ids -> ids.map { Wish(WishSource.STEAM, "$it", "Balatro", "https://store.steampowered.com/app/$it", "https://c", 1399, 1399) } },
        )
        val sync = WishlistSync(repository, { null }, { emptyList() }, mapOf(WishSource.MANUAL to manual::refresh))
        sync.add(listOf("Balatro", "Bloodborne", "BALATRO"))
        val (balatro, bloodborne) = repository.currentWishes(WishSource.MANUAL).sortedBy { it.title }
        assertEquals(1399, balatro.price)
        assertEquals("Balatro", balatro.title)
        assertEquals("", bloodborne.url)
        assertEquals(2, searches)
        sync.add(listOf("Balatro"))
        assertEquals(3, searches) // Solo se vuelve a buscar el que no estaba en Steam.
        repository.setFavoriteWish(listOf("balatro", "otro"), true)
        repository.setFavoriteWish(listOf("okami"), true)
        repository.setFavoriteWish(listOf("nada", "okami"), false)
        assertEquals(listOf("balatro"), repository.favoriteWishes.first())
        repository.mergeWishes("balatro", "otro")
        assertEquals("otro", repository.wishMerges.first().single().into)
        repository.separateWish("balatro")
        assertEquals(0, repository.wishMerges.first().size)
        repository.setWishesRemoved(listOf(bloodborne), true)
        repository.updateWishes(WishSource.MANUAL, listOf(balatro, bloodborne))
        assertEquals(listOf("Balatro"), repository.currentWishes(WishSource.MANUAL).map { it.title })
    }
}
