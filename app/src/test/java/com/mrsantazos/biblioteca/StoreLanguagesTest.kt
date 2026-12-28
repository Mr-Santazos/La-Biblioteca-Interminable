package com.mrsantazos.biblioteca

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mrsantazos.biblioteca.data.BibliotecaDatabase
import com.mrsantazos.biblioteca.data.GameLanguages
import com.mrsantazos.biblioteca.data.Language
import com.mrsantazos.biblioteca.data.LibraryRepository
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.info.FoundInfo
import com.mrsantazos.biblioteca.info.SourceFailedException
import com.mrsantazos.biblioteca.info.SourceHealth
import com.mrsantazos.biblioteca.info.StoreLanguageClient
import com.mrsantazos.biblioteca.sync.LanguageSearch
import kotlinx.coroutines.flow.first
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StoreLanguagesTest {
    private val server = MockWebServer()
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), BibliotecaDatabase::class.java).build()
    private val repository = LibraryRepository(db)
    private val spanish = setOf(Language.SPANISH)

    @After fun stop() {
        server.close()
        db.close()
    }

    private fun client(answer: (RecordedRequest) -> String?): StoreLanguageClient {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                answer(request)?.let { MockResponse(body = it) } ?: MockResponse(code = if ("graphql" in request.url.encodedPath) 400 else 404)
        }
        server.start()
        val url = server.url("").toString().trimEnd('/')
        return StoreLanguageClient(OkHttpClient(), SourceHealth(pause = {}), url, url, url, url, url, url)
    }

    @Test fun `GOG separa las voces de los textos`() = runBlocking {
        fun entry(code: String, type: String) =
            """{"_embedded":{"language":{"code":"$code","name":"x"},"localizationScope":{"type":"$type"}}}"""
        val client = client { request ->
            when (request.url.encodedPath) {
                "/v1/catalog" -> """{"products":[{"id":"1","title":"Okami 2"},{"id":"2","title":"Okami HD Deluxe Edition"},{"id":"3","title":"Okami HD"}]}"""
                "/v2/games/3" -> """{"_embedded":{"localizations":[${entry("en", "audio")},${entry("en", "text")},${entry("es", "text")},${entry("es_mx", "text")}]}}"""
                else -> null
            }
        }
        val found = client.find(Store.GOG, "Okami HD")!!
        assertEquals("GOG", found.source)
        assertEquals(setOf(Language.ENGLISH), found.audioLanguages)
        assertEquals(setOf(Language.SPANISH, Language.LATIN_AMERICAN, Language.ENGLISH), found.textLanguages)
        assertEquals(found.textLanguages, found.subtitleLanguages)
    }

    @Test fun `Xbox distingue voces, textos y subtitulos`() = runBlocking {
        val client = client { request ->
            when (request.url.encodedPath) {
                "/v7.0/productFamilies/autosuggest" -> """{"Results":[{"Products":[{"ProductId":"9N"}]}]}"""
                "/v7.0/products" -> """{"Products":[{"ProductId":"9N","LocalizedProperties":[{"ProductTitle":"Halo Infinite"}]}]}"""
                "/xboxcomfd/products/9N" -> """{"productSummaries":[{"productId":"9N","languagesSupported":{
                    "es-ES":{"areSubtitlesSupported":true,"isAudioSupported":true,"isInterfaceSupported":true},
                    "es-MX":{"areSubtitlesSupported":true,"isAudioSupported":false,"isInterfaceSupported":false}}}]}"""
                else -> null
            }
        }
        val found = client.find(Store.XBOX, "Halo Infinite")!!
        assertEquals(spanish, found.audioLanguages)
        assertEquals(spanish, found.textLanguages)
        assertEquals(setOf(Language.SPANISH, Language.LATIN_AMERICAN), found.subtitleLanguages)
    }

    @Test fun `PlayStation busca el juego y lee su ficha`() = runBlocking {
        val client = client { request ->
            when (request.url.queryParameter("operationName")) {
                "getSearchResults" -> """{"data":{"universalSearch":{"results":[{"__typename":"Concept","id":"7","name":"Bloodborne"},
                    {"__typename":"Product","id":"P1","name":"Bloodborne PS4 & PS5"}]}}}"""
                else -> """{"data":{"productRetrieve":{"spokenLanguages":["en","es"],"screenLanguages":["es-419","es","zh-Hant"]}}}"""
                    .takeIf { request.url.queryParameter("variables") == """{"productId":"P1"}""" }
            }
        }
        val found = client.find(Store.PLAYSTATION, "Bloodborne")!!
        assertEquals(setOf(Language.SPANISH, Language.ENGLISH), found.audioLanguages)
        assertEquals(setOf(Language.SPANISH, Language.LATIN_AMERICAN, Language.TRADITIONAL_CHINESE), found.textLanguages)
    }

    @Test fun `si PlayStation cambia su tienda no se da por buscado`() {
        val client = client { null }
        assertThrows(SourceFailedException::class.java) { runBlocking { client.find(Store.PLAYSTATION, "Bloodborne") } }
    }

    @Test fun `Nintendo da una sola lista`() = runBlocking {
        val client = client {
            """{"response":{"docs":[{"title":"Otro","language_availability":["english"]},
                {"title":"Splatoon™ 3","language_availability":["english,french,spanish"]}]}}"""
        }
        val found = client.find(Store.NINTENDO, "Splatoon 3")!!
        assertEquals(setOf(Language.SPANISH, Language.ENGLISH, Language.FRENCH), found.textLanguages)
        assertEquals("", found.audio)
        assertNull(client.find(Store.NINTENDO, "Zelda"))
    }

    private suspend fun add(title: String, store: Store, steam: Long? = null): Long {
        val id = repository.addManual(title, store, "")
        repository.setFoundInfo(id, FoundInfo(steam))
        return id
    }

    @Test fun `se busca antes en la tienda del juego y no se repite lo buscado`() = runBlocking {
        val mine = add("Splatoon 3", Store.NINTENDO)
        val exclusive = add("Fortnite", Store.EPIC)
        add("Portal 2", Store.STEAM, 620) // Los de Steam se piden a Steam.
        repository.addManual("Sin ficha", Store.EPIC, "")
        val asked = mutableListOf<Pair<Store, String>>()
        var broken = true
        val search = LanguageSearch(repository, { store, title ->
            asked += store to title
            if (store == Store.PLAYSTATION && broken) throw SourceFailedException("PlayStation", false)
            GameLanguages(0, text = "5", source = "Nintendo").takeIf { store == Store.NINTENDO && title == "Splatoon 3" }
        }, {})
        assertEquals(true, search.run({ false }) { _, _ -> })
        assertEquals(Store.NINTENDO to "Splatoon 3", asked.first())
        assertEquals(5, asked.size)
        assertEquals(spanish, repository.languages.first()[mine]?.textLanguages)
        assertEquals("XBOX,GOG,NINTENDO", repository.languages(exclusive)?.searched)

        broken = false
        asked.clear()
        search.run({ false }) { _, _ -> }
        assertEquals(listOf(Store.PLAYSTATION to "Fortnite"), asked) // Solo la que había fallado.
        assertEquals(false, search.hasWork())
        repository.retryMissingInfo()
        assertNull(repository.languages(exclusive))
        assertEquals(spanish, repository.languages(mine)?.textLanguages)
    }

    @Test fun `lo puesto a mano no lo cambia una busqueda y sobrevive a las uniones`() = runBlocking {
        val a = add("Fortnite", Store.EPIC)
        val b = add("Fortnite Battle Royale", Store.XBOX)
        repository.setLanguages(a, spanish, spanish, emptySet())
        repository.saveLanguages(GameLanguages(a, text = "0", source = "Xbox"))
        repository.saveLanguages(GameLanguages(b, text = "0", source = "Xbox"))
        assertEquals("a mano", repository.languages(a)?.source)

        repository.merge(a, b)
        assertEquals(spanish, repository.languages(b)?.audioLanguages)
        repository.unmerge(repository.merges(b).first().single().id)
        assertEquals(spanish, repository.languages(a)?.audioLanguages)
        assertNull(repository.languages(b)) // Se vuelve a buscar.

        repository.setLanguages(a, emptySet(), emptySet(), emptySet())
        assertNull(repository.languages(a))
    }
}
