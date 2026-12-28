package com.mrsantazos.biblioteca

import com.mrsantazos.biblioteca.scan.BarcodeClient
import com.mrsantazos.biblioteca.scan.BarcodeLimitException
import com.mrsantazos.biblioteca.scan.BoxTitle
import com.mrsantazos.biblioteca.scan.CoverText
import com.mrsantazos.biblioteca.scan.ScanSession
import com.mrsantazos.biblioteca.scan.ScanStatus
import com.mrsantazos.biblioteca.scan.ScannedGame
import com.mrsantazos.biblioteca.scan.TextLine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ScanTest {
    private val server = MockWebServer()
    private val asked = mutableListOf<String>()
    private val pauses = mutableListOf<Long>()
    private var time = 1_000_000L

    @After fun stop() = server.close()

    private fun client(answer: (RecordedRequest) -> MockResponse): BarcodeClient {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                asked += request.url.encodedPath + (request.url.queryParameter("upc")?.let { "?$it" } ?: "")
                return answer(request)
            }
        }
        server.start()
        val url = server.url("").toString().trimEnd('/')
        return BarcodeClient(OkHttpClient(), url, url, { time }) { pauses += it; time += it }
    }

    private fun isUpc(request: RecordedRequest) = "trial" in request.url.encodedPath

    @Test fun `solo valen los codigos de producto bien leidos`() {
        assertEquals("0711719546658", BarcodeClient.normalize("711719546658"))
        assertEquals("5030948123269", BarcodeClient.normalize("5030948123269"))
        assertNull(BarcodeClient.normalize("5030948123268"))
        assertNull(BarcodeClient.normalize("12345670"))
        assertNull(BarcodeClient.normalize("https://ejemplo"))
    }

    @Test fun `el nombre del producto se queda en el titulo y la consola`() {
        mapOf(
            "God of War Ragnarök - PlayStation 5" to BoxTitle("God of War Ragnarök", "PS5"),
            "Sony PS4 Uncharted 4: A Thief's End (PAL)" to BoxTitle("Uncharted 4: A Thief's End", "PS4"),
            "Juego Nintendo Switch The Legend of Zelda: Tears of the Kingdom" to
                BoxTitle("The Legend of Zelda: Tears of the Kingdom", "Switch"),
            "Nintendo Switch Sports" to BoxTitle("Nintendo Switch Sports", "Switch"),
            "Wii Sports Resort (Wii)" to BoxTitle("Wii Sports Resort", "Wii"),
            "Halo 3 | Xbox 360 | Video Game" to BoxTitle("Halo 3", "Xbox 360"),
            "Forza Horizon 5 Xbox Series X" to BoxTitle("Forza Horizon 5", "Xbox Series"),
            "Okami [PlayStation 2]" to BoxTitle("Okami", "PS2"),
            "Pokémon Platinum - Nintendo DS" to BoxTitle("Pokémon Platinum", "DS"),
            "Mario Kart World - Nintendo Switch 2" to BoxTitle("Mario Kart World", "Switch 2"),
            "For Honor - PS4" to BoxTitle("For Honor", "PS4"),
            "New Super Mario Bros. Wii" to BoxTitle("New Super Mario Bros.", "Wii"),
            "PC Building Simulator" to BoxTitle("PC Building Simulator", "PC"),
            "The Last of Us - Platinum - PS3" to BoxTitle("The Last of Us", "PS3"),
            "Battlefield V" to BoxTitle("Battlefield V", ""),
        ).forEach { (product, expected) -> assertEquals(expected, BoxTitle.parse(product)) }
    }

    @Test fun `la segunda web solo se consulta si la primera no lo conoce`() = runBlocking {
        val client = client { request ->
            when {
                isUpc(request) -> MockResponse(body = """{"code":"OK","items":[{"title":"Halo 3 - Xbox 360"}]}""")
                "5030948123269" in request.url.encodedPath -> MockResponse(body = """{"status":1,"product":{"product_name":"Battlefield V"}}""")
                "0045496593940" in request.url.encodedPath -> MockResponse(body = """{"status":1,"product":{"product_name":"game"}}""")
                else -> MockResponse(code = 404, body = """{"status":0}""")
            }
        }
        assertEquals(BoxTitle("Battlefield V", ""), client.find("5030948123269"))
        assertEquals(1, asked.size)
        assertEquals(BoxTitle("Halo 3", "Xbox 360"), client.find("0711719546658"))
        // Una ficha que solo dice «game» no sirve, y entre dos consultas se espera.
        assertEquals(BoxTitle("Halo 3", "Xbox 360"), client.find("0045496593940"))
        assertEquals(listOf("/prod/trial/lookup?711719546658", "/prod/trial/lookup?045496593940"), asked.filter { "trial" in it })
        assertEquals(listOf(10_000L), pauses)
    }

    @Test fun `al agotar las consultas del dia deja de preguntar`() = runBlocking {
        val client = client { request ->
            if (isUpc(request)) MockResponse(code = 429, headers = headersOf("Retry-After", "7200"), body = """{"code":"EXCEED_LIMIT"}""")
            else MockResponse(code = 404)
        }
        assertThrows(BarcodeLimitException::class.java) { runBlocking { client.find("0711719546658") } }
        assertThrows(BarcodeLimitException::class.java) { runBlocking { client.find("5030948123269") } }
        assertEquals(1, asked.count { "trial" in it })
        time += 7_201_000
        assertThrows(BarcodeLimitException::class.java) { runBlocking { client.find("5030948123269") } }
        assertEquals(2, asked.count { "trial" in it })
    }

    @Test fun `si va demasiado rapido espera y repite`() = runBlocking {
        var first = true
        val client = client { request ->
            when {
                !isUpc(request) -> MockResponse(code = 500)
                first -> MockResponse(code = 429, body = """{"code":"TOO_FAST"}""").also { first = false }
                else -> MockResponse(body = """{"items":[]}""")
            }
        }
        assertNull(client.find("0711719546658"))
        assertEquals(2, asked.count { "trial" in it })
    }

    private val zelda = listOf(
        TextLine("NINTENDO SWITCH", 40, 10), TextLine("THE LEGEND OF", 60, 100), TextLine("ZELDA", 160, 170),
        TextLine("Tears of the Kingdom", 58, 340), TextLine("PEGI 12", 30, 900), TextLine("12", 200, 880),
    )

    @Test fun `el titulo de una portada es lo que tiene la letra mas grande`() {
        assertEquals(listOf("ZELDA", "THE LEGEND OF ZELDA Tears of the Kingdom"), CoverText.queries(zelda))
        assertEquals(emptyList<String>(), CoverText.queries(listOf(TextLine("PEGI 18", 50, 0), TextLine("PS4", 90, 0))))
        val found = listOf("Zelda II", "The Legend of Zelda: Tears of the Kingdom", "Zelda", "Okami", "THE LEGEND OF ZELDA: TEARS OF THE KINGDOM")
        assertEquals(listOf("The Legend of Zelda: Tears of the Kingdom", "Zelda", "Zelda II"), CoverText.rank(found, zelda))
    }

    private val saved = mutableListOf<ScannedGame>()

    private fun session(
        remembered: Map<String, BoxTitle> = emptyMap(),
        search: suspend (String) -> List<String> = { emptyList() },
        find: suspend (String) -> BoxTitle?,
    ) = ScanSession(CoroutineScope(Dispatchers.Unconfined), { remembered[it] }, find, search, { saved += it })

    private fun ScanSession.scan(code: String) = listOf(onBarcode(code), onBarcode(code), onBarcode(code))

    @Test fun `escanear varios seguidos y guardar los que tienen titulo`() = runBlocking {
        val slow = CompletableDeferred<BoxTitle?>()
        val session = session(mapOf("4006381333931" to BoxTitle("Okami", "PS2"))) {
            when (it) {
                "5030948123269" -> BoxTitle("Battlefield V", "PS4")
                "0711719546658" -> slow.await()
                else -> throw IOException("sin conexión")
            }
        }
        // Hacen falta dos lecturas iguales, y después no se repite.
        assertEquals(listOf(false, true, false), session.scan("5030948123269"))
        session.scan("711719546658")
        session.scan("4006381333931")
        session.setPlatform("Xbox")
        session.scan("0045496593940")
        fun states() = session.games.value.map { it.title to it.status }
        assertEquals(
            listOf("" to ScanStatus.FAILED, "Okami" to ScanStatus.READY, "" to ScanStatus.SEARCHING, "Battlefield V" to ScanStatus.READY),
            states(),
        )
        assertEquals("Xbox", session.games.value.first().platform)
        assertEquals(2, session.saveReady())
        assertEquals(listOf("Battlefield V" to "PS4", "Okami" to "PS2"), saved.map { it.title to it.platform })
        slow.complete(null)
        assertEquals(listOf(ScanStatus.FAILED, ScanStatus.UNKNOWN), session.games.value.map { it.status })
    }

    @Test fun `la portada pone titulo a un codigo desconocido`() = runBlocking {
        val session = session(search = { listOf("The Legend of Zelda: Tears of the Kingdom", "Okami") }) { null }
        session.scan("0045496593940")
        val key = session.games.value.single().key
        session.aimAt(key)
        // Mientras se enfoca la portada, los códigos que se crucen no cuentan.
        assertFalse(session.scan("5030948123269").any { it })
        session.onCover(zelda)
        val pick = session.pick.value!!
        assertEquals(listOf("The Legend of Zelda: Tears of the Kingdom"), pick.options)
        assertEquals("Switch", pick.platform)
        assertFalse(pick.searching)
        session.choose(pick.options.single(), pick.platform)
        val game = session.games.value.single()
        assertEquals("0045496593940", game.code)
        assertEquals(ScanStatus.READY, game.status)
        assertNull(session.pick.value)
        assertNull(session.target.value)
        // Sin elegir ninguno de la lista, la portada añade uno nuevo.
        session.onCover(zelda)
        session.choose("Zelda", "Switch")
        assertEquals(listOf(null, "0045496593940"), session.games.value.map { it.code })
        assertTrue(session.games.value.all { it.status == ScanStatus.READY })
    }
}
