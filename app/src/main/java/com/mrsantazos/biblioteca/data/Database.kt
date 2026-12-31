package com.mrsantazos.biblioteca.data

import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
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

    @Query(
        "SELECT * FROM games WHERE (infoCheckedAt IS NULL OR coverCheckedAt IS NULL OR durationCheckedAt IS NULL) AND hidden = 0 " +
            "AND id > :after ORDER BY id LIMIT 1",
    )
    suspend fun nextWithoutInfo(after: Long): Game?

    @Query(
        "SELECT COUNT(*) AS total, COUNT(CASE WHEN infoCheckedAt IS NULL OR coverCheckedAt IS NULL " +
            "OR durationCheckedAt IS NULL THEN 1 END) AS pending FROM games WHERE hidden = 0",
    )
    fun observeInfoCount(): Flow<InfoCount>

    @Query(
        "UPDATE games SET infoCheckedAt = NULL, " +
            "metacriticCheckedAt = CASE WHEN metacritic IS NULL THEN NULL ELSE metacriticCheckedAt END " +
            "WHERE metacritic IS NULL OR id NOT IN (SELECT gameId FROM game_info)",
    )
    suspend fun retryMissingInfo()

    @Query("UPDATE games SET durationCheckedAt = NULL WHERE durationMain IS NULL")
    suspend fun retryMissingDurations()

    @Query(
        "UPDATE games SET durationMain = COALESCE(:main, durationMain), durationExtra = COALESCE(:extra, durationExtra), " +
            "durationFull = COALESCE(:full, durationFull), durationCheckedAt = :now WHERE id = :id",
    )
    suspend fun setDuration(id: Long, main: Int?, extra: Int?, full: Int?, now: Long)

    @Query("SELECT * FROM games WHERE queuePosition IS NOT NULL ORDER BY queuePosition, id")
    suspend fun queue(): List<Game>

    @Query("UPDATE games SET queuePosition = :position WHERE id = :id")
    suspend fun setQueuePosition(id: Long, position: Int?)

    @Query("SELECT * FROM wishes WHERE removed = 0")
    fun observeWishes(): Flow<List<Wish>>

    @Query("SELECT * FROM wishes WHERE removed = 1")
    fun observeRemovedWishes(): Flow<List<Wish>>

    @Query("SELECT * FROM wishes WHERE source = :source AND removed = :removed")
    suspend fun wishes(source: WishSource, removed: Boolean = false): List<Wish>

    @Query("DELETE FROM wishes WHERE source = :source")
    suspend fun deleteWishes(source: WishSource)

    @Query("UPDATE wishes SET removed = :removed WHERE source = :source AND externalId = :externalId")
    suspend fun setWishRemoved(source: WishSource, externalId: String, removed: Boolean)

    @Query("SELECT * FROM wishes")
    suspend fun everyWish(): List<Wish>

    @Query("SELECT title FROM favorite_wishes")
    suspend fun favoriteWishes(): List<String>

    @Query("SELECT * FROM wish_merges")
    suspend fun wishMerges(): List<WishMerge>

    @Query("SELECT title FROM favorite_wishes")
    fun observeFavoriteWishes(): Flow<List<String>>

    @Upsert suspend fun save(favorite: FavoriteWish)

    @Delete suspend fun delete(favorite: FavoriteWish)

    @Query("SELECT * FROM wish_merges")
    fun observeWishMerges(): Flow<List<WishMerge>>

    @Upsert suspend fun save(merge: WishMerge)

    @Query("DELETE FROM wish_merges WHERE title = :title")
    suspend fun deleteWishMerge(title: String)

    @Upsert suspend fun saveWishes(wishes: List<Wish>)

    @Query("SELECT * FROM wish_status")
    fun observeWishStatus(): Flow<List<WishStatus>>

    @Query("SELECT * FROM wish_status WHERE source = :source")
    suspend fun wishStatus(source: WishSource): WishStatus?

    @Upsert suspend fun save(status: WishStatus)

    /** Repasar las que ya están descargadas no cuesta nada. */
    @Query("UPDATE games SET coverCheckedAt = NULL")
    suspend fun recheckCovers()

    @Query("UPDATE games SET infoCheckedAt = NULL WHERE id NOT IN (SELECT gameId FROM game_info)")
    suspend fun retryGamesWithoutInfo()

    @Query("UPDATE games SET coverCheckedAt = NULL WHERE coverUrl IS NULL OR coverUrl LIKE '%.wikimedia.org/%'")
    suspend fun recheckWikipediaCovers()

    @Query("UPDATE games SET coverUrl = COALESCE(:coverUrl, coverUrl), coverCheckedAt = :now WHERE id = :id AND NOT coverChosen")
    suspend fun setCheckedCover(id: Long, coverUrl: String?, now: Long)

    @Query("UPDATE games SET coverCheckedAt = :now WHERE id = :id")
    suspend fun setCoverChecked(id: Long, now: Long)

    @Query("UPDATE games SET coverUrl = :coverUrl, coverCheckedAt = NULL WHERE id = :id AND coverUrl IS NULL")
    suspend fun fillCover(id: Long, coverUrl: String)

    @Query("SELECT * FROM game_info WHERE gameId = :id")
    fun observeInfo(id: Long): Flow<GameInfo?>

    @Query("SELECT gameId, genres FROM game_info WHERE genres != ''")
    fun observeGenres(): Flow<List<GameGenres>>

    @Query("SELECT gameId FROM game_info")
    fun observeGamesWithInfo(): Flow<List<Long>>

    @Upsert suspend fun save(info: GameInfo)

    @Query("SELECT * FROM game_info WHERE descriptionEs = '' AND description != ''")
    suspend fun untranslated(): List<GameInfo>

    /** Solo si la descripción sigue siendo la que se tradujo. */
    @Query("UPDATE game_info SET descriptionEs = :spanish WHERE gameId = :id AND description = :original")
    suspend fun setSpanish(id: Long, original: String, spanish: String)

    @Query("SELECT * FROM game_languages")
    fun observeLanguages(): Flow<List<GameLanguages>>

    @Query("SELECT id AS gameId, steamAppId FROM games WHERE steamAppId IS NOT NULL AND id NOT IN (SELECT gameId FROM game_languages)")
    suspend fun withoutLanguages(): List<GameOnSteam>

    /** Los que ya tienen ficha y no están en Steam, o Steam no dice sus idiomas, y falta buscarlos en alguna de las [stores]. */
    @Query(
        "SELECT games.* FROM games LEFT JOIN game_languages ON gameId = id WHERE hidden = 0 AND infoCheckedAt IS NOT NULL AND " +
            "CASE WHEN gameId IS NULL THEN steamAppId IS NULL " +
            "ELSE audio = '' AND text = '' AND subtitles = '' AND searched != :stores END ORDER BY id",
    )
    suspend fun withoutStoreLanguages(stores: String): List<Game>

    @Query("SELECT * FROM game_languages WHERE gameId = :id")
    suspend fun languages(id: Long): GameLanguages?

    @Upsert suspend fun save(languages: GameLanguages)

    @Query("DELETE FROM game_languages WHERE gameId = :id")
    suspend fun deleteLanguages(id: Long)

    @Query("DELETE FROM game_languages WHERE audio = '' AND text = '' AND subtitles = ''")
    suspend fun retryMissingLanguages()

    /** No pisa una nota que el usuario haya escrito mientras se buscaba. */
    @Query(
        "UPDATE games SET metacritic = CASE WHEN metacriticCheckedAt IS NULL THEN :score ELSE metacritic END, " +
            "metacriticCheckedAt = COALESCE(metacriticCheckedAt, :now), " +
            "steamAppId = COALESCE(steamAppId, :steamAppId), " +
            "coverUrl = CASE WHEN coverChosen THEN coverUrl ELSE COALESCE(:coverUrl, coverUrl) END, " +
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

    @Insert suspend fun insert(merge: Merge): Long

    @Query("SELECT * FROM merges WHERE reason != '' ORDER BY id DESC")
    fun observeAutomaticMerges(): Flow<List<Merge>>

    @Query("SELECT * FROM kept_apart")
    fun observeKeptApart(): Flow<List<KeptApart>>

    @Upsert suspend fun saveKeptApart(pairs: List<KeptApart>)

    @Query("UPDATE OR IGNORE game_info SET gameId = :to WHERE gameId = :from")
    suspend fun moveInfo(from: Long, to: Long)

    @Query("SELECT * FROM merges WHERE intoId = :gameId ORDER BY id")
    fun observeMerges(gameId: Long): Flow<List<Merge>>

    @Query("SELECT * FROM merges WHERE id = :id")
    suspend fun merge(id: Long): Merge?

    @Query("DELETE FROM merges WHERE id = :id")
    suspend fun deleteMerge(id: Long)

    @Query("SELECT * FROM accounts")
    fun observeAccounts(): Flow<List<Account>>

    @Query("SELECT * FROM accounts")
    suspend fun accounts(): List<Account>

    @Query("SELECT * FROM accounts WHERE store = :store")
    suspend fun account(store: Store): Account?

    @Upsert suspend fun save(account: Account)

    @Upsert suspend fun save(barcode: Barcode)

    @Query("SELECT * FROM barcodes WHERE code = :code")
    suspend fun barcode(code: String): Barcode?

    @Query("DELETE FROM accounts WHERE store = :store")
    suspend fun deleteAccount(store: Store)
}

@Database(
    entities = [Game::class, Copy::class, Account::class, GameInfo::class, Merge::class, Wish::class, WishStatus::class, KeptApart::class, GameLanguages::class, Barcode::class, FavoriteWish::class, WishMerge::class],
    version = 12,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
        AutoMigration(from = 10, to = 11),
        AutoMigration(from = 11, to = 12),
    ],
)
abstract class BibliotecaDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao
}
