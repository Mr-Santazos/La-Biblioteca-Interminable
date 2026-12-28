package com.mrsantazos.biblioteca

import com.mrsantazos.biblioteca.data.Copy
import com.mrsantazos.biblioteca.data.Game
import com.mrsantazos.biblioteca.data.GameWithCopies
import com.mrsantazos.biblioteca.data.KeptApart
import com.mrsantazos.biblioteca.data.SameGameFinder
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.data.TitleNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SameGameFinderTest {
    private var nextId = 1L

    private fun game(title: String, store: Store, score: Int? = null, appId: Long? = null, change: (Game) -> Game = { it }): GameWithCopies {
        val id = nextId++
        val game = Game(id, title, TitleNormalizer.normalize(title), metacritic = score, steamAppId = appId, infoCheckedAt = 1)
        return GameWithCopies(change(game), listOf(Copy(id, id, store, "$id", title)))
    }

    /** Verdadero si se unen solos, falso si se sugieren y nulo si no se relacionan. */
    private fun relation(a: GameWithCopies, b: GameWithCopies) = SameGameFinder.find(listOf(a, b), emptyList()).singleOrNull()?.sure

    private fun titles(a: String, b: String) = relation(game(a, Store.STEAM), game(b, Store.EPIC))

    @Test fun `el caso de Orwell`() {
        val short = game("Orwell", Store.STEAM, 77)
        val long = game("Orwell: Keeping an Eye on You", Store.EPIC, 77)
        val same = SameGameFinder.find(listOf(long, short), emptyList()).single()
        assertTrue(same.sure)
        assertEquals("Orwell", same.into.game.title)
        assertEquals(null, relation(short, game("Orwell: Ignorance is Strength", Store.EPIC, 74)))
        assertEquals(false, relation(short, game("Orwell: Keeping an Eye on You", Store.EPIC)))
    }

    @Test fun `las ediciones y las versiones VR se unen`() {
        for (other in listOf(
            "The Elder Scrolls V: Skyrim Special Edition", "The Elder Scrolls V: Skyrim VR",
            "The Elder Scrolls V: Skyrim Anniversary Edition", "Elder Scrolls 5 Skyrim - 10th Anniversary Edition",
        )) assertEquals(other, true, titles("The Elder Scrolls V: Skyrim", other))
        assertEquals(true, titles("Mafia", "Mafia: Definitive Edition"))
        assertEquals(true, titles("Death Stranding", "DEATH STRANDING DIRECTOR'S CUT"))
        assertEquals(true, titles("Metro Exodus", "Metro Exodus Edición Oro para PS4"))
        assertEquals(true, titles("BioShock", "Bio Shock"))
    }

    @Test fun `lo dudoso solo se sugiere`() {
        assertEquals(false, titles("BioShock", "BioShock Remastered"))
        assertEquals(false, titles("Resident Evil 2", "Resident Evil 2 Remake"))
        assertEquals(false, titles("Assassins Creed Odyssey", "Assasins Creed Odyssey"))
        val rated = game("Hades", Store.STEAM) { it.copy(rating = 5) }
        assertEquals(false, relation(rated, game("Hades Special Edition", Store.EPIC) { it.copy(rating = 2) }))
        assertEquals(false, relation(rated, game("Hades VR", Store.EPIC) { it.copy(hidden = true) }))
    }

    @Test fun `los juegos distintos no se relacionan`() {
        for ((a, b) in listOf(
            "Portal" to "Portal 2", "Hades" to "Hades II", "FIFA 22" to "FIFA 23", "Doom" to "Quake",
            "Celeste" to "Celeste Soundtrack", "Outlast" to "Outlast Demo", "Final Fantasy VII" to "Final Fantasy VIII",
        )) assertEquals("$a y $b", null, titles(a, b))
        // Dos de la misma tienda, o con fichas distintas de Steam, son entregas de una saga.
        assertEquals(null, relation(game("Tomb Raider", Store.STEAM, 80), game("Tomb Raider: Legend", Store.STEAM, 80)))
        assertEquals(null, relation(game("Tomb Raider", Store.STEAM, 80, 1), game("Tomb Raider: Legend", Store.EPIC, 80, 2)))
    }

    @Test fun `con varios subtitulos posibles no se elige`() {
        val all = listOf(
            game("Orwell", Store.STEAM, 77), game("Orwell: Uno", Store.EPIC, 77), game("Orwell: Dos", Store.GOG, 77),
        )
        assertEquals(listOf(false, false), SameGameFinder.find(all, emptyList()).map { it.sure })
    }

    @Test fun `lo separado no se vuelve a proponer`() {
        val all = listOf(game("Hades", Store.STEAM), game("Hades VR", Store.EPIC))
        assertEquals(1, SameGameFinder.find(all, emptyList()).size)
        assertEquals(0, SameGameFinder.find(all, listOf(KeptApart.of("hades vr", "hades"))).size)
        assertEquals(0, SameGameFinder.find(listOf(all[0], game("Hades", Store.GOG)), emptyList()).size)
    }

    @Test fun `una biblioteca grande se revisa rapido`() {
        val all = List(3_000) { game("Juego ${listOf("Azul", "Rojo", "Verde")[it % 3]} de prueba $it: Subtítulo", Store.entries[it % 4], it % 100) }
        val start = System.nanoTime()
        SameGameFinder.find(all, emptyList())
        assertTrue((System.nanoTime() - start) / 1_000_000 < 10_000)
    }
}
