package com.mrsantazos.biblioteca

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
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
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.mrsantazos.biblioteca.data.Account
import com.mrsantazos.biblioteca.data.Copy
import com.mrsantazos.biblioteca.data.Game
import com.mrsantazos.biblioteca.data.GameInfo
import com.mrsantazos.biblioteca.data.GameLanguages
import com.mrsantazos.biblioteca.data.GameWithCopies
import com.mrsantazos.biblioteca.data.InfoCount
import com.mrsantazos.biblioteca.data.Language
import com.mrsantazos.biblioteca.data.Merge
import com.mrsantazos.biblioteca.data.MissingKind
import com.mrsantazos.biblioteca.data.SameGame
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.data.TitleNormalizer
import com.mrsantazos.biblioteca.data.Wish
import com.mrsantazos.biblioteca.data.WishMerge
import com.mrsantazos.biblioteca.data.WishSource
import com.mrsantazos.biblioteca.data.WishStatus
import com.mrsantazos.biblioteca.data.counts
import com.mrsantazos.biblioteca.data.findMissing
import com.mrsantazos.biblioteca.info.CoverOption
import com.mrsantazos.biblioteca.info.Duration
import com.mrsantazos.biblioteca.scan.BoxTitle
import com.mrsantazos.biblioteca.scan.ScanSession
import com.mrsantazos.biblioteca.scan.TextLine
import com.mrsantazos.biblioteca.scan.ownedKey
import com.mrsantazos.biblioteca.sync.InfoProgress
import com.mrsantazos.biblioteca.sync.InfoWork
import com.mrsantazos.biblioteca.sync.MissingNotice
import com.mrsantazos.biblioteca.ui.AccountsScreen
import com.mrsantazos.biblioteca.ui.AddGameScreen
import com.mrsantazos.biblioteca.ui.AddWishScreen
import com.mrsantazos.biblioteca.ui.BibliotecaTheme
import com.mrsantazos.biblioteca.ui.CoverPicker
import com.mrsantazos.biblioteca.ui.DurationRange
import com.mrsantazos.biblioteca.ui.GameActions
import com.mrsantazos.biblioteca.ui.GameScreen
import com.mrsantazos.biblioteca.ui.HomeBar
import com.mrsantazos.biblioteca.ui.HomeTab
import com.mrsantazos.biblioteca.ui.ImportDialog
import com.mrsantazos.biblioteca.ui.InfoSection
import com.mrsantazos.biblioteca.ui.LibraryFilter
import com.mrsantazos.biblioteca.ui.LibraryScreen
import com.mrsantazos.biblioteca.ui.LibraryState
import com.mrsantazos.biblioteca.ui.MissingScreen
import com.mrsantazos.biblioteca.ui.QueueScreen
import com.mrsantazos.biblioteca.ui.SameGamesScreen
import com.mrsantazos.biblioteca.ui.ScanScreen
import com.mrsantazos.biblioteca.ui.SortBy
import com.mrsantazos.biblioteca.ui.UseImageDialog
import com.mrsantazos.biblioteca.ui.WishDetails
import com.mrsantazos.biblioteca.ui.WishGameScreen
import com.mrsantazos.biblioteca.ui.WishQuery
import com.mrsantazos.biblioteca.ui.WishScreen
import com.mrsantazos.biblioteca.ui.WishedGame
import com.mrsantazos.biblioteca.ui.formatDuration
import com.mrsantazos.biblioteca.ui.spanishSummary
import com.mrsantazos.biblioteca.update.Update
import com.mrsantazos.biblioteca.update.UpdateState
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
        hours: Int? = null,
    ): GameWithCopies {
        val id = nextId++
        return GameWithCopies(
            Game(
                id, title, TitleNormalizer.normalize(title), metacritic = metacritic, rating = rating,
                played = played, completed = completed, metacriticCheckedAt = 1,
                queuePosition = if (title == "Control" || title == "Okami") 1 else null,
                durationMain = hours?.times(60), durationExtra = hours?.times(90), durationFull = hours?.times(240),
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
        game("Celeste", Store.EPIC to "", metacritic = 88, rating = 4, hours = 8),
        game("Control", Store.EPIC to "", Store.GOG to "", metacritic = 85, hours = 11),
        game("Disco Elysium", Store.GOG to "", metacritic = 91, rating = 5, completed = true),
        game("Hades", Store.STEAM to "", Store.EPIC to "", Store.PHYSICAL to "Switch", metacritic = 93, rating = 5, completed = true, minutes = 5120, hours = 23),
        game("Hollow Knight", Store.STEAM to "", metacritic = 87, rating = 4),
        game("Okami", Store.PHYSICAL to "PS2", metacritic = 93),
        game("Redfall", Store.STEAM to "", metacritic = 56, rating = 1),
        game("The Legend of Zelda: Breath of the Wild", Store.PHYSICAL to "Switch", metacritic = 97, rating = 5, completed = true),
        game("The Witcher 3: Wild Hunt", Store.STEAM to "", Store.GOG to "", metacritic = 92, played = true, hours = 52),
    )

    private val genres = mapOf(1L to listOf("Plataformas"), 2L to listOf("Acción"), 4L to listOf("Acción", "Rol"), 9L to listOf("Rol"))

    private val languages = mapOf(
        2L to GameLanguages(2, audio = "0", text = "0,5,2", subtitles = "0,5"),
        4L to GameLanguages(4, audio = "0,5", text = "0,5,27", subtitles = "0,5"),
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
        games = filter.apply(games, genres, languages),
        filter = filter,
        audio = listOf(Language.SPANISH, Language.ENGLISH),
        text = listOf(Language.SPANISH, Language.ENGLISH),
        total = games.size,
        halfway = games.count { it.game.played && !it.game.completed },
        genres = genres.values.flatten().distinct().sorted(),
        duplicated = games.count { it.isDuplicated },
        completed = games.count { it.game.completed },
        unplayed = games.count { !it.game.played && !it.game.completed },
        stores = games.flatMap { g -> g.copies.map { it.store } }.distinct().sorted(),
    )

    private fun show(dark: Boolean = true, content: @Composable () -> Unit) =
        compose.setContent { BibliotecaTheme(dark, content) }

    private fun capture(name: String) =
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    /** Con los menús desplegados, que van en su propia ventana. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureScreen(name: String) = captureScreenRoboImage("build/outputs/roborazzi/$name.png")

    private fun captureDialog(name: String) =
        compose.onNode(isDialog()).captureRoboImage("build/outputs/roborazzi/$name.png")

    private fun showLibrary(dark: Boolean, update: UpdateState = UpdateState.None, onUpdate: () -> Unit = {}) {
        var filter by mutableStateOf(LibraryFilter())
        show(dark) { LibraryScreen(state(filter), filter, false, update, onUpdate, { filter = it(filter) }, {}, { _, _ -> }, {}, {}) }
    }

    @Test fun `la biblioteca busca y filtra repetidos`() {
        showLibrary(dark = true)
        capture("biblioteca")
        compose.onAllNodesWithText("resultado", substring = true).assertCountEquals(0)
        compose.onNodeWithText("Repetidos (3)").performClick()
        compose.onNodeWithText("3 resultados").assertExists()
        compose.onAllNodesWithText("Okami").assertCountEquals(0)
        compose.onNode(hasText("Steam, Epic, Físico · Switch")).assertExists()
        capture("repetidos")
        compose.onNodeWithText("Buscar en tus bibliotecas").performTextInput("witcher")
        compose.onNodeWithText("1 resultado").assertExists()
        compose.onNodeWithText("The Witcher 3: Wild Hunt").assertExists()
        compose.onAllNodesWithText("Control").assertCountEquals(0)
    }

    @Test fun `los filtros admiten varias opciones`() {
        showLibrary(dark = true)
        compose.onNodeWithContentDescription("9 juegos, 4 a medias, 3 completados, 2 sin jugar").assertExists()
        compose.onNodeWithText("Género").performScrollTo().performClick()
        compose.onNodeWithText("Acción").performClick()
        compose.onNodeWithText("Plataformas").performClick()
        captureScreen("filtro-genero")
        Espresso.pressBack()
        compose.onNodeWithText("Género (2)").assertExists()
        listOf("Celeste", "Control", "Hades").forEach { compose.onNode(hasText(it) and hasClickAction()).assertExists() }
        compose.onAllNodesWithText("Okami").assertCountEquals(0)

        compose.onNodeWithText("Duración").performScrollTo().performClick()
        compose.onNodeWithText("De 5 a 15 h").performClick()
        Espresso.pressBack()
        compose.onAllNodesWithText("Hades").assertCountEquals(0)
        compose.onNode(hasText("Control") and hasClickAction()).assertExists()
        capture("filtros")
    }

    @Test fun `al filtrar u ordenar la lista vuelve al principio`() {
        val many = (10..90).map { game("Juego $it", Store.STEAM to "", metacritic = 100 - it) }
        var filter by mutableStateOf(LibraryFilter())
        var visible by mutableStateOf(true)
        show {
            val saved = rememberSaveableStateHolder()
            if (visible) {
                saved.SaveableStateProvider("biblioteca") {
                    val state = LibraryState(false, filter.apply(many), filter, total = many.size, favorites = 1)
                    LibraryScreen(state, filter, false, UpdateState.None, {}, { filter = it(filter) }, {}, { _, _ -> }, {}, {})
                }
            }
        }
        fun scroll() = compose.onNode(hasScrollToIndexAction()).performScrollToIndex(70)
        scroll()
        compose.onNodeWithText("Juego 10").assertDoesNotExist()
        filter = filter.copy(sortBy = SortBy.METACRITIC)
        compose.onNodeWithText("Juego 10").assertIsDisplayed()
        scroll()
        filter = filter.copy(stores = setOf(Store.STEAM))
        compose.onNodeWithText("Juego 10").assertIsDisplayed()

        // Al volver de una ficha se sigue por donde se iba.
        scroll()
        visible = false
        compose.waitForIdle()
        visible = true
        compose.onNodeWithText("Juego 10").assertDoesNotExist()
        compose.onNodeWithText("Juego 80").assertExists()
    }

    @Test fun `marcar un favorito y ver solo los favoritos`() {
        var all by mutableStateOf(games)
        var filter by mutableStateOf(LibraryFilter())
        show {
            val state = LibraryState(false, filter.apply(all), total = all.size, favorites = all.count { it.game.favorite })
            LibraryScreen(
                state, filter, false, UpdateState.None, {}, { filter = it(filter) }, {}, { _, _ -> }, {}, {},
                onFavorite = { ids, on -> all = all.map { if (it.game.id in ids) it.copy(game = it.game.copy(favorite = on)) else it } },
                bottomBar = { HomeBar(HomeTab.LIBRARY) {} },
            )
        }
        compose.onNode(hasText("Control") and hasClickAction()).performTouchInput { longClick() }
        compose.onNodeWithText("Añadir a favoritos").performClick()
        compose.onNodeWithContentDescription("Favorito").assertExists()
        capture("favoritos")
        compose.onNodeWithText("Favoritos (1)").performClick()
        compose.onAllNodesWithText("Celeste").assertCountEquals(0)
        compose.onNode(hasText("Control") and hasClickAction()).assertExists()
    }

    @Test fun `al terminar se dice lo que no se ha encontrado`() {
        val now = 1L
        fun searched(title: String, change: (Game) -> Game) =
            game(title, Store.EPIC to "").let { it.copy(game = change(it.game.copy(infoCheckedAt = now, coverCheckedAt = now, durationCheckedAt = now))) }
        val complete = searched("Hades") { it.copy(coverUrl = "https://x/a.jpg", metacritic = 93, durationMain = 1380) }
        val none = searched("Fortnite") { it }
        val pending = game("Pendiente", Store.EPIC to "")
        val hidden = searched("Oculto") { it.copy(hidden = true) }
        val steam = searched("Control") { it.copy(steamAppId = 870780, durationFull = 60) }
        val spoken = mapOf(complete.game.id to GameLanguages(complete.game.id, text = "5"), steam.game.id to GameLanguages(steam.game.id, searched = "GOG"))
        val missing = findMissing(listOf(complete, none, pending, hidden, steam), setOf(complete.game.id, steam.game.id), spoken)
        assertEquals(listOf("Control", "Fortnite"), missing.map { it.item.game.title })
        assertEquals(setOf(MissingKind.METACRITIC, MissingKind.LANGUAGES), missing[0].kinds)
        assertEquals(MissingKind.entries.toSet(), missing[1].kinds)
        assertEquals(true, MissingNotice.isNew(missing.counts(), emptyMap()))
        assertEquals(false, MissingNotice.isNew(missing.counts(), missing.counts()))

        val done = mutableListOf<String>()
        var screen by mutableStateOf(false)
        show {
            if (screen) {
                MissingScreen(missing, { done += "ficha" }, { done += "buscar" }, {})
            } else {
                val filter = LibraryFilter()
                LibraryScreen(
                    state(filter), filter, false, UpdateState.None, {}, {}, {}, { _, _ -> }, {}, {},
                    missing = 2, onMissing = { done += "ver" }, onDismissMissing = { done += "quitar" }, suggestions = 3,
                )
            }
        }
        compose.onNodeWithText("Descarga terminada. A 2 juegos les falta algo que no se ha encontrado.").assertExists()
        capture("aviso-sin-encontrar")
        compose.onNodeWithText("Ver").performClick()
        compose.onNodeWithContentDescription("Quitar el aviso").performClick()
        screen = true
        compose.onNodeWithText("Falta: nota de Metacritic, idiomas").assertExists()
        capture("sin-encontrar")
        compose.onNodeWithText("Carátula (1)").performClick()
        compose.onNodeWithText("Falta: nota de Metacritic, idiomas").assertDoesNotExist()
        compose.onNode(hasText("Falta: carátula", substring = true)).performClick()
        compose.onNodeWithText("Volver a buscar lo que falta").performClick()
        assertEquals(listOf("ver", "quitar", "ficha", "buscar"), done)
    }

    @Test fun `los ocultos cuentan en el total pero no en los que quedan por jugar`() {
        val all = listOf(
            game("Hades", Store.STEAM to "", played = true),
            game("Okami", Store.STEAM to ""),
            game("Demo", Store.STEAM to "").let { it.copy(game = it.game.copy(hidden = true)) },
        )
        val state = LibraryState.of(all, emptyMap(), emptyMap(), LibraryFilter())
        assertEquals(listOf(3, 1, 0, 1, 1), listOf(state.total, state.halfway, state.completed, state.unplayed, state.hidden))
        assertEquals(2, state.games.size)
        show { LibraryScreen(state, LibraryFilter(), false, UpdateState.None, {}, {}, {}, { _, _ -> }, {}, {}) }
        compose.onNodeWithContentDescription("3 juegos, 1 a medias, 0 completados, 1 sin jugar").assertExists()
        capture("contador")
    }

    @Test fun `el icono`() {
        show {
            Row {
                listOf(192, 48).forEach { size ->
                    Box(Modifier.size(size.dp).clip(CircleShape)) {
                        // El móvil recorta los bordes del icono: solo se ven 72 de los 108.
                        listOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground).forEach {
                            Image(painterResource(it), null, Modifier.fillMaxSize().scale(1.5f))
                        }
                    }
                }
            }
        }
        capture("icono")
    }

    @Test fun `escanear juegos fisicos y revisarlos antes de guardar`() {
        val found = mapOf("5030948123269" to BoxTitle("Battlefield V", "PS4"), "4006381333931" to BoxTitle("Hades", "Switch"))
        val session = ScanSession(
            CoroutineScope(Dispatchers.Unconfined), { null },
            { code -> if (code == "0711719546658") throw IOException() else found[code] },
            { listOf("Okami", "Okami HD") }, {},
        )
        var saves = 0
        var backs = 0
        lateinit var read: (String) -> Unit
        lateinit var cover: (List<TextLine>?) -> Unit
        show {
            ScanScreen(
                session, mapOf(ownedKey("Hades") to listOf("Steam", "Epic")), { saves++ }, { backs++ },
                camera = { _, onBarcode, onCover, _ -> read = onBarcode; cover = onCover },
            )
        }
        listOf("5030948123269", "4006381333931", "0711719546658", "0045496593940").forEach { code -> repeat(2) { read(code) } }
        compose.onNodeWithText("Ya lo tienes en Steam, Epic").assertExists()
        capture("escanear")

        // La portada del código desconocido.
        compose.onAllNodesWithText("Leer portada")[1].performClick()
        compose.onNodeWithText("Enfoca la portada del juego con código 0045496593940 y pulsa «Leer portada»").assertExists()
        compose.onAllNodesWithText("Leer portada")[0].performClick()
        compose.onNodeWithText("Leyendo la portada. No muevas el móvil.").assertExists()
        compose.runOnIdle { cover(listOf(TextLine("OKAMI", 90, 100), TextLine("PlayStation 2", 30, 10))) }
        compose.onNodeWithText("Okami").assertExists()
        capture("elegir-titulo")
        compose.onNodeWithText("Okami").performClick()
        compose.onNodeWithText("Guardar 3 juegos").performClick()
        assertEquals(1, saves)

        compose.onNodeWithContentDescription("Volver").performClick()
        assertEquals(0, backs)
        compose.onNodeWithText("Salir").performClick()
        assertEquals(1, backs)
    }

    @Test fun `revisar los juegos repetidos`() {
        val orwell = game("Orwell", Store.STEAM to "", metacritic = 77)
        val long = game("Orwell: Keeping an Eye on You", Store.EPIC to "")
        val hades = games.first { it.game.title == "Hades" }
        val same = SameGame(long, orwell, false, "Puede ser el mismo juego con subtítulo")
        val merge = Merge(1, hades.game.id, "Hades Deluxe Edition", "", "", "", "Solo cambia la edición o la versión")
        val done = mutableListOf<String>()
        show {
            SameGamesScreen(
                listOf(same), listOf(merge to hades), { done += "unir" }, { done += "distintos" }, { done += "separar" }, {}, {},
            )
        }
        capture("juegos-repetidos")
        listOf("Unir", "Son distintos", "Separar").forEach { compose.onNodeWithText(it).performClick() }
        assertEquals(listOf("unir", "distintos", "separar"), done)
    }

    @Test fun `a igual valoracion decide Metacritic`() {
        val sorted = LibraryFilter(sortBy = SortBy.RATING).apply(games).map { it.game.title }
        assertEquals(
            listOf("The Legend of Zelda: Breath of the Wild", "Hades", "Disco Elysium", "Celeste", "Hollow Knight", "Redfall", "Okami"),
            sorted.take(7),
        )
    }

    @Test fun `filtrar por idioma`() {
        showLibrary(dark = true)
        compose.onNodeWithText("Textos").performScrollTo().performClick()
        compose.onNodeWithText("Castellano").performClick()
        Espresso.pressBack()
        compose.onNodeWithText("Textos: castellano").assertExists()
        compose.onNode(hasText("Control") and hasClickAction()).assertExists()
        compose.onNodeWithText("Voces").performScrollTo().performClick()
        compose.onNodeWithText("Castellano").performClick()
        Espresso.pressBack()
        compose.onAllNodesWithText("Control").assertCountEquals(0)
        compose.onNode(hasText("Hades") and hasClickAction()).assertExists()
        capture("filtro-idioma")
    }

    @Test fun `el resumen de castellano`() {
        fun summary(audio: String, text: String, subtitles: String) = spanishSummary(GameLanguages(1, audio, text, subtitles))
        assertEquals("Completamente en castellano, con voces dobladas", summary("5", "5", "5"))
        assertEquals("Textos y subtítulos en castellano, sin doblar", summary("0", "0,5", "5"))
        assertEquals("Textos en castellano, sin doblar", summary("0", "5", ""))
        assertEquals("No está en castellano, pero sí en español de Latinoamérica", summary("", "0,27", ""))
        assertEquals("No está en castellano", summary("0", "0", "0"))
    }

    @Test fun `las capturas se amplian y se pasan deslizando`() {
        show { InfoSection(info) }
        compose.onNodeWithContentDescription("Captura 2 de 2").performScrollTo()
        compose.onNodeWithContentDescription("Captura 1 de 2").performScrollTo().performClick()
        compose.onNodeWithText("1 de 2").assertExists()
        compose.onNodeWithContentDescription("Captura ampliada 1 de 2").performTouchInput { swipeLeft() }
        compose.onNodeWithText("2 de 2").assertExists()
        captureDialog("captura-ampliada")
        // Ampliada con dos toques, al arrastrar se mueve la imagen y no se cambia.
        compose.onNodeWithContentDescription("Captura ampliada 2 de 2").performTouchInput { doubleClick() }
        compose.onNodeWithContentDescription("Captura ampliada 2 de 2").performTouchInput { swipeRight(centerX, centerX + 60f) }
        compose.onNodeWithText("2 de 2").assertExists()
        compose.onNodeWithContentDescription("Captura ampliada 2 de 2").performTouchInput { doubleClick() }
        compose.onNodeWithContentDescription("Captura ampliada 2 de 2").performTouchInput { swipeRight() }
        compose.onNodeWithText("1 de 2").assertExists()
        compose.onNodeWithContentDescription("Cerrar").performClick()
        compose.onNodeWithText("1 de 2").assertDoesNotExist()
    }

    @Test fun `la descripcion traducida deja ver la original`() {
        var shown by mutableStateOf(info.copy(description = "Defy the god of the dead"))
        show { InfoSection(shown) }
        compose.onNodeWithText("Se verá en castellano cuando se descargue el traductor.").assertExists()
        shown = shown.copy(descriptionEs = "Desafía al dios de los muertos")
        compose.onNodeWithText("Desafía al dios de los muertos").assertExists()
        compose.onNodeWithText("Traducido por Google").assertExists()
        compose.onNodeWithText("Ver original").performClick()
        compose.onNodeWithText("Defy the god of the dead").assertExists()
    }

    @Test fun `los tramos de duracion no se pisan`() {
        for (minutes in listOf(null, 0, 299, 300, 899, 900, 1800, 3599, 3600, 90_000)) {
            assertEquals("$minutes", 1, DurationRange.entries.count { minutes in it })
        }
        assertEquals(listOf("45 min", "2 h", "2 h ½", "3 h", "23 h"), listOf(45, 130, 150, 170, 1370).map(::formatDuration))
    }

    @Test fun `la lista de proximos`() {
        var moved: Pair<Long, Boolean>? = null
        val queue = listOf("Control", "The Witcher 3: Wild Hunt", "Okami").map { title -> games.first { it.game.title == title } }
        show { QueueScreen(queue, {}, { id, up -> moved = id to up }, {}) { HomeBar(HomeTab.QUEUE) {} } }
        compose.onNodeWithText("Unas 63 h de historia en total").assertExists()
        compose.onNodeWithContentDescription("Subir Okami").performClick()
        assertEquals(queue[2].game.id to true, moved)
        capture("proximos")
        fun first(title: String) = compose.onNodeWithText("1. $title").assertExists()
        compose.onNodeWithText("Más largos").performClick()
        first("The Witcher 3: Wild Hunt")
        compose.onNodeWithContentDescription("Subir Okami").assertDoesNotExist()
        capture("proximos-orden")
        compose.onNodeWithText("Metacritic").performClick()
        first("Okami")
        compose.onNodeWithText("Mi orden").performClick()
        first("Control")
    }

    @Test fun `la lista de deseos junta las tiendas y pone primero la mas barata`() {
        val now = System.currentTimeMillis()
        fun wish(source: WishSource, id: String, title: String, price: Int?, full: Int? = price, free: Boolean = false) =
            Wish(source, id, title, "https://$source/$id", price = price, fullPrice = full, free = free)
        val wished = WishedGame.group(
            listOf(
                wish(WishSource.STEAM, "1", "Hollow Knight: Silksong", 1999),
                wish(WishSource.STEAM, "2", "ELDEN RING", 5999),
                wish(WishSource.INSTANT_GAMING, "9", "Elden Ring Shadow Edition - PC (Steam) Europe", 3249, 5999),
                wish(WishSource.STEAM, "3", "Hades", 612, 2450),
                wish(WishSource.STEAM, "4", "Juego sin fecha", null),
            ),
            games,
        )
        var opened = ""
        show {
            WishScreen(
                wished,
                listOf(WishStatus(WishSource.STEAM, now), WishStatus(WishSource.INSTANT_GAMING, now, "Sin conexión con www.instant-gaming.com")),
                false, {}, {}, {}, { opened = it.title }, {}, emptyList(), {},
            ) { HomeBar(HomeTab.WISHES) {} }
        }
        compose.onNode(hasText("Ya lo tienes en Steam, Epic, Físico · Switch")).assertExists()
        assertEquals(4, wished.size)
        compose.onNodeWithText("Elden Ring Shadow Edition").assertExists()
        compose.onNodeWithText("−46 %").assertExists()
        compose.onNodeWithText("32,49 €").performClick()
        assertEquals("ELDEN RING", opened)
        // Plegado, pero el fallo de Instant Gaming se ve.
        compose.onNodeWithText("Importar mi lista de:").assertDoesNotExist()
        compose.onNodeWithText("Me faltan (3)").assertDoesNotExist()
        compose.onNode(hasContentDescription("Con fallos"), useUnmergedTree = true).assertExists()
        capture("deseos")
        compose.onNodeWithText("Listas y precios").performClick()
        compose.onNodeWithText("Sin conexión con www.instant-gaming.com", substring = true).assertExists()
        capture("deseos-listas")
        compose.onNodeWithText("Filtros y orden").performClick()
        compose.onNodeWithText("Importar mi lista de:").assertDoesNotExist()
        compose.onNodeWithText("Me faltan (3)").performClick()
        compose.onAllNodes(hasText("Ya lo tienes en", substring = true)).assertCountEquals(0)
        compose.onNodeWithText("Hollow Knight: Silksong").assertExists()
        compose.onNodeWithText("Ya los tengo (1)").performClick()
        compose.onNode(hasText("Ya lo tienes en", substring = true)).assertExists()
        compose.onNodeWithText("Hollow Knight: Silksong").assertDoesNotExist()
    }

    @Test fun `deseos a mano y de CeX`() {
        val wished = WishedGame.group(
            listOf(
                Wish(WishSource.STEAM, "3", "Hades", "https://steam", price = 2450),
                Wish(WishSource.CEX, "711", "Hades", "https://cex/711", price = 1800, platform = "PS4"),
                Wish(WishSource.CEX, "045", "Hades", "https://cex/045", price = 2200, platform = "Switch"),
                Wish(WishSource.MANUAL, "hades", "Hades", "https://store.steampowered.com/app/3", price = 2450),
                Wish(WishSource.MANUAL, "balatro", "Balatro", "https://store.steampowered.com/app/2379780", price = 1399),
                Wish(WishSource.MANUAL, "bloodborne", "Bloodborne", ""),
            ),
            emptyList(),
        ).associateBy { it.title }
        assertEquals(listOf("CeX · PS4", "CeX · Switch", "Steam"), wished["Hades"]!!.offers.map(WishedGame::shop))
        assertEquals(2379780L, wished["Balatro"]!!.steamAppId)
        assertEquals("hades", wished["Hades"]!!.manual?.externalId)
        val importing = mutableListOf<WishSource>()
        var detail by mutableStateOf(false)
        var removed = false
        show {
            if (detail) {
                WishGameScreen(wished["Bloodborne"]!!, WishDetails(), {}, {}, {}, { removed = true }, {}, emptyList(), {}, {}, {})
            } else {
                WishScreen(wished.values.toList(), emptyList(), false, {}, { detail = true }, { importing += it }, {}, {}, emptyList(), {}) { HomeBar(HomeTab.WISHES) {} }
            }
        }
        compose.onNodeWithText("Añadidos a mano", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Listas y precios").performClick()
        compose.onNodeWithText("Instant Gaming").performClick()
        compose.onNode(hasText("CeX") and hasClickAction()).performClick()
        assertEquals(listOf(WishSource.INSTANT_GAMING, WishSource.CEX), importing)
        capture("deseos-cex")
        compose.onNode(hasContentDescription("Añadir a mano")).performClick()
        compose.onNodeWithText("Pulsa un precio para abrir la tienda.").assertDoesNotExist()
        compose.onNodeWithText("Quitar de los añadidos a mano").assertDoesNotExist() // Solo está ahí: se borra entero.
        compose.onNode(hasContentDescription("Borrar de la lista")).performClick()
        assertEquals(false, removed)
        compose.onNodeWithText("Borrar").performClick()
        assertEquals(true, removed)
    }

    @Test fun `los deseos se filtran por lista y consola y los favoritos van primero`() {
        val wishes = listOf(
            Wish(WishSource.STEAM, "1", "Hades", "s", price = 500),
            Wish(WishSource.CEX, "2", "Hades", "c", price = 2000, platform = "Switch"),
            Wish(WishSource.CEX, "3", "Okami", "c", price = 900, platform = "Wii"),
            Wish(WishSource.CEX, "4", "Nunchuk", "c", price = 800, platform = "Wii · accesorio"),
            Wish(WishSource.INSTANT_GAMING, "5", "FC 27 - Nintendo Switch", "i", price = 4000),
            Wish(WishSource.MANUAL, "balatro", "Balatro", "https://store.steampowered.com/app/7", price = 1300),
            Wish(WishSource.MANUAL, "bloodborne", "Bloodborne", ""),
        )
        fun titles(query: WishQuery, favorites: Set<String> = emptySet()) = query.apply(WishedGame.group(wishes, games, favorites)).map { it.title }
        assertEquals(listOf("Nunchuk", "Okami", "Hades"), titles(WishQuery(sources = setOf(WishSource.CEX))))
        assertEquals(listOf("Balatro", "Bloodborne"), titles(WishQuery(sources = setOf(WishSource.MANUAL))))
        assertEquals(listOf("Hades", "Balatro"), titles(WishQuery(consoles = setOf("PC"))))
        assertEquals(listOf("Hades", "FC 27"), titles(WishQuery(consoles = setOf("Switch"))))
        assertEquals(listOf("Nunchuk", "Okami"), titles(WishQuery(consoles = setOf("Wii"))))
        // El de CeX es de Switch: Steam no lo convierte en uno de PC de CeX.
        assertEquals(emptyList<String>(), titles(WishQuery(sources = setOf(WishSource.CEX), consoles = setOf("PC"))))
        assertEquals(listOf("Okami", "Hades", "Nunchuk"), titles(WishQuery(), setOf("okami")).take(3))
        assertEquals(listOf("Hades", "Nunchuk", "Okami"), titles(WishQuery(favoritesFirst = false), setOf("okami")).take(3))
        assertEquals(listOf("Okami"), titles(WishQuery(onlyFavorites = true), setOf("okami")))

        fun onInstantGaming(title: String) = WishedGame.platforms(Wish(WishSource.INSTANT_GAMING, "1", title, ""))
        assertEquals(setOf("PC"), onInstantGaming("Elden Ring"))
        assertEquals(setOf("Xbox One", "PC"), onInstantGaming("Forza - PC / Xbox One"))
        assertEquals(setOf("Xbox Series"), onInstantGaming("Halo (Xbox Series X|S)"))

        assertEquals(listOf("Hades"), titles(WishQuery(text = " hádes ")))
        assertEquals(listOf("FC 27"), titles(WishQuery(text = "27 fc")))
        assertEquals(emptyList<String>(), titles(WishQuery(text = "zelda")))

        var favorites by mutableStateOf(setOf("okami"))
        var restored = emptyList<Wish>()
        show {
            WishScreen(
                WishedGame.group(wishes, games, favorites), emptyList(), false, {}, {}, {}, {},
                { favorites = if (it.favorite) favorites - it.key else favorites + it.key },
                listOf(Wish(WishSource.CEX, "9", "Zelda", "", platform = "Wii")), { restored = it },
            ) { HomeBar(HomeTab.WISHES) {} }
        }
        compose.onNodeWithText("Filtros y orden").performClick()
        compose.onNodeWithText("Consola").performClick()
        compose.onAllNodes(hasText("PS4")).assertCountEquals(0)
        compose.onNode(hasText("Wii") and hasClickAction()).performClick()
        androidx.test.espresso.Espresso.pressBack()
        compose.onNodeWithText("2 resultados").assertExists()
        compose.onNode(hasContentDescription("Añadir a favoritos")).performClick()
        compose.onNodeWithText("Favoritos (2)").assertExists()
        capture("deseos-filtros")
        // Los botones siguen a la vista con la lista abajo del todo, y plegados dicen que hay un filtro.
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        compose.onNodeWithText("Filtros y orden (1)").assertIsDisplayed().performClick()
        compose.onNodeWithText("Favoritos (2)").assertDoesNotExist()
        compose.onNodeWithText("Buscar en tus deseos").performTextInput("oka")
        compose.onNodeWithText("Okami").assertExists()
        compose.onNodeWithText("Nunchuk").assertDoesNotExist()
        capture("deseos-buscar")
        compose.onNode(hasContentDescription("Borrar búsqueda")).performClick()
        compose.onNodeWithText("Listas y precios").performClick()
        compose.onNodeWithText("Ver los borrados (1)").performClick()
        compose.onNodeWithText("Recuperar").performClick()
        assertEquals(listOf("Zelda"), restored.map { it.title })
    }

    @Test fun `unir y separar deseados`() {
        val wishes = listOf(
            Wish(WishSource.CEX, "1", "007: GoldenEye", "c", price = 800, platform = "Wii"),
            Wish(WishSource.MANUAL, "goldeneye 007", "GoldenEye 007", ""),
            Wish(WishSource.STEAM, "3", "Hades", "s", price = 500),
            Wish(WishSource.INSTANT_GAMING, "4", "Bond", "i", price = 900),
        )
        fun group(vararg merges: Pair<String, String>, favorites: Set<String> = emptySet()) =
            WishedGame.group(wishes, games, favorites, merges.map { WishMerge(it.first, it.second) })
        assertEquals(4, group().size)
        assertEquals(emptyList<WishedGame.Joined>(), group().flatMap { it.joined })
        // En cadena, y sin dar vueltas aunque los datos las tuvieran.
        val bond = group("007 goldeneye" to "goldeneye 007", "bond" to "007 goldeneye", favorites = setOf("bond")).first { it.joined.isNotEmpty() }
        assertEquals("GoldenEye 007", bond.title)
        assertEquals(listOf("GoldenEye 007", "007: GoldenEye", "Bond"), bond.joined.map { it.title })
        assertEquals(true, bond.favorite)
        assertEquals(listOf(800, 900), bond.offers.map { it.price })
        assertEquals("goldeneye 007", bond.manual?.externalId)
        assertEquals(4, group("a" to "b", "b" to "a", "bond" to "bond").size)
        // Si el que da nombre ya no está en ninguna lista, siguen juntos con otro nombre.
        assertEquals(3, group("bond" to "nada", "007 goldeneye" to "nada").size)

        val separated = mutableListOf<String>()
        show { WishGameScreen(bond, WishDetails(info), {}, {}, {}, {}, {}, listOf(bond), {}, { separated += it.title }, {}) }
        compose.onNodeWithText("Unir con otro deseado").performScrollTo().assertExists()
        capture("deseo-unido")
        compose.onAllNodes(hasText("Separar")).assertCountEquals(2)[1].performScrollTo().performClick()
        assertEquals(listOf("Bond"), separated)
    }

    @Test fun `escribir los juegos deseados`() {
        var added = emptyList<String>()
        show { AddWishScreen({ added = it }) {} }
        compose.onNode(hasText("Título")).performTextInput("Balatro\n\n Bloodborne ")
        capture("deseo-a-mano")
        compose.onNodeWithText("Añadir 2 juegos").performClick()
        assertEquals(listOf("Balatro", "Bloodborne"), added)
    }

    @Test fun `la ficha de un juego deseado`() {
        val wishes = listOf(
            Wish(WishSource.STEAM, "3", "Hades", "https://steam", price = 612, fullPrice = 2450),
            Wish(WishSource.INSTANT_GAMING, "4", "Hades", "https://ig", price = 899),
        )
        val hades = WishedGame.group(wishes, games).single()
        var details by mutableStateOf(WishDetails(loading = true))
        val done = mutableListOf<String>()
        show { WishGameScreen(hades, details, { done += "otra vez" }, { done += it }, { done += "ficha $it" }, {}, {}, listOf(hades), {}, {}, {}) }
        compose.onNodeWithText("Buscando información…").assertExists()
        details = WishDetails(error = "Sin conexión")
        compose.onNodeWithText("Reintentar").performScrollTo().performClick()
        details = WishDetails(info, 93, duration = Duration(1380, 2100, 5520))
        compose.onNodeWithText("Sobre el juego").assertExists()
        compose.onNodeWithText("8,99 €").performScrollTo().performClick()
        compose.onNodeWithText("Ya lo tienes").performScrollTo().performClick()
        assertEquals(listOf("otra vez", "https://ig", "ficha ${hades.owned!!.game.id}"), done)
        capture("ficha-deseo")
    }

    @Test fun `antes de importar se ve lo que se ha leido`() {
        var imported = emptyList<Wish>()
        val wishes = listOf(
            Wish(WishSource.INSTANT_GAMING, "50", "FC 27", "", price = 4000),
            Wish(WishSource.INSTANT_GAMING, "9", "Elden Ring", "", price = 3249),
        )
        var kept = false
        show { ImportDialog(wishes + Wish(WishSource.INSTANT_GAMING, "8", "Borrado", ""), 3, setOf("8"), { chosen, keep -> imported = chosen; kept = keep }) {} }
        compose.onNodeWithText("Elden Ring · 32,49 €").assertExists()
        compose.onNodeWithText("FC 27 · 40,00 €").performClick()
        compose.onNodeWithText("Conservar también los 3 que importaste antes").performClick()
        captureDialog("importar")
        compose.onNodeWithText("Importar 1").performClick()
        assertEquals(listOf("Elden Ring"), imported.map { it.title })
        assertEquals(true, kept)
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
                total = all.size,
                hidden = all.count { it.game.hidden },
            )
            LibraryScreen(
                state, filter, false, UpdateState.None, {}, { filter = it(filter) }, {},
                { ids, hidden -> all = all.map { if (it.game.id in ids) it.copy(game = it.game.copy(hidden = hidden)) else it } },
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

    @Test fun `seleccionar varios juegos y ocultarlos a la vez`() {
        var all by mutableStateOf(games)
        var filter by mutableStateOf(LibraryFilter())
        val opened = mutableListOf<Long>()
        val queued = mutableListOf<Pair<List<Long>, Boolean>>()
        show {
            LibraryScreen(
                LibraryState(false, filter.apply(all), total = all.size, all = all), filter, false, UpdateState.None, {}, { filter = it(filter) },
                { opened += it },
                { ids, hidden -> all = all.map { if (it.game.id in ids) it.copy(game = it.game.copy(hidden = hidden)) else it } },
                {}, {},
                onQueue = { ids, on -> queued += ids to on },
                bottomBar = { HomeBar(HomeTab.LIBRARY) {} },
            )
        }
        fun card(title: String) = compose.onNode(hasText(title) and hasClickAction())
        card("Hades").performTouchInput { longClick() }
        compose.onNodeWithText("1 seleccionado").assertExists()
        card("Celeste").performClick()
        card("Control").performClick()
        capture("seleccion")
        assertEquals(emptyList<Long>(), opened)

        // La selección sigue aunque se busque otra cosa.
        compose.onNodeWithText("Buscar en tus bibliotecas").performTextInput("okami")
        card("Okami").performClick()
        compose.onNodeWithText("4 seleccionados").assertExists()
        card("Okami").performClick()
        compose.onNodeWithContentDescription("Borrar búsqueda").performClick()
        compose.onNodeWithText("Ocultar").performClick()
        assertEquals(setOf("Hades", "Celeste", "Control"), all.filter { it.game.hidden }.map { it.game.title }.toSet())
        compose.onNodeWithText("3 juegos ocultos").assertExists()
        compose.onNodeWithText("Deshacer").performClick()
        compose.runOnIdle { assertEquals(0, all.count { it.game.hidden }) }

        // «Control» ya estaba en próximos: solo se añade el otro.
        card("Control").performTouchInput { longClick() }
        card("Hades").performClick()
        compose.onNodeWithText("Añadir a próximos").performClick()
        assertEquals(listOf(listOf(all.first { it.game.title == "Hades" }.game.id) to true), queued)

        card("Hades").performTouchInput { longClick() }
        compose.onNodeWithText("Seleccionar todos").performClick()
        compose.onNodeWithText("${games.size} seleccionados").assertExists()
        compose.onNodeWithContentDescription("Dejar de seleccionar").performClick()
        card("Hades").performClick()
        assertEquals(1, opened.size)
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
        compose.onNodeWithText("Descargando información: 312 de 1503").assertExists()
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
        var chosen = emptyList<Set<Language>>()
        var spoken by mutableStateOf(languages[4])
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
            override fun setFavorite(favorite: Boolean) = Unit
            override fun setQueued(queued: Boolean) = Unit
            override fun setLanguages(audio: Set<Language>, text: Set<Language>, subtitles: Set<Language>) {
                chosen = listOf(audio, text, subtitles)
            }
            override fun rename(title: String) = Unit
            override fun mergeInto(other: Long) = Unit
            override fun split(copy: Copy) = Unit
            override fun deleteCopy(copy: Copy) = Unit
            override fun deleteGame() = Unit
        }
        val hades = games.first { it.game.title == "Hades" }
        val merges = listOf(
            Merge(1, hades.game.id, "Hades: Edición física", "", "", hades.copies.last().id.toString()),
            Merge(3, hades.game.id, "Hades Deluxe Edition", "", "", hades.copies[1].id.toString(), "Solo cambia la edición o la versión"),
            Merge(2, hades.game.id, "Ya separado", "", "", "9999"),
        )
        show { GameScreen(hades, info, spoken, emptyList(), merges, actions) {} }
        compose.onNodeWithText("Lo tienes en 3 bibliotecas").assertExists()
        capture("ficha")
        compose.onNodeWithText("Ver en Steam").performScrollTo()
        capture("ficha-info")
        compose.onNodeWithText("Tu partida").performScrollTo()
        compose.onNodeWithContentDescription("3 estrellas").performClick()
        assertEquals(3, rated)
        compose.onNodeWithContentDescription("5 estrellas").performClick()
        assertEquals(0, rated)

        spoken = GameLanguages(4, audio = "0", text = "0,5", source = "GOG")
        compose.onNodeWithText("Textos y subtítulos en castellano, sin doblar").assertExists()
        compose.onNodeWithText("Según GOG. En otras tiendas puede cambiar.").performScrollTo()
        capture("ficha-idiomas-gog")
        spoken = GameLanguages(4, audio = "10,2", text = "2,0,27,1,5", subtitles = "0,2")
        compose.onNodeWithText("Francés, Japonés").assertExists() // No hay ninguno de los que interesan.
        compose.onNodeWithText("Castellano, Español de Latinoamérica, Inglés").assertExists()
        spoken = GameLanguages(4, text = "0,5", source = "Nintendo")
        compose.onNodeWithText("En castellano, aunque no se sabe si las voces también").assertExists()
        spoken = null
        compose.onNodeWithText("Poner idiomas").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Voces: Alemán").assertDoesNotExist()
        compose.onNodeWithContentDescription("Voces: Castellano").performClick()
        compose.onNodeWithContentDescription("Textos: Castellano").performClick()
        compose.onNodeWithContentDescription("Textos: Inglés").performClick()
        compose.onNodeWithContentDescription("Textos: Inglés").performClick()
        captureDialog("poner-idiomas")
        compose.onNodeWithText("Ver más idiomas").performClick()
        compose.onNodeWithContentDescription("Voces: Alemán").assertExists()
        compose.onNodeWithText("Guardar").performClick()
        assertEquals(listOf(setOf(Language.SPANISH), setOf(Language.SPANISH), emptySet()), chosen)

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
        compose.onNodeWithText("Añadir 2 juegos").performScrollTo().performClick()
        assertEquals(listOf("Okami", "Ico"), added)
    }

    @Test fun `cuentas con una sesion caducada`() {
        val accounts = listOf(
            Account(Store.STEAM, "Daniel", System.currentTimeMillis() - 86_400_000, "La sesión de Steam ha caducado", true),
            Account(Store.EPIC, "Daniel", System.currentTimeMillis() - 600_000),
        )
        show {
            AccountsScreen(accounts, mapOf(Store.STEAM to 214, Store.EPIC to 131), InfoProgress(258, 345, InfoWork.Queued), mapOf("Wikipedia" to "error 403"), false, {}, {}, {}, {}, {}, {}, missing = 57) { HomeBar(HomeTab.ACCOUNTS) {} }
        }
        compose.onNodeWithText("Renovar").assertExists()
        capture("cuentas")
    }
}
