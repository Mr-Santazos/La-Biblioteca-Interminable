package com.mrsantazos.biblioteca

import com.mrsantazos.biblioteca.stores.Credentials
import com.mrsantazos.biblioteca.stores.EpicClient
import com.mrsantazos.biblioteca.stores.GogClient
import com.mrsantazos.biblioteca.stores.LoginRequiredException
import com.mrsantazos.biblioteca.stores.MetacriticClient
import com.mrsantazos.biblioteca.stores.SteamClient
import com.mrsantazos.biblioteca.stores.StoreException
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

class StoreClientsTest {
    private val server = MockWebServer()
    private val http = OkHttpClient()
    private val requests = mutableListOf<RecordedRequest>()
    private var answer: (RecordedRequest) -> MockResponse = { MockResponse(code = 404) }
    private val url get() = server.url("").toString().trimEnd('/')

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                synchronized(requests) { requests += request }
                return answer(request)
            }
        }
        server.start()
    }

    @After fun stop() = server.close()

    private fun ok(body: String) = MockResponse(body = body)

    @Test fun `steam entra con el token de su web y lee la biblioteca`() = runBlocking {
        val claims = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"76561190000000000","exp":4102444800}""".toByteArray())
        answer = { request ->
            when (request.url.encodedPath) {
                "/ISteamUser/GetPlayerSummaries/v2/" -> ok("""{"response":{"players":[{"personaname":"Dani"}]}}""")
                "/IPlayerService/GetOwnedGames/v1/" -> ok(
                    """{"response":{"game_count":2,"games":[
                        {"appid":620,"name":"Portal 2","playtime_forever":300,"img_icon_url":"x"},
                        {"appid":1145360,"name":"Hades","playtime_forever":0}]}}""",
                )
                else -> MockResponse(code = 404)
            }
        }
        val steam = SteamClient(http, url)
        val session = steam.login("""{"success":1,"data":{"webapi_token":"h.$claims.s"}}""")
        assertEquals("76561190000000000", session.accountId)
        assertEquals("Dani", session.displayName)

        val library = steam.library(steam.refresh(session), emptySet())
        assertEquals(listOf("Portal 2", "Hades"), library.games.map { it.title })
        assertEquals(300, library.games.first().playtimeMinutes)
        assertEquals("h.$claims.s", requests.last().url.queryParameter("access_token"))
    }

    @Test fun `steam avisa de perfil privado, clave mala y sesion caducada`() {
        val steam = SteamClient(http, url)
        val key = Credentials(accountId = "76561190000000000", apiKey = "k")
        answer = { ok("""{"response":{}}""") }
        assertThrows(StoreException::class.java) { runBlocking { steam.library(key, emptySet()) } }
        answer = { MockResponse(code = 403) }
        assertThrows(LoginRequiredException::class.java) { runBlocking { steam.library(key, emptySet()) } }
        assertThrows(LoginRequiredException::class.java) {
            runBlocking { steam.refresh(Credentials(accountId = "1", accessToken = "t", expiresAt = 1)) }
        }
    }

    @Test fun `epic pagina, descarta lo que no es un juego y no repite consultas`() = runBlocking {
        fun item(id: String, ns: String = "ns") =
            """{"namespace":"$ns","catalogItemId":"$id","appName":"app$id","sandboxType":"PUBLIC"}"""
        answer = { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/library/api/public/items") && request.url.queryParameter("cursor") == null ->
                    ok("""{"responseMetadata":{"nextCursor":"c2"},"records":[${item("known")},${item("game")}]}""")
                path.endsWith("/library/api/public/items") ->
                    ok("""{"responseMetadata":{},"records":[${item("dlc")},${item("gone")},${item("asset", "ue")}]}""")
                else -> when (val id = request.url.queryParameter("id")) {
                    "game" -> ok(
                        """{"game":{"title":"Control","categories":[{"path":"games"}],
                            "keyImages":[{"type":"DieselGameBoxTall","url":"https://img/a b.jpg"}]}}""",
                    )
                    "dlc" -> ok("""{"dlc":{"title":"Expansión","mainGameItem":{"id":"game"}}}""")
                    else -> MockResponse(code = if (id == "gone") 404 else 500)
                }
            }
        }
        val library = EpicClient(http, url, url, url)
            .library(Credentials("1", accessToken = "t"), knownIds = setOf("known"))
        assertEquals("Control", library.games.single().title)
        assertEquals("https://img/a%20b.jpg", library.games.single().coverUrl)
        assertEquals(setOf("known", "game", "dlc", "gone"), library.ownedIds)
        assertEquals("bearer t", requests.first().headers["Authorization"])
    }

    @Test fun `epic acepta el codigo suelto o el texto entero`() = runBlocking {
        val code = "0123456789abcdef0123456789abcdef"
        answer = {
            ok(
                """{"access_token":"a","refresh_token":"r","expires_at":"2030-01-01T00:00:00.000Z",
                    "account_id":"id","displayName":"Dani"}""",
            )
        }
        val epic = EpicClient(http, url, url, url)
        assertEquals("Dani", epic.login("""{"redirectUrl":"x","authorizationCode":"$code","sid":null}""").displayName)
        assertTrue(requests.single().body!!.utf8().contains("code=$code"))
        assertEquals(code, EpicClient.codeFrom(" $code\n"))
        assertNull(EpicClient.codeFrom("""{"authorizationCode":null}"""))
    }

    @Test fun `gog recorre todas las paginas`() = runBlocking {
        answer = { request ->
            when (request.url.encodedPath) {
                "/token" -> ok("""{"access_token":"a","refresh_token":"r","expires_in":3600,"user_id":"7"}""")
                "/userData.json" -> ok("""{"username":"dani"}""")
                else -> {
                    val page = request.url.queryParameter("page")!!
                    ok(
                        """{"totalPages":2,"products":[{"id":$page,"title":"Juego $page",
                            "image":"//images-1.gog.com/abc","isGame":true}]}""",
                    )
                }
            }
        }
        val gog = GogClient(http, url, url)
        val session = gog.login("https://embed.gog.com/on_login_success?origin=client&code=ABCDEFGHIJKLMNOPQRSTUVWX")
        assertEquals("ABCDEFGHIJKLMNOPQRSTUVWX", requests.first().url.queryParameter("code"))
        assertEquals("dani", session.displayName)
        val library = gog.library(session, emptySet())
        assertEquals(listOf("Juego 1", "Juego 2"), library.games.map { it.title })
        assertEquals("https://images-1.gog.com/abc_196.jpg", library.games.first().coverUrl)
    }

    @Test fun `gog pide sesion si contesta con su pagina de acceso`() {
        answer = { ok("<!DOCTYPE html><html></html>") }
        assertThrows(LoginRequiredException::class.java) {
            runBlocking { GogClient(http, url, url).library(Credentials("1", accessToken = "t"), emptySet()) }
        }
    }

    @Test fun `metacritic solo acepta el titulo exacto y soporta fichas sin nota`() = runBlocking {
        answer = { request ->
            when {
                request.url.encodedPath == "/api/storesearch/" ->
                    ok("""{"total":2,"items":[{"id":400,"name":"Portal"},{"id":620,"name":"Portal 2"}]}""")
                request.url.queryParameter("appids") == "620" ->
                    ok("""{"620":{"success":true,"data":{"metacritic":{"score":95,"url":"x"}}}}""")
                else -> ok("""{"1":{"success":true,"data":[]}}""")
            }
        }
        val metacritic = MetacriticClient(http, url)
        assertEquals(MetacriticClient.Result(620, 95), metacritic.lookup("Portal II", null))
        assertEquals(MetacriticClient.Result(null, null), metacritic.lookup("Portal 3", null))
        assertEquals(MetacriticClient.Result(1, null), metacritic.lookup("Lo que sea", 1))
    }
}
