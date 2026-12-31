package com.mrsantazos.biblioteca

import com.mrsantazos.biblioteca.data.TitleNormalizer
import com.mrsantazos.biblioteca.data.TitleNormalizer.normalize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class TitleNormalizerTest {
    private fun same(a: String, b: String) = assertEquals(normalize(a), normalize(b))
    private fun different(a: String, b: String) = assertNotEquals(normalize(a), normalize(b))

    @Test fun `une el mismo juego escrito de otra forma`() {
        same("The Witcher® 3: Wild Hunt", "The Witcher 3 - Wild Hunt")
        same("The Witcher 3: Wild Hunt - Complete Edition", "The Witcher 3: Wild Hunt")
        same("Fallout 3: Game of the Year Edition", "Fallout 3")
        same("Baldur's Gate II", "Baldur’s Gate 2")
        same("FINAL FANTASY VII", "Final Fantasy 7")
        same("Ori & the Blind Forest", "Ori and the Blind Forest")
        same("Pokémon Púrpura", "Pokemon Purpura")
    }

    @Test fun `no une juegos distintos`() {
        different("Mafia", "Mafia: Definitive Edition")
        different("BioShock", "BioShock Remastered")
        different("Portal", "Portal 2")
        different("Mega Man X", "Mega Man 10")
        different("Hollow Knight", "Hollow Knight: Silksong")
    }

    @Test fun `nunca devuelve una clave vacia`() {
        assertEquals("ultimate", normalize("Ultimate"))
        assertEquals("???", normalize("???"))
        assertNotEquals("", normalize("原神"))
    }

    @Test fun `quita lo que anade una tienda de claves`() {
        for (title in listOf(
            "Elden Ring - PC (Steam)", "Elden Ring PC (Steam) Europe", "Comprar Elden Ring pc juego steam europe",
            "Elden Ring - PC (Steam) - Europe & North America", "Elden Ring [Global]", "Elden Ring",
        )) assertEquals(title, "Elden Ring", TitleNormalizer.withoutShop(title))
        for (title in listOf("Steam", "The Game", "Among Us", "Ruined King", "Dragon Age: Origins", "Bus Simulator 21")) {
            assertEquals(title, TitleNormalizer.withoutShop(title))
        }
    }

    @Test fun `el articulo del principio no distingue juegos`() {
        fun core(title: String) = TitleNormalizer.core(title)
        assertEquals(core("A Space for the Unbound"), core("Space for the Unbound"))
        assertEquals(core("La Abadía del Crimen"), core("Abadía del Crimen, La"))
        assertEquals("la mulana", core("La Mulana"))
        assertEquals("a", core("A"))
        assertEquals("the", core("The"))
        assertNotEquals(core("A Way Out"), core("Way"))
    }

    @Test fun `el articulo puede ir al final`() {
        for ((written, title) in listOf(
            "Last Guardian, The" to "The Last Guardian",
            "Last Guardian™, The" to "The Last Guardian",
            "Witcher 3, The: Wild Hunt" to "The Witcher 3: Wild Hunt",
            "Legend of Zelda, The - Breath of the Wild" to "The Legend of Zelda - Breath of the Wild",
            "Good, the Bad and the Ugly, The" to "The Good, the Bad and the Ugly",
            "Boy and His Blob, A" to "A Boy and His Blob",
            "Abadía del Crimen, La" to "La Abadía del Crimen",
        )) assertEquals(title, TitleNormalizer.articleFirst(written))
        for (title in listOf("The Last Guardian™", "Papers, Please", "Good, the Bad", "Hola, La Rioja", "Ni no Kuni, Then")) {
            assertEquals(title, TitleNormalizer.articleFirst(title))
        }
        same("Last Guardian, The", "The Last Guardian™")
        same("Order 1886, The", "The Order: 1886")
    }
}
