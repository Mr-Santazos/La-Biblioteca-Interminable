package com.mrsantazos.biblioteca

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mrsantazos.biblioteca.data.Barcode
import com.mrsantazos.biblioteca.data.BibliotecaDatabase
import com.mrsantazos.biblioteca.data.LibraryRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** Crea la base de datos con un esquema anterior. */
    private fun createOld(name: String, version: Int) {
        val schema = Json.parseToJsonElement(File("schemas/${BibliotecaDatabase::class.java.name}/$version.json").readText())
            .jsonObject["database"]!!.jsonObject
        val file = context.getDatabasePath(name).apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            for (entity in schema["entities"]!!.jsonArray.map { it.jsonObject }) {
                val table = entity["tableName"]!!.jsonPrimitive.content
                val indices = entity["indices"]?.jsonArray.orEmpty().map { it.jsonObject }
                (listOf(entity) + indices).forEach {
                    db.execSQL(it["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            schema["setupQueries"]!!.jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            db.execSQL(
                "INSERT INTO games (id, title, normalizedTitle, played, completed, rating, metacritic, " +
                    "metacriticCheckedAt, notes, hidden) VALUES (1, 'Okami', 'okami', 1, 1, 5, 93, 1, 'Joya', 0)",
            )
            db.execSQL(
                "INSERT INTO copies (gameId, store, externalId, title, platform, playtimeMinutes, manual) " +
                    "VALUES (1, 'PHYSICAL', 'manual:1', 'Okami', 'PS2', 0, 1)",
            )
            db.version = version
        }
    }

    private fun check(version: Int) = runBlocking {
        createOld("old$version.db", version)
        val db = Room.databaseBuilder(context, BibliotecaDatabase::class.java, "old$version.db").build()
        val repository = LibraryRepository(db)
        val item = repository.games.first().single()
        assertEquals("Okami", item.game.title)
        assertEquals(5, item.game.rating)
        assertEquals("Joya", item.game.notes)
        assertEquals("Físico · PS2", item.libraries.single())
        assertEquals(1L, repository.nextWithoutInfo()?.id) // La ficha se busca después.
        repository.remember(Barcode("5030948123269", "Battlefield V", "PS4"))
        assertEquals("Battlefield V", repository.barcode("5030948123269")?.title)
        db.close()
    }

    @Test fun `actualizar desde la 0_1_0 conserva los datos`() = check(1)

    @Test fun `actualizar desde la 0_2_6 conserva los datos`() = check(2)

    @Test fun `actualizar desde la 0_2_12 conserva los datos`() = check(3)

    @Test fun `actualizar desde la 0_3_0 conserva los datos`() = check(4)

    @Test fun `actualizar desde la 0_3_1 conserva los datos`() = check(5)

    @Test fun `actualizar desde la 0_4_4 conserva los datos`() = check(6)

    @Test fun `actualizar desde la 0_13_0 conserva los datos`() = check(11)

    @Test fun `actualizar desde la 0_12_2 conserva los datos`() = check(10)

    @Test fun `actualizar desde la 0_11_0 conserva los datos`() = check(9)

    @Test fun `actualizar desde la 0_5_0 conserva los datos`() = check(7)

    @Test fun `actualizar desde la 0_9_1 conserva los datos`() = check(8)
}
