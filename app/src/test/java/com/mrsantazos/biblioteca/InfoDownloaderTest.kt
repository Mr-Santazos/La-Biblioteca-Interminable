package com.mrsantazos.biblioteca

import android.app.Notification
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.mrsantazos.biblioteca.data.BibliotecaDatabase
import com.mrsantazos.biblioteca.data.InfoCount
import com.mrsantazos.biblioteca.data.LibraryRepository
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.stores.HttpStatusException
import com.mrsantazos.biblioteca.sync.InfoDownloader
import com.mrsantazos.biblioteca.sync.InfoDownloader.Outcome
import com.mrsantazos.biblioteca.sync.InfoWork
import com.mrsantazos.biblioteca.sync.InfoWorker
import com.mrsantazos.biblioteca.sync.WorkScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class InfoDownloaderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, BibliotecaDatabase::class.java).build()
    private val repository = LibraryRepository(db)
    private val asked = mutableListOf<String>()
    private val pauses = mutableListOf<Long>()

    @After fun close() = db.close()

    private suspend fun add(vararg titles: String) = titles.forEach { repository.addManual(it, Store.PHYSICAL, "PS2") }
    private suspend fun count(): InfoCount = repository.infoCount.first()

    /** @param answer lanza la excepción que toque; si no, la ficha no existe. */
    private fun downloader(answer: (String) -> Unit) = InfoDownloader(
        repository,
        { title, _ -> asked += title; answer(title); null },
        { "https://img/$it.jpg" },
        { true },
        { pauses += it },
    )

    @Test fun `descarga todo y avisa de cada juego`() = runBlocking {
        add("Uno", "Otro")
        assertEquals(InfoCount(2, 2), count())
        val seen = mutableListOf<String>()
        assertEquals(Outcome.DONE, downloader {}.run({ false }) { title, _ -> seen += title })
        assertEquals(listOf("Uno", "Otro"), seen)
        assertEquals(InfoCount(2, 0), count())
        assertEquals("https://img/Uno.jpg", repository.games.first().first { it.game.title == "Uno" }.game.coverUrl)
    }

    @Test fun `un juego que falla no detiene a los demas y acaba descartado`() = runBlocking {
        add("Malo", "Uno", "Otro")
        val outcome = downloader { if (it == "Malo") throw HttpStatusException(500, "x") }.run({ false }) { _, _ -> }
        assertEquals(Outcome.DONE, outcome)
        assertEquals(listOf("Malo", "Uno", "Otro", "Malo"), asked)
        assertEquals(0, count().pending)
    }

    @Test fun `sin conexion para pronto y no da nada por perdido`() = runBlocking {
        add("A1", "B1", "C1", "D1", "E1")
        assertEquals(Outcome.STUCK, downloader { throw IOException() }.run({ false }) { _, _ -> })
        assertEquals(3, asked.size)
        assertEquals(5, count().pending)
    }

    @Test fun `si Steam pide esperar se espera y se sigue con el mismo juego`() = runBlocking {
        add("Uno")
        val waits = mutableListOf<Boolean>()
        val outcome = downloader { if (asked.size == 1) throw HttpStatusException(429, "x") }
            .run({ false }) { _, waiting -> waits += waiting }
        assertEquals(Outcome.DONE, outcome)
        assertEquals(listOf(false, true, false), waits)
        assertEquals(60_000L, pauses.first())
        assertEquals(Outcome.DONE, downloader {}.run({ false }) { _, _ -> })
    }

    @Test fun `si Steam no deja de pedir esperas se para`() = runBlocking {
        add("Uno")
        assertEquals(Outcome.STUCK, downloader { throw HttpStatusException(429, "x") }.run({ false }) { _, _ -> })
        assertEquals(1, count().pending)
    }

    @Test fun `al acabarse el tiempo pide seguir`() = runBlocking {
        add("Uno", "Otro")
        assertEquals(Outcome.MORE, downloader {}.run({ asked.size == 1 }) { _, _ -> })
        assertEquals(1, count().pending)
    }

    @Test fun `el trabajo termina bien si no hay nada y reanudar reemplaza al que espera`() = runBlocking {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val worker = TestListenableWorkerBuilder<InfoWorker>(context).build()
        assertEquals(ListenableWorker.Result.success(), worker.doWork())
        val title = worker.getForegroundInfo().notification.extras.getString(Notification.EXTRA_TITLE)
        assertEquals("Descargando carátulas: 0 de 0", title)
        val scheduler = WorkScheduler(context)
        scheduler.fetchInfo()
        assertEquals(InfoWork.Queued, scheduler.infoWork.first { it != InfoWork.Stopped })
    }
}
