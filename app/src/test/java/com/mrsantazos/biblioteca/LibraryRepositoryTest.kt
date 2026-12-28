package com.mrsantazos.biblioteca

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mrsantazos.biblioteca.data.BibliotecaDatabase
import com.mrsantazos.biblioteca.data.GameInfo
import com.mrsantazos.biblioteca.data.GameWithCopies
import com.mrsantazos.biblioteca.data.LibraryRepository
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.info.Duration
import com.mrsantazos.biblioteca.info.FoundInfo
import com.mrsantazos.biblioteca.stores.ExternalGame
import com.mrsantazos.biblioteca.stores.StoreLibrary
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LibraryRepositoryTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext(),
        BibliotecaDatabase::class.java,
    ).build()
    private val repository = LibraryRepository(db)

    private val found = FoundInfo(
        steamAppId = 620,
        metacritic = 95,
        coverUrl = "https://img/p.jpg",
        info = GameInfo(0, genres = "Puzles", source = "Steam", sourceUrl = "https://x"),
    )

    @After fun close() = db.close()

    private fun library(vararg games: ExternalGame) = StoreLibrary(games.toList(), games.map { it.externalId }.toSet())
    private suspend fun all(): List<GameWithCopies> = repository.games.first()

    @Test fun `une las copias de varias tiendas y las fisicas`() = runBlocking {
        repository.applySync(Store.STEAM, library(ExternalGame("1", "Hades®"), ExternalGame("2", "Celeste")))
        repository.applySync(Store.EPIC, library(ExternalGame("a", "Hades")))
        repository.addManual("hades", Store.PHYSICAL, "Switch")

        val hades = all().single { it.copies.size > 1 }
        assertEquals(listOf("Steam", "Epic", "Físico · Switch"), hades.libraries)
        assertTrue(hades.isDuplicated)
        assertFalse(all().single { it.game.title == "Celeste" }.isDuplicated)
    }

    @Test fun `la lista de proximos se ordena y pierde lo completado`() = runBlocking {
        listOf("Uno", "Dos", "Tres").forEach { repository.addManual(it, Store.PHYSICAL, "PS2") }
        fun queue() = runBlocking {
            all().filter { it.game.queuePosition != null }.sortedBy { it.game.queuePosition }.map { it.game.title }
        }
        suspend fun id(title: String) = all().single { it.game.title == title }.game.id
        listOf("Uno", "Dos", "Tres", "Uno").forEach { repository.setQueued(id(it), true) }
        assertEquals(listOf("Uno", "Dos", "Tres"), queue())
        repository.moveInQueue(id("Tres"), up = true)
        repository.moveInQueue(id("Uno"), up = true) // Ya es el primero.
        assertEquals(listOf("Uno", "Tres", "Dos"), queue())
        repository.setCompleted(id("Tres"), true)
        repository.setQueued(id("Uno"), false)
        assertEquals(listOf("Dos"), queue())
    }

    @Test fun `un favorito lo sigue siendo al unirlo y se recupera al desunir`() = runBlocking {
        val (a, b) = listOf("Uno", "Otro").map { repository.addManual(it, Store.PHYSICAL, "PS2") }
        repository.setFavorite(a, true)
        repository.merge(a, b)
        assertEquals(true, repository.currentGame(b)?.favorite)
        repository.unmerge(repository.merges(b).first().single().id)
        assertEquals(false, repository.currentGame(b)?.favorite)
        assertEquals(true, repository.currentGame(a)?.favorite)
    }

    @Test fun `une solo lo que es el mismo juego y respeta lo que se separa`() = runBlocking {
        val base = repository.addManual("Skyrim", Store.PHYSICAL, "PS3")
        val special = repository.addManual("Skyrim Special Edition", Store.PHYSICAL, "PS4")
        repository.setFoundInfo(special, found.copy(steamAppId = null))
        repository.addManual("Skyrim VR", Store.PHYSICAL, "PS4")
        repository.addManual("Skyrim Remastered", Store.PHYSICAL, "PS5")
        repository.mergeSameGames()
        assertEquals(setOf("Skyrim", "Skyrim Remastered"), all().map { it.game.title }.toSet())
        assertEquals("Skyrim Remastered", repository.suggestions.first().single().from.game.title)
        assertEquals("Puzles", repository.info(base).first()?.genres) // Se queda la ficha que hubiera.
        val merges = repository.automaticMerges.first()
        assertEquals(setOf("Skyrim Special Edition", "Skyrim VR"), merges.map { it.title }.toSet())

        merges.forEach { repository.unmerge(it.id) }
        repository.mergeSameGames()
        assertEquals(4, all().size)
        assertTrue(repository.automaticMerges.first().isEmpty())

        val doubt = repository.suggestions.first().first { it.into.game.id == base }
        repository.keepApart(doubt.from.game.id, base)
        assertTrue(repository.suggestions.first().none { it.into.game.id == base })
    }

    @Test fun `una copia separada no vuelve sola`() = runBlocking {
        val id = repository.addManual("Skyrim", Store.PHYSICAL, "PS3")
        repository.addManual("Skyrim VR", Store.PHYSICAL, "PS4")
        repository.mergeSameGames()
        repository.split(repository.game(id).first()!!.copies.single { it.platform == "PS4" }.id)
        repository.mergeSameGames()
        assertEquals(2, all().size)
    }

    @Test fun `los generos se leen por juego`() = runBlocking {
        repository.addManual("Portal 2", Store.PHYSICAL, "PS3")
        val id = all().single().game.id
        repository.setFoundInfo(id, found.copy(info = found.info!!.copy(genres = "Acción, Puzles")))
        assertEquals(mapOf(id to listOf("Acción", "Puzles")), repository.genres.first())
    }

    @Test fun `sincronizar dos veces no duplica ni pierde datos`() = runBlocking {
        val games = library(ExternalGame("1", "Hades", playtimeMinutes = 90))
        repository.applySync(Store.STEAM, games)
        val id = all().single().game.id
        repository.setRating(id, 5)
        repository.applySync(Store.STEAM, games)

        val item = all().single()
        assertEquals(1, item.copies.size)
        assertEquals(5, item.game.rating)
    }

    @Test fun `marca jugado al estrenarlo y respeta que se desmarque`() = runBlocking {
        repository.applySync(Store.STEAM, library(ExternalGame("1", "Hades", playtimeMinutes = 0)))
        assertFalse(all().single().game.played)
        repository.applySync(Store.STEAM, library(ExternalGame("1", "Hades", playtimeMinutes = 30)))
        assertTrue(all().single().game.played)

        repository.setPlayed(all().single().game.id, false)
        repository.applySync(Store.STEAM, library(ExternalGame("1", "Hades", playtimeMinutes = 60)))
        assertFalse(all().single().game.played)
    }

    @Test fun `completar implica jugar y al reves`() = runBlocking {
        val id = repository.addManual("Okami", Store.PHYSICAL, "PS2")
        repository.setCompleted(id, true)
        assertTrue(all().single().game.played)
        repository.setPlayed(id, false)
        assertFalse(all().single().game.completed)
    }

    @Test fun `lo que desaparece de la tienda se va salvo que este anotado`() = runBlocking {
        repository.applySync(
            Store.STEAM,
            library(ExternalGame("1", "Demo", playtimeMinutes = 10), ExternalGame("2", "Favorito")),
        )
        repository.setRating(all().single { it.game.title == "Favorito" }.game.id, 4)
        repository.applySync(Store.STEAM, library())

        assertEquals("Favorito", all().single().game.title)
        assertTrue(all().single().copies.isEmpty())
    }

    @Test fun `los juegos conocidos que Epic omite se conservan`() = runBlocking {
        repository.applySync(Store.EPIC, library(ExternalGame("a", "Control")))
        repository.applySync(Store.EPIC, StoreLibrary(emptyList(), setOf("a")))
        assertEquals("Control", all().single().game.title)
    }

    @Test fun `unir y separar a mano sobrevive a la sincronizacion`() = runBlocking {
        val steam = library(ExternalGame("1", "Mafia: Definitive Edition"))
        repository.applySync(Store.STEAM, steam)
        repository.applySync(Store.GOG, library(ExternalGame("9", "Mafia Remake")))
        val (first, second) = all().map { it.game.id }
        repository.setRating(first, 3)

        repository.merge(first, second)
        repository.applySync(Store.STEAM, steam)
        val merged = all().single()
        assertEquals(2, merged.copies.size)
        assertEquals(3, merged.game.rating)

        repository.split(merged.copies.first { it.store == Store.STEAM }.id)
        repository.applySync(Store.STEAM, steam)
        assertEquals(setOf("Mafia: Definitive Edition", "Mafia Remake"), all().map { it.game.title }.toSet())
    }

    @Test fun `desunir devuelve a cada juego lo suyo`() = runBlocking {
        val steam = library(ExternalGame("1", "Mafia: Definitive Edition"))
        repository.applySync(Store.STEAM, steam)
        repository.applySync(Store.GOG, library(ExternalGame("9", "Mafia Remake")))
        val a = all().single { it.game.title.endsWith("Edition") }.game.id
        val b = all().single { it.game.title.endsWith("Remake") }.game.id
        repository.setRating(a, 3)
        repository.setNotes(a, "De Steam")
        repository.merge(a, b)
        repository.setCompleted(b, true) // Cambiado después de unir: se queda donde está.
        repository.applySync(Store.STEAM, steam)

        repository.unmerge(repository.merges(b).first().single().id)
        repository.applySync(Store.STEAM, steam)
        val first = repository.currentGame(a)!!
        val second = repository.currentGame(b)!!
        assertEquals("Mafia: Definitive Edition", first.title)
        assertEquals(3, first.rating)
        assertEquals("De Steam", first.notes)
        assertFalse(first.completed)
        assertEquals(0, second.rating)
        assertEquals("", second.notes)
        assertTrue(second.completed)
        assertEquals(listOf(1, 1), all().map { it.copies.size })
        assertTrue(repository.merges(b).first().isEmpty())
    }

    @Test fun `se deshacen uniones encadenadas`() = runBlocking {
        val (a, b, c) = listOf("Uno", "Otro", "Tercero").map { repository.addManual(it, Store.PHYSICAL, "PS2") }
        repository.merge(a, b)
        repository.merge(b, c)
        assertEquals(3, all().single().copies.size)
        repository.unmerge(repository.merges(c).first().single().id)
        assertEquals(2, all().single { it.game.id == b }.copies.size)
        repository.unmerge(repository.merges(b).first().single().id)
        assertEquals(setOf("Uno", "Otro", "Tercero"), all().map { it.game.title }.toSet())
        assertEquals(listOf(1, 1, 1), all().map { it.copies.size })
    }

    @Test fun `la caratula elegida a mano no se cambia`() = runBlocking {
        val id = repository.addManual("Portal 2", Store.PHYSICAL, "PS3")
        repository.chooseCover(id, "https://img/mia.jpg")
        repository.setFoundInfo(id, found)
        repository.setCheckedCover(id, "https://img/otra.jpg")
        repository.setDuration(id, null)
        assertEquals("https://img/mia.jpg", repository.currentGame(id)?.coverUrl)
        assertNull(repository.nextWithoutInfo())
    }

    @Test fun `al unir gana la caratula elegida a mano y al desunir vuelve`() = runBlocking {
        val a = repository.addManual("Uno", Store.PHYSICAL, "PS2")
        val b = repository.addManual("Otro", Store.PHYSICAL, "PS2")
        repository.chooseCover(a, "file:///mia.webp")
        repository.setCheckedCover(b, "https://img/b.jpg")
        repository.merge(a, b)
        assertEquals("file:///mia.webp", repository.currentGame(b)?.coverUrl)
        assertEquals(true, repository.currentGame(b)?.coverChosen)
        repository.unmerge(repository.merges(b).first().single().id)
        assertEquals("https://img/b.jpg", repository.currentGame(b)?.coverUrl)
        assertEquals(false, repository.currentGame(b)?.coverChosen)
        assertEquals("file:///mia.webp", repository.currentGame(a)?.coverUrl)
    }

    @Test fun `la caratula de la tienda llega a un juego ya conocido`() = runBlocking {
        repository.applySync(Store.EPIC, library(ExternalGame("a", "Control")))
        repository.applySync(Store.EPIC, library(ExternalGame("a", "Control", coverUrl = "https://img/c.jpg")))
        assertEquals("https://img/c.jpg", all().single().game.coverUrl)
    }

    @Test fun `la nota escrita a mano no se pisa`() = runBlocking {
        val id = repository.addManual("Okami", Store.PHYSICAL, "PS2")
        repository.setMetacritic(id, 93)
        repository.setFoundInfo(id, found)
        repository.setCheckedCover(id, null)
        repository.setDuration(id, null)
        assertEquals(93, all().single().game.metacritic)
        assertNull(repository.nextWithoutInfo())
    }

    @Test fun `guarda la ficha y solo reintenta las incompletas`() = runBlocking {
        val complete = repository.addManual("Portal 2", Store.PHYSICAL, "PS3")
        val missing = repository.addManual("Juego raro", Store.PHYSICAL, "PS2")
        repository.setFoundInfo(complete, found)
        repository.setFoundInfo(missing, null)
        listOf(complete, missing).forEach { repository.setCheckedCover(it, null); repository.setDuration(it, Duration(1, null, null)) }
        assertEquals("Puzles", repository.info(complete).first()?.genres)
        assertEquals("https://img/p.jpg", repository.currentGame(complete)?.coverUrl)
        assertNull(repository.nextWithoutInfo())
        repository.retryMissingInfo()
        // Las carátulas se repasan todas; la ficha, solo la que falta.
        assertTrue(repository.currentGame(complete)?.infoCheckedAt != null)
        assertNull(repository.currentGame(missing)?.infoCheckedAt)
        repository.setCheckedCover(complete, null)
        assertEquals(missing, repository.nextWithoutInfo()?.id)
    }

    @Test fun `tras arreglar Wikipedia solo se repasa lo que falta`() = runBlocking {
        val (complete, missing, wikipedia) = listOf("Portal 2", "Raro", "Okami").map { repository.addManual(it, Store.PHYSICAL, "PS2") }
        repository.setFoundInfo(complete, found)
        repository.setFoundInfo(missing, null)
        repository.setFoundInfo(wikipedia, found.copy(coverUrl = "https://upload.wikimedia.org/o.jpg"))
        listOf(complete, missing, wikipedia).forEach { repository.setCheckedCover(it, null); repository.setDuration(it, null) }
        repository.retryAfterWikipediaFix()
        assertEquals(missing, repository.nextWithoutInfo()?.id)
        assertNull(repository.currentGame(missing)?.infoCheckedAt)
        assertEquals(wikipedia, repository.nextWithoutInfo(after = missing)?.id)
        assertNull(repository.nextWithoutInfo(after = wikipedia))
    }

    @Test fun `quitar la ultima copia manual borra el juego`() = runBlocking {
        repository.addManual("Okami", Store.PHYSICAL, "PS2")
        repository.addManual("Okami", Store.PHYSICAL, "PS2")
        repository.deleteManualCopy(all().single().copies.single().id)
        assertTrue(all().isEmpty())
    }
}
