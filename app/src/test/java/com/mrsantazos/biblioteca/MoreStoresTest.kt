package com.mrsantazos.biblioteca

import com.mrsantazos.biblioteca.stores.AmazonClient
import com.mrsantazos.biblioteca.stores.BattleNetClient
import com.mrsantazos.biblioteca.stores.Credentials
import com.mrsantazos.biblioteca.stores.EaClient
import com.mrsantazos.biblioteca.stores.HumbleClient
import com.mrsantazos.biblioteca.stores.ItchClient
import com.mrsantazos.biblioteca.stores.LoginRequiredException
import com.mrsantazos.biblioteca.stores.NintendoClient
import com.mrsantazos.biblioteca.stores.PlayStationClient
import com.mrsantazos.biblioteca.stores.StoreClient
import com.mrsantazos.biblioteca.stores.UbisoftClient
import com.mrsantazos.biblioteca.stores.XboxClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import mockwebserver3.MockResponse
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MoreStoresTest {
    @get:Rule val server = FakeServer()
    private val http = OkHttpClient()

    private suspend fun titles(client: StoreClient, session: Credentials) =
        client.library(client.refresh(session), emptySet()).games.map { it.title }

    @Test fun ubisoft() = runBlocking<Unit> {
        server.on(
            "/v3/profiles/sessions",
            """{"ticket":"t2","sessionId":"s2","userId":"u","rememberMeTicket":"r2","nameOnPlatform":"Dani",
                "expiration":"2099-01-01T00:00:00.0000000Z"}""",
        )
        server.on(
            "/v1/profiles/me/uplay/graphql",
            """{"data":{"viewer":{"ownedGames":{"nodes":[
                {"id":"1","spaceId":"a","name":"Rayman Legends","viewer":{"meta":{"ownedPlatformGroups":[[{"type":"PC"}]]}}},
                {"id":"2","spaceId":"b","name":"Solo en consola","viewer":{"meta":{"ownedPlatformGroups":[[{"type":"PSN"}]]}}}
            ]}}}}""",
        )
        val client = UbisoftClient(http, server.url)
        val fromWeb = """[{"ticket":"t1","userId":"u","sessionId":"s"},{"rememberMeTicket":"r1"},null]"""

        // La sesión de la web se usa tal cual, y se renueva cuando caduca.
        val session = client.login(fromWeb)
        assertEquals(listOf("Ubi_v1 t=t1"), server.requests.map { it.headers["Authorization"] })
        assertEquals(listOf("Rayman Legends"), titles(client, session.copy(expiresAt = 0)))
        assertEquals("rm_v1 t=r1", server.last("/v3/profiles/sessions").headers["Authorization"])
        assertEquals("Ubi_v1 t=t2", server.requests.last().headers["Authorization"])

        // Si Ubisoft no la admite, se pide otra; si tampoco, se dice el motivo.
        val graphql = "/v1/profiles/me/uplay/graphql"
        server.on(graphql) { request ->
            if (request.headers["Authorization"] == "Ubi_v1 t=t2") MockResponse(body = """{"data":{"viewer":{"ownedGames":{"nodes":[]}}}}""")
            else MockResponse(code = 401)
        }
        assertEquals("Dani", client.login(fromWeb).displayName)
        server.on(graphql) { MockResponse(code = 401, body = """{"message":"Ticket is expired"}""") }
        val error = assertThrows(LoginRequiredException::class.java) { runBlocking { client.login(fromWeb) } }
        assertEquals("Ubisoft pide volver a iniciar sesión (401: Ticket is expired)", error.message)
        assertThrows(LoginRequiredException::class.java) { runBlocking { client.login("""[{"keys":"otra"}]""") } }
    }

    @Test fun ea() = runBlocking<Unit> {
        fun back(fragment: String) =
            MockResponse(302, headersOf("Location", "https://www.ea.com/static-pages/auth.html#$fragment"))
        server.on("/connect/auth") { MockResponse(302, headersOf("Location", "/connect/auth2")) }
        server.on("/connect/auth2") { back("access_token=a%3D&token_type=Bearer&expires_in=14400") }
        server.on("/graphql") { request ->
            MockResponse(
                body = if ("ownedGameProducts" in request.url.queryParameter("query")!!) {
                    """{"data":{"me":{"ownedGameProducts":{"items":[
                        {"originOfferId":"o1","product":{"name":"Dead Space","gameSlug":"dead-space","baseItem":{"gameType":"BASE_GAME"}}},
                        {"originOfferId":"o2","product":{"name":"Traje","gameSlug":"traje","baseItem":{"gameType":"EXPANSION"}}},
                        {"originOfferId":"o3","product":null},
                        {"originOfferId":"o4","product":{"name":"Prueba","gameSlug":"p","trialDetails":{"trialType":"PLAY_FIRST_TRIAL"}}}]}}}}"""
                } else {
                    """{"data":{"me":{"player":{"pd":"7","displayName":"Dani"}}}}"""
                },
            )
        }
        val client = EaClient(http, server.url, "${server.url}/graphql")
        val login = client.webLogin()
        assertFalse(login.isDone(login.url, NoCookies))
        assertTrue(login.isDone("https://www.ea.com/es", NoCookies))
        val session = client.login("")
        assertEquals("Dani", session.displayName)
        assertEquals("7", session.accountId)
        assertEquals("Bearer a=", server.last("/graphql").headers["Authorization"])
        assertEquals(listOf("Dead Space"), titles(client, session))

        server.on("/connect/auth") { back("error=login_required") }
        assertThrows(LoginRequiredException::class.java) { runBlocking { client.login("") } }
    }

    @Test fun amazon() = runBlocking<Unit> {
        server.on(
            "/auth/register",
            """{"response":{"success":{"tokens":{"bearer":{"access_token":"a","refresh_token":"r","expires_in":"3600"}},
                "extensions":{"customer_info":{"given_name":"Dani","user_id":"u"}}}}}""",
        )
        server.on("/auth/token", """{"access_token":"a2","expires_in":3600}""")
        server.on("/entitlements") { request ->
            val first = "\"nextToken\":null" in request.body!!.utf8()
            val id = if (first) 1 else 2
            MockResponse(
                body = """{"entitlements":[{"product":{"id":"$id","title":"Juego $id","productLine":"Sonic:Game"}},
                    {"product":{"id":"x","title":"Viejo","productLine":"Twitch:FuelEntitlement"}}]
                    ${if (first) ""","nextToken":"n"""" else ""}}""",
            )
        }
        val client = AmazonClient(http, server.url, "${server.url}/entitlements")
        val login = client.webLogin()
        val back = "https://www.amazon.com/?openid.oa2.authorization_code=ABC"
        assertTrue(login.isDone(back, NoCookies))
        val session = client.login(back)
        assertEquals("Dani", session.displayName)
        assertEquals(listOf("Juego 1", "Juego 2"), titles(client, session))
        assertEquals("a2", client.refresh(session.copy(expiresAt = 0)).accessToken)
    }

    @Test fun battlenet() = runBlocking<Unit> {
        server.on("/oauth2/authorization/account-settings", "<html></html>")
        server.on(
            "/api/games-and-subs",
            """{"gameAccounts":[{"titleId":1,"localizedGameName":"Diablo IV","gameAccountStatus":"Good"},
                {"titleId":2,"localizedGameName":"World of Warcraft","gameAccountStatus":"Trial"}]}""",
        )
        server.on("/api/classic-games", """{"classicGames":[{"localizedGameName":"Diablo II"}]}""")
        val client = BattleNetClient(http, server.url)
        val login = client.webLogin()
        assertFalse(login.isDone(login.url, NoCookies))
        assertTrue(login.isDone("https://account.battle.net/overview", NoCookies))
        assertEquals(listOf("Diablo IV", "Diablo II"), titles(client, client.login("")))
        server.on("/api/games-and-subs") { MockResponse(code = 401) }
        assertThrows(LoginRequiredException::class.java) { runBlocking { client.login("") } }
    }

    @Test fun xbox() = runBlocking<Unit> {
        server.on("/oauth20_token.srf", """{"access_token":"live","refresh_token":"r","expires_in":3600}""")
        server.on("/user/authenticate", """{"Token":"user"}""")
        server.on("/xsts/authorize", """{"Token":"xsts","DisplayClaims":{"xui":[{"uhs":"h","xid":"99","gtg":"Dani"}]}}""")
        server.on(
            "/users/xuid(99)/titles/titlehistory/decoration/detail",
            """{"titles":[{"titleId":"1","name":"Halo Infinite","type":"Game","displayImage":"http://img/h.png"},
                {"titleId":"2","name":"Netflix","type":"Application"}]}""",
        )
        server.on("/batch", """{"statlistscollection":[{"stats":[{"titleid":"1","value":"90"}]}]}""")
        val client = XboxClient(http, server.url, server.url, server.url, server.url, server.url)
        val session = client.login("https://login.live.com/oauth20_desktop.srf?code=M.123")
        assertEquals("Dani", session.displayName)
        val game = client.library(session, emptySet()).games.single()
        assertEquals("Halo Infinite", game.title)
        assertEquals(90, game.playtimeMinutes)
        assertEquals("https://img/h.png", game.coverUrl)
        assertEquals("XBL3.0 x=h;xsts", server.requests.last().headers["Authorization"])
    }

    @Test fun playstation() = runBlocking<Unit> {
        server.on("/authorize") {
            MockResponse(302, headersOf("Location", "com.scee.psxandroid.scecompcall://redirect/?code=v3.ABC&cid=1"))
        }
        server.on("/token", """{"access_token":"a","refresh_token":"r","expires_in":3600}""")
        server.on(
            "/op",
            """{"data":{"purchasedTitlesRetrieve":{"games":[
                {"titleId":"CUSA1","name":"Bloodborne","image":{"url":"https://img/b.png"}}]}}}""",
        )
        server.on("/gamelist/v2/users/me/titles", """{"titles":[{"titleId":"CUSA1","playDuration":"PT2H30M5S"}],"nextOffset":null}""")
        val client = PlayStationClient(http, server.url, "${server.url}/signin", "${server.url}/op", server.url)
        val login = client.webLogin()
        assertFalse(login.isDone(login.url, NoCookies))
        assertTrue(login.isDone("https://www.playstation.com/es-es/", NoCookies))
        val session = client.login("")
        val game = client.library(session, emptySet()).games.single()
        assertEquals("Bloodborne", game.title)
        assertEquals(150, game.playtimeMinutes)
        assertTrue("code=v3.ABC" in server.last("/token").body!!.utf8())

        // Sony puede rechazar los datos de la aplicación para móvil: se pierde el tiempo, no los juegos.
        server.on("/token") { MockResponse(code = 401) }
        assertEquals(listOf("Bloodborne"), titles(client, session))
        assertTrue(server.requests.none { it.url.encodedPath == "/signin" })

        // Si la sesión de la web ha caducado, se renueva con la cookie principal.
        var renewed = false
        server.on("/signin") { MockResponse(code = 404).also { renewed = true } }
        server.on("/op") {
            MockResponse(
                body = if (renewed) """{"data":{"purchasedTitlesRetrieve":{"games":[]}}}"""
                else """{"data":{"purchasedTitlesRetrieve":null}}""",
            )
        }
        assertEquals(emptyList<String>(), titles(client, session))
        assertTrue(renewed)

        server.on("/op", """{"errors":[{"message":"Access denied"}],"data":{"purchasedTitlesRetrieve":null}}""")
        assertThrows(LoginRequiredException::class.java) { runBlocking { client.login("") } }
    }

    @Test fun nintendo() = runBlocking<Unit> {
        fun attribute(json: String) = json.replace("\"", "&quot;")
        val data = attribute("""{"idToken":"id","savannaClientId":"c","shopGraphQLApiUrl":"${server.url}/graphql"}""")
        server.on(
            "/portal/",
            """<div id="data" data-json="$data"></div><div id="meta" data-json="${attribute("""{"countries":[{"id":3,"code":"ES"}]}""")}"></div>
                <div id="state" data-json="${attribute("""{"user":{"countryId":3},"lang":"es-ES"}""")}"></div>""",
        )
        server.on(
            "/graphql",
            """{"data":{"account":{"vgc":{"vgcViews":{"offsetInfo":{"total":2},"views":[
                {"applicationId":"1","applicationName":"Celeste","hasApplication":true,"icon":{"url":"https://img/c.jpg"}},
                {"applicationId":"2","applicationName":"Pase","hasApplication":false}]}}}}}""",
        )
        val client = NintendoClient(http, "${server.url}/portal/")
        assertEquals(listOf("Celeste"), titles(client, client.login("")))
        assertTrue("\"country\":\"ES\"" in server.last("/graphql").body!!.utf8())

        server.on("/portal/", "<html>Inicia sesión</html>")
        assertThrows(LoginRequiredException::class.java) { runBlocking { client.login("") } }
    }

    @Test fun humble() = runBlocking<Unit> {
        // Next.js reparte los datos en trozos que pueden partir una fila por la mitad.
        fun page(rows: String) = "<html>" + rows.chunked(40).joinToString("") {
            "<script>self.__next_f.push([1,${JsonPrimitive(it)}])</script>"
        } + "</html>"
        server.on("/home/library") { request ->
            val number = request.url.queryParameter("page") ?: "1"
            MockResponse(
                body = page(
                    """
                    1:"${'$'}Sreact.fragment"
                    2:["${'$'}","div",null,{"user":{"logged_in":true},"pagination":{"totalPages":2},"items":[
                    """.trimIndent().trimEnd() +
                        """{"id":"i$number","title":"Lote $number","itemType":"content-entitlement","href":"/home/library/p$number"}]}]""",
                ),
            )
        }
        fun purchase(downloads: String) =
            page("""2:T8,año
1:{3:["${'$'}","div",null,{"userLibraryItem":{"title":"Lote","entitlements":{"downloads":[$downloads]}}}]""")
        server.on(
            "/home/library/p1",
            purchase(
                """{"id":"a","title":"Bastion","downloads":[{"key":"bastion_windows","platform":"windows","downloadStruct":[{"name":"Download"}]}]},
                {"id":"b","title":"Banda sonora","downloads":[{"key":"ost_audio","platform":"audio","downloadStruct":[{"name":"MP3"}]}]}"""
                    .replace("\n", ""),
            ),
        )
        server.on(
            "/home/library/p2",
            purchase("""{"id":"c","title":"Fez","downloads":[{"key":"fez_linux","platform":"linux","downloadStruct":[{"name":"x"}]}]}"""),
        )
        val client = HumbleClient(http, server.url)
        val library = client.library(client.login(""), setOf("antiguo"))
        assertEquals(listOf("Bastion", "Fez"), library.games.map { it.title })
        assertEquals(setOf("bastion", "fez"), library.ownedIds)

        // Si falta una compra por leer, no se dan por perdidos los juegos que ya se conocían.
        server.on("/home/library/p2") { MockResponse(code = 404) }
        assertEquals(setOf("bastion", "antiguo"), client.library(Credentials("x"), setOf("antiguo")).ownedIds)

        server.on("/home/library", page("""1:{"user":{"logged_in":false}}"""))
        assertThrows(LoginRequiredException::class.java) { runBlocking { client.login("") } }
    }

    @Test fun itch() = runBlocking<Unit> {
        server.on("/profile", """{"user":{"id":5,"username":"dani"}}""")
        server.on("/profile/owned-keys") { request ->
            MockResponse(
                body = if (request.url.queryParameter("page") == "1") {
                    """{"owned_keys":[{"game":{"id":1,"title":"Celeste Classic","classification":"game"}},
                        {"game":{"id":2,"title":"Un libro","classification":"book"}}]}"""
                } else {
                    """{"owned_keys":{}}"""
                },
            )
        }
        val client = ItchClient(http, server.url)
        assertEquals(listOf("Celeste Classic"), titles(client, client.login(" clave ")))
        assertEquals("clave", server.requests.last().headers["Authorization"])
    }

    private object NoCookies : com.mrsantazos.biblioteca.stores.SessionCookies {
        override fun get(url: String): String? = null
        override fun clear(urls: List<String>) = Unit
    }
}
