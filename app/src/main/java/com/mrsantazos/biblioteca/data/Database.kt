package com.mrsantazos.biblioteca.data

import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {
    @Transaction
    @Query("SELECT * FROM games")
    fun observeGames(): Flow<List<GameWithCopies>>

    @Transaction
    @Query("SELECT * FROM games WHERE id = :id")
    fun observeGame(id: Long): Flow<GameWithCopies?>

    @Transaction
    @Query("SELECT * FROM games WHERE id = :id")
    suspend fun game(id: Long): GameWithCopies?

    @Query("SELECT * FROM games WHERE normalizedTitle = :normalized ORDER BY id LIMIT 1")
    suspend fun findByTitle(normalized: String): Game?

    @Query("SELECT * FROM games WHERE infoCheckedAt IS NULL AND hidden = 0 ORDER BY id LIMIT 1")
    suspend fun nextWithoutInfo(): Game?

    @Query("SELECT COUNT(*) FROM games WHERE infoCheckedAt IS NULL AND hidden = 0")
    fun observePendingInfo(): Flow<Int>

    @Query(
        "UPDATE games SET infoCheckedAt = NULL, " +
            "metacriticCheckedAt = CASE WHEN metacritic IS NULL THEN NULL ELSE metacriticCheckedAt END " +
            "WHERE metacritic IS NULL OR id NOT IN (SELECT gameId FROM game_info)",
    )
    suspend fun retryMissingInfo()

    @Query("SELECT * FROM game_info WHERE gameId = :id")
    fun observeInfo(id: Long): Flow<GameInfo?>

    @Upsert suspend fun save(info: GameInfo)

    /** No pisa una nota que el usuario haya escrito mientras se buscaba. */
    @Query(
        "UPDATE games SET metacritic = CASE WHEN metacriticCheckedAt IS NULL THEN :score ELSE metacritic END, " +
            "metacriticCheckedAt = COALESCE(metacriticCheckedAt, :now), " +
            "steamAppId = COALESCE(steamAppId, :steamAppId), coverUrl = COALESCE(:coverUrl, coverUrl), " +
            "infoCheckedAt = :now WHERE id = :id",
    )
    suspend fun setFound(id: Long, score: Int?, steamAppId: Long?, coverUrl: String?, now: Long)

    @Query("SELECT * FROM copies WHERE store = :store")
    suspend fun copies(store: Store): List<Copy>

    @Query("SELECT * FROM copies WHERE id = :id")
    suspend fun copy(id: Long): Copy?

    @Query("SELECT COUNT(*) FROM copies WHERE gameId = :gameId")
    suspend fun copyCount(gameId: Long): Int

    @Query("UPDATE copies SET gameId = :to WHERE gameId = :from")
    suspend fun moveCopies(from: Long, to: Long)

    @Insert suspend fun insert(game: Game): Long
    @Insert suspend fun insert(copy: Copy): Long
    @Update suspend fun update(game: Game)
    @Update suspend fun update(copy: Copy)

    @Query("DELETE FROM games WHERE id = :id")
    suspend fun deleteGame(id: Long)

    @Query("DELETE FROM copies WHERE id = :id")
    suspend fun deleteCopy(id: Long)

    @Query("SELECT * FROM accounts")
    fun observeAccounts(): Flow<List<Account>>

    @Query("SELECT * FROM accounts")
    suspend fun accounts(): List<Account>

    @Query("SELECT * FROM accounts WHERE store = :store")
    suspend fun account(store: Store): Account?

    @Upsert suspend fun save(account: Account)

    @Query("DELETE FROM accounts WHERE store = :store")
    suspend fun deleteAccount(store: Store)
}

@Database(
    entities = [Game::class, Copy::class, Account::class, GameInfo::class],
    version = 2,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class BibliotecaDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao
}
