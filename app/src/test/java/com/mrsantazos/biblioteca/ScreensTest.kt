package com.mrsantazos.biblioteca

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.github.takahirom.roborazzi.captureRoboImage
import com.mrsantazos.biblioteca.data.Account
import com.mrsantazos.biblioteca.data.Copy
import com.mrsantazos.biblioteca.data.Game
import com.mrsantazos.biblioteca.data.GameWithCopies
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.data.TitleNormalizer
import com.mrsantazos.biblioteca.ui.AccountsScreen
import com.mrsantazos.biblioteca.ui.AddGameScreen
import com.mrsantazos.biblioteca.ui.BibliotecaTheme
import com.mrsantazos.biblioteca.ui.GameActions
import com.mrsantazos.biblioteca.ui.GameScreen
import com.mrsantazos.biblioteca.ui.LibraryFilter
import com.mrsantazos.biblioteca.ui.LibraryScreen
import com.mrsantazos.biblioteca.ui.LibraryState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Comprueba el uso de las pantallas; con `recordRoborazziDebug` deja capturas en build/outputs/roborazzi. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w393dp-h852dp-xxhdpi")
class ScreensTest {
    @get:Rule val compose = createComposeRule()

    private var nextId = 1L

    private fun game(
        title: String,
        vararg copies: Pair<Store, String>,
        metacritic: Int? = null,
        rating: Int = 0,
        played: Boolean = rating > 0,
        completed: Boolean = false,
        minutes: Int = 0,
    ): GameWithCopies {
        val id = nextId++
        return GameWithCopies(
            Game(
                id, title, TitleNormalizer.normalize(title), metacritic = metacritic, rating = rating,
                played = played, completed = completed, metacriticCheckedAt = 1,
            ),
            copies.mapIndexed { index, (store, platform) ->
                Copy(
                    id * 100 + index, id, store, "$id", title, platform,
                    playtimeMinutes = if (index == 0) minutes else 0, manual = !store.linkable,
                )
            },
        )
    }

    private val games = listOf(
        game("Celeste", Store.EPIC to "", metacritic = 88, rating = 4),
        game("Control", Store.EPIC to "", Store.GOG to "", metacritic = 85),
        game("Disco Elysium", Store.GOG to "", metacritic = 91, rating = 5, completed = true),
        game("Hades", Store.STEAM to "", Store.EPIC to "", Store.PHYSICAL to "Switch", metacritic = 93, rating = 5, completed = true, minutes = 5120),
        game("Hollow Knight", Store.STEAM to "", metacritic = 87, rating = 4),
        game("Okami", Store.PHYSICAL to "PS2", metacritic = 93),
        game("Redfall", Store.STEAM to "", metacritic = 56, rating = 1),
        game("The Legend of Zelda: Breath of the Wild", Store.PHYSICAL to "Switch", metacritic = 97, rating = 5, completed = true),
        game("The Witcher 3: Wild Hunt", Store.STEAM to "", Store.GOG to "", metacritic = 92, played = true),
    )

    private fun state(filter: LibraryFilter) = LibraryState(
        loading = false,
        games = filter.apply(games),
        total = games.size,
        duplicated = games.count { it.isDuplicated },
        completed = games.count { it.game.completed },
        stores = games.flatMap { g -> g.copies.map { it.store } }.distinct().sorted(),
    )

    private fun show(dark: Boolean = true, content: @Composable () -> Unit) =
        compose.setContent { BibliotecaTheme(dark, content) }

    private fun capture(name: String) =
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    private fun showLibrary(dark: Boolean) {
        var filter by mutableStateOf(LibraryFilter())
        show(dark) { LibraryScreen(state(filter), filter, false, { filter = it(filter) }, {}, {}, {}) }
    }

    @Test fun `la biblioteca busca y filtra repetidos`() {
        showLibrary(dark = true)
        capture("biblioteca")
        compose.onNodeWithText("Repetidos (3)").performClick()
        compose.onAllNodesWithText("Okami").assertCountEquals(0)
        compose.onNodeWithContentDescription("En 3 bibliotecas").assertExists()
        capture("repetidos")
        compose.onNodeWithText("Buscar en tus bibliotecas").performTextInput("witcher")
        compose.onNodeWithText("The Witcher 3: Wild Hunt").assertExists()
        compose.onAllNodesWithText("Control").assertCountEquals(0)
    }

    @Test fun `la biblioteca en modo claro`() {
        showLibrary(dark = false)
        capture("biblioteca-claro")
    }

    @Test fun `biblioteca vacia`() {
        show { LibraryScreen(LibraryState(loading = false), LibraryFilter(), false, {}, {}, {}, {}) }
        compose.onNodeWithText("Enlazar una tienda").assertExists()
        capture("vacia")
    }

    @Test fun `la ficha permite valorar`() {
        var rated = -1
        val actions = object : GameActions {
            override fun setPlayed(played: Boolean) = Unit
            override fun setCompleted(completed: Boolean) = Unit
            override fun setRating(rating: Int) { rated = rating }
            override fun setNotes(notes: String) = Unit
            override fun setMetacritic(score: Int?) = Unit
            override fun setHidden(hidden: Boolean) = Unit
            override fun rename(title: String) = Unit
            override fun mergeInto(other: Long) = Unit
            override fun split(copy: Copy) = Unit
            override fun deleteCopy(copy: Copy) = Unit
            override fun deleteGame() = Unit
        }
        show { GameScreen(games.first { it.game.title == "Hades" }, emptyList(), actions) {} }
        compose.onNodeWithText("Lo tienes en 3 bibliotecas").assertExists()
        capture("ficha")
        compose.onNodeWithContentDescription("3 estrellas").performClick()
        assertEquals(3, rated)
        compose.onNodeWithContentDescription("5 estrellas").performClick()
        assertEquals(0, rated)
    }

    @Test fun `alta de varios fisicos de golpe`() {
        var added = emptyList<String>()
        show { AddGameScreen({ titles, _, _ -> added = titles }) {} }
        capture("anadir")
        compose.onNodeWithText("Título").performTextInput("Okami\n\n Ico ")
        compose.onNodeWithText("Añadir 2 juegos").performClick()
        assertEquals(listOf("Okami", "Ico"), added)
    }

    @Test fun `cuentas con una sesion caducada`() {
        val accounts = listOf(
            Account(Store.STEAM, "Daniel", System.currentTimeMillis() - 86_400_000, "La sesión de Steam ha caducado", true),
            Account(Store.EPIC, "Daniel", System.currentTimeMillis() - 600_000),
        )
        show {
            AccountsScreen(accounts, mapOf(Store.STEAM to 214, Store.EPIC to 131), 87, false, {}, {}, {}, {}, {})
        }
        compose.onNodeWithText("Renovar").assertExists()
        capture("cuentas")
    }
}
