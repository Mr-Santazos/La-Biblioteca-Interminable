package com.mrsantazos.biblioteca

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToIndex
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Arranca la aplicación entera, con su base de datos y su navegación. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "es-w393dp-h852dp-xxhdpi")
class AppFlowTest {
    // Robolectric no ejecuta el inicializador de WorkManager; tiene que estar listo antes que la actividad.
    @get:Rule(order = 0) val workManager = object : ExternalResource() {
        override fun before() = WorkManagerTestInitHelper.initializeTestWorkManager(getApplicationContext())
    }

    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Test fun `al volver de un deseado la lista sigue por donde iba`() {
        val app = getApplicationContext<BibliotecaApp>()
        runBlocking { app.container.repository.addWishes((10..60).map { "Juego $it" }) }
        compose.waitUntilAtLeastOneExists(hasText("Deseos"), 10_000)
        compose.onNodeWithText("Deseos").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Juego 10"), 10_000)
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(40)
        compose.onNodeWithText("Juego 50").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Precio"), 10_000)
        compose.onNodeWithContentDescription("Volver").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Lista de deseos"), 10_000)
        compose.waitForIdle()
        compose.onNodeWithText("Juego 50").assertIsDisplayed()
        compose.onNodeWithText("Juego 10").assertDoesNotExist()
    }

    @Test fun `alta de un juego fisico y completarlo`() {
        compose.waitUntilAtLeastOneExists(hasText("Añadir un juego"), 10_000)
        compose.onNodeWithText("Añadir un juego").performClick()
        compose.onNodeWithText("Título").performTextInput("Okami")
        compose.onNodeWithText("PS2").performScrollTo().performClick()
        compose.onNodeWithText("Añadir").performScrollTo().performClick()

        compose.waitUntilAtLeastOneExists(hasText("Físico · PS2"), 10_000)
        compose.onNodeWithText("Completado").performClick()
        compose.onNodeWithContentDescription("Volver").performClick()
        compose.waitUntilAtLeastOneExists(hasContentDescription("1 juego, 0 a medias, 1 completado, 0 sin jugar"), 10_000)

        compose.onNodeWithText("Cuentas").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Buscar la información que falta"), 10_000)

        // Abrir la web de una tienda crea todas las conexiones y el navegador integrado.
        compose.onAllNodesWithText("Enlazar")[3].performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText("Enlazar Ubisoft"), 10_000)
    }
}
