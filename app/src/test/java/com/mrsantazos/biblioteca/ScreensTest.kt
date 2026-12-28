package com.mrsantazos.biblioteca

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import com.github.takahirom.roborazzi.captureRoboImage
import com.mrsantazos.biblioteca.data.Account
import com.mrsantazos.biblioteca.data.Copy
import com.mrsantazos.biblioteca.data.Game
import com.mrsantazos.biblioteca.data.GameInfo
import com.mrsantazos.biblioteca.data.GameWithCopies
import com.mrsantazos.biblioteca.data.Merge
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.data.InfoCount
import com.mrsantazos.biblioteca.info.CoverOption
import com.mrsantazos.biblioteca.sync.InfoProgress
import com.mrsantazos.biblioteca.sync.InfoWork
import com.mrsantazos.biblioteca.data.TitleNormalizer
import com.mrsantazos.biblioteca.ui.AccountsScreen
import com.mrsantazos.biblioteca.ui.AddGameScreen
import com.mrsantazos.biblioteca.ui.BibliotecaTheme
import com.mrsantazos.biblioteca.ui.CoverPicker
import com.mrsantazos.biblioteca.ui.GameActions
import com.mrsantazos.biblioteca.ui.GameScreen
import com.mrsantazos.biblioteca.ui.LibraryFilter
import com.mrsantazos.biblioteca.ui.LibraryScreen
import com.mrsantazos.biblioteca.ui.LibraryState
import com.mrsantazos.biblioteca.ui.UseImageDialog
import com.mrsantazos.biblioteca.update.Update
import com.mrsantazos.biblioteca.update.UpdateState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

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

    private val info = GameInfo(
        gameId = 4,
        description = "Desafía al dios de los muertos y escapa del Inframundo en este juego de acción.",
        genres = "Acción, Indie, Rol",
        developers = "Supergiant Games",
        publishers = "Supergiant Games",
        releaseDate = "17 SEP 2020",
        screenshots = "https://img/1.jpg\nhttps://img/2.jpg",
        source = "Steam",
        sourceUrl = "https://store.steampowered.com/app/1145360",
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

    private fun captureDialog(name: String) =
        compose.onNode(isDialog()).captureRoboImage("build/outputs/roborazzi/$name.png")

    private fun showLibrary(dark: Boolean, update: UpdateState = UpdateState.None, onUpdate: () -> Unit = {}) {
        var filter by mutableStateOf(LibraryFilter())
        show(dark) { LibraryScreen(state(filter), filter, false, update, onUpdate, { filter = it(filter) }, {}, { _, _ -> }, {}, {}) }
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

    @Test fun `distingue lo jugado sin completar`() {
        showLibrary(dark = true)
        fun marks(title: String, description: String) =
            compose.onAllNodes(hasText(title) and hasContentDescription(description))
        marks("Celeste", "Jugado, sin completar").assertCountEquals(1)
        marks("Disco Elysium", "Completado").assertCountEquals(1)
        marks("Disco Elysium", "Jugado, sin completar").assertCountEquals(0)
        marks("Control", "Jugado, sin completar").assertCountEquals(0)
        compose.onNode(hasText("The Witcher 3: Wild Hunt") and hasText("Sin completar")).assertExists()
    }

    @Test fun `ocultar un juego y encontrarlo al buscarlo`() {
        var all by mutableStateOf(games)
        var filter by mutableStateOf(LibraryFilter())
        show {
            val state = LibraryState(
                loading = false,
                games = filter.apply(all),
                total = all.count { !it.game.hidden },
                hidden = all.count { it.game.hidden },
            )
            LibraryScreen(
                state, filter, false, UpdateState.None, {}, { filter = it(filter) }, {},
                { id, hidden -> all = all.map { if (it.game.id == id) it.copy(game = it.game.copy(hidden = hidden)) else it } },
                {}, {},
            )
        }
        compose.onNode(hasText("Control") and hasClickAction()).performTouchInput { longClick() }
        compose.onNodeWithText("Ocultar").performClick()
        compose.onAllNodesWithText("Control").assertCountEquals(0)

        compose.onNodeWithText("Buscar en tus bibliotecas").performTextInput("contr")
        compose.onNode(hasText("Control") and hasText("Oculto")).assertExists()
        capture("oculto")
        compose.onNodeWithContentDescription("Borrar búsqueda").performClick()
        compose.onNodeWithText("Ocultos (1)").performScrollTo().performClick()
        compose.onNode(hasText("Control") and hasClickAction()).performTouchInput { longClick() }
        compose.onNodeWithText("Volver a mostrar").performClick()
        compose.onNodeWithText("Ocultos (0)").performClick()
        compose.onNode(hasText("Control") and hasClickAction()).assertExists()
    }

    @Test fun `la biblioteca en modo claro`() {
        showLibrary(dark = false)
        capture("biblioteca-claro")
    }

    @Test fun `el boton de actualizar solo sale si hay version nueva`() {
        var pressed = false
        var update by mutableStateOf<UpdateState>(UpdateState.None)
        var filter by mutableStateOf(LibraryFilter())
        show { LibraryScreen(state(filter), filter, false, update, { pressed = true }, { filter = it(filter) }, {}, { _, _ -> }, {}, {}) }
        compose.onAllNodesWithText("Actualizar").assertCountEquals(0)
        val release = Update("0.3.0", "Más tiendas y mejoras.", "", "")
        update = UpdateState.Available(release)
        compose.onNodeWithText("Actualizar").performClick()
        assertEquals(true, pressed)
        capture("actualizar")
        update = UpdateState.Downloading(release, 0.4f)
        compose.onNodeWithText("Descargando…").assertExists()
        compose.onAllNodesWithText("Actualizar").assertCountEquals(0)
    }

    @Test fun `se ve como avanza la descarga y se puede reanudar`() {
        var pressed = 0
        var work by mutableStateOf<InfoWork>(InfoWork.Running("Hades", false))
        show {
            LibraryScreen(
                state(LibraryFilter()), LibraryFilter(), false, UpdateState.None, {}, {}, {}, { _, _ -> }, {}, {},
                InfoProgress(312, 1503, work), { pressed++ },
            )
        }
        compose.onNodeWithText("Descargando carátulas: 312 de 1503").assertExists()
        compose.onAllNodesWithText("Seguir ahora").assertCountEquals(0)
        capture("descargando")
        work = InfoWork.Running("Hades", true)
        compose.onNodeWithText("Steam pide ir más despacio", substring = true).assertExists()
        work = InfoWork.Paused(0)
        compose.onNodeWithText("Se reintenta a las", substring = true).assertExists()
        compose.onNodeWithText("Seguir ahora").performClick()
        assertEquals(1, pressed)
        assertEquals(null, InfoProgress.of(InfoCount(5, 0), work))
    }

    @Test fun `biblioteca vacia`() {
        show { LibraryScreen(LibraryState(loading = false), LibraryFilter(), false, UpdateState.None, {}, {}, {}, { _, _ -> }, {}, {}) }
        compose.onNodeWithText("Enlazar una tienda").assertExists()
        capture("vacia")
    }

    @Test fun `la ficha permite valorar y desunir`() {
        var rated = -1
        var unmerged: Merge? = null
        val actions = object : GameActions {
            override fun unmerge(merge: Merge) { unmerged = merge }
            override suspend fun findCovers(text: String) = emptyList<CoverOption>()
            override fun chooseCover(url: String) = Unit
            override fun useDevicePhoto(uri: Uri) = Unit
            override fun searchCoverOnGoogle(title: String) = Unit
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
        val hades = games.first { it.game.title == "Hades" }
        val merges = listOf(
            Merge(1, hades.game.id, "Hades: Edición física", "", "", hades.copies.last().id.toString()),
            Merge(2, hades.game.id, "Ya separado", "", "", "9999"),
        )
        show { GameScreen(hades, info, emptyList(), merges, actions) {} }
        compose.onNodeWithText("Lo tienes en 3 bibliotecas").assertExists()
        capture("ficha")
        compose.onNodeWithText("Ver en Steam").performScrollTo()
        capture("ficha-info")
        compose.onNodeWithText("Tu partida").performScrollTo()
        compose.onNodeWithContentDescription("3 estrellas").performClick()
        assertEquals(3, rated)
        compose.onNodeWithContentDescription("5 estrellas").performClick()
        assertEquals(0, rated)

        compose.onNodeWithContentDescription("Más opciones").performClick()
        compose.onNodeWithText("Desunir").performClick()
        compose.onAllNodesWithText("Ya separado").assertCountEquals(0)
        captureDialog("desunir")
        compose.onNodeWithText("Hades: Edición física").performClick()
        assertEquals(1L, unmerged?.id)
    }

    @Test fun `antes de usar una imagen de internet se ve y se confirma`() {
        var used = false
        show { UseImageDialog("https://img/x.jpg", { used = true }) {} }
        captureDialog("usar-imagen")
        compose.onNodeWithText("Usar").performClick()
        assertEquals(true, used)
    }

    // Sin su ventana: el simulador se queda colgado con un campo de texto dentro de un diálogo.
    @Test fun `se puede buscar y elegir una caratula`() {
        val searches = mutableListOf<String>()
        var chosen = ""
        var google = ""
        var device = false
        show {
            CoverPicker(
                "Hades",
                { text ->
                    searches += text
                    when (text) {
                        "Hades" -> listOf("Hades", "Hades II").map { CoverOption(it, "https://img/$it.jpg", "Steam") }
                        "Nada" -> emptyList()
                        else -> throw IOException()
                    }
                },
                onChoose = { chosen = it },
                onGoogle = { google = it },
                onDevice = { device = true },
            )
        }
        capture("caratulas")
        compose.onNodeWithText("Hades II").performClick()
        assertEquals("https://img/Hades II.jpg", chosen)
        compose.onNodeWithText("Buscar por título").performTextReplacement("Nada")
        compose.onNodeWithContentDescription("Buscar").performClick()
        compose.onNodeWithText("No hay ninguna", substring = true).assertExists()
        compose.onNodeWithText("Google").performClick()
        compose.onNodeWithText("Foto del móvil").performClick()
        assertEquals("Nada", google)
        assertEquals(true, device)
        compose.onNodeWithText("Buscar por título").performTextReplacement("Fallo")
        compose.onNodeWithContentDescription("Buscar").performClick()
        compose.onAllNodesWithText("Hades II").assertCountEquals(0)
        assertEquals(listOf("Hades", "Nada", "Fallo"), searches)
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
            AccountsScreen(accounts, mapOf(Store.STEAM to 214, Store.EPIC to 131), InfoProgress(258, 345, InfoWork.Queued), mapOf("Wikipedia" to "error 403"), false, {}, {}, {}, {}, {}, {})
        }
        compose.onNodeWithText("Renovar").assertExists()
        capture("cuentas")
    }
}
