package com.mrsantazos.biblioteca.data

import androidx.room.withTransaction
import com.mrsantazos.biblioteca.info.FoundInfo
import com.mrsantazos.biblioteca.stores.StoreLibrary
import java.util.UUID

class LibraryRepository(private val db: BibliotecaDatabase) {
    private val dao = db.dao()

    val games = dao.observeGames()
    val accounts = dao.observeAccounts()
    val pendingInfo = dao.observePendingInfo()

    fun game(id: Long) = dao.observeGame(id)
    fun info(id: Long) = dao.observeInfo(id)

    /** Vuelca la biblioteca de una tienda, uniendo cada juego con los que ya existan. */
    suspend fun applySync(store: Store, library: StoreLibrary) = db.withTransaction {
        val existing = dao.copies(store).filterNot { it.manual }.associateBy { it.externalId }

        for (external in library.games) {
            val current = existing[external.externalId]
            val playtime = external.playtimeMinutes ?: current?.playtimeMinutes ?: 0
            val gameId: Long
            if (current != null) {
                gameId = current.gameId
                dao.update(current.copy(title = external.title, playtimeMinutes = playtime))
            } else {
                gameId = findOrCreateGame(external.title, external.coverUrl, external.steamAppId)
                dao.insert(
                    Copy(
                        gameId = gameId,
                        store = store,
                        externalId = external.externalId,
                        title = external.title,
                        playtimeMinutes = playtime,
                    ),
                )
            }
            // Solo se marca al estrenarlo: si el usuario lo desmarca después, se respeta.
            if (playtime > 0 && (current?.playtimeMinutes ?: 0) == 0) {
                dao.game(gameId)?.game?.takeIf { !it.played }?.let { dao.update(it.copy(played = true)) }
            }
        }

        existing.values.filter { it.externalId !in library.ownedIds }.forEach { removeCopy(it) }
    }

    suspend fun knownIds(store: Store): Set<String> =
        dao.copies(store).filterNot { it.manual }.mapTo(HashSet()) { it.externalId }

    suspend fun addManual(title: String, store: Store, platform: String): Long = db.withTransaction {
        val gameId = findOrCreateGame(title.trim(), null, null)
        val alreadyThere = dao.game(gameId)!!.copies.any { it.store == store && it.platform == platform.trim() }
        if (!alreadyThere) {
            dao.insert(
                Copy(
                    gameId = gameId,
                    store = store,
                    externalId = "manual:${UUID.randomUUID()}",
                    title = title.trim(),
                    platform = platform.trim(),
                    manual = true,
                ),
            )
        }
        gameId
    }

    private suspend fun findOrCreateGame(title: String, coverUrl: String?, steamAppId: Long?): Long {
        val normalized = TitleNormalizer.normalize(title)
        val found = dao.findByTitle(normalized)
            ?: return dao.insert(
                Game(title = title, normalizedTitle = normalized, coverUrl = coverUrl, steamAppId = steamAppId),
            )
        if (found.coverUrl == null && coverUrl != null || found.steamAppId == null && steamAppId != null) {
            dao.update(
                found.copy(coverUrl = found.coverUrl ?: coverUrl, steamAppId = found.steamAppId ?: steamAppId),
            )
        }
        return found.id
    }

    private suspend fun edit(id: Long, change: (Game) -> Game) = db.withTransaction {
        dao.game(id)?.game?.let { dao.update(change(it)) }
    }

    suspend fun setPlayed(id: Long, played: Boolean) =
        edit(id) { it.copy(played = played, completed = it.completed && played) }

    suspend fun setCompleted(id: Long, completed: Boolean) =
        edit(id) { it.copy(completed = completed, played = it.played || completed) }

    suspend fun setRating(id: Long, rating: Int) = edit(id) { it.copy(rating = rating.coerceIn(0, 5)) }

    suspend fun setNotes(id: Long, notes: String) = edit(id) { it.copy(notes = notes) }

    suspend fun setHidden(id: Long, hidden: Boolean) = edit(id) { it.copy(hidden = hidden) }

    suspend fun setMetacritic(id: Long, score: Int?) =
        edit(id) { it.copy(metacritic = score, metacriticCheckedAt = System.currentTimeMillis()) }

    /** Con otro título puede ser otro juego para los buscadores, así que se vuelve a consultar la ficha. */
    suspend fun rename(id: Long, title: String) = edit(id) {
        it.copy(title = title.trim(), normalizedTitle = TitleNormalizer.normalize(title), infoCheckedAt = null)
    }

    /** Une [from] dentro de [into] sin perder valoraciones ni notas. */
    suspend fun merge(from: Long, into: Long) = db.withTransaction {
        if (from == into) return@withTransaction
        val a = dao.game(from)?.game ?: return@withTransaction
        val b = dao.game(into)?.game ?: return@withTransaction
        dao.update(
            b.copy(
                coverUrl = b.coverUrl ?: a.coverUrl,
                steamAppId = b.steamAppId ?: a.steamAppId,
                played = a.played || b.played,
                completed = a.completed || b.completed,
                rating = if (b.rating > 0) b.rating else a.rating,
                metacritic = b.metacritic ?: a.metacritic,
                notes = listOf(b.notes, a.notes).filter { it.isNotBlank() }.distinct().joinToString("\n\n"),
            ),
        )
        dao.moveCopies(from, into)
        dao.deleteGame(from)
    }

    /** Saca una copia a su propio juego. */
    suspend fun split(copyId: Long) = db.withTransaction {
        val copy = dao.copy(copyId) ?: return@withTransaction
        if (dao.copyCount(copy.gameId) < 2) return@withTransaction
        val newId = dao.insert(
            Game(
                title = copy.title,
                normalizedTitle = TitleNormalizer.normalize(copy.title),
                steamAppId = copy.externalId.toLongOrNull().takeIf { copy.store == Store.STEAM },
            ),
        )
        dao.update(copy.copy(gameId = newId))
    }

    /** Borra una copia añadida a mano; si era la última, borra también el juego. */
    suspend fun deleteManualCopy(copyId: Long) = db.withTransaction {
        val copy = dao.copy(copyId)?.takeIf { it.manual } ?: return@withTransaction
        dao.deleteCopy(copy.id)
        if (dao.copyCount(copy.gameId) == 0) dao.deleteGame(copy.gameId)
    }

    suspend fun currentGame(id: Long) = dao.game(id)?.game

    suspend fun gameCopies(id: Long) = dao.copyCount(id)

    suspend fun deleteGame(id: Long) = dao.deleteGame(id)

    private suspend fun removeCopy(copy: Copy) {
        dao.deleteCopy(copy.id)
        val rest = dao.game(copy.gameId) ?: return
        if (rest.copies.isNotEmpty()) return
        // Lo que el usuario anotó se conserva aunque el juego ya no esté en ninguna tienda.
        // "Jugado" no cuenta si se marcó solo por las horas de esta copia.
        val game = if (copy.playtimeMinutes > 0) rest.game.copy(played = false) else rest.game
        if (!game.hasUserData) dao.deleteGame(game.id)
    }

    suspend fun account(store: Store) = dao.account(store)
    suspend fun linkedAccounts() = dao.accounts()
    suspend fun saveAccount(account: Account) = dao.save(account)

    suspend fun unlink(store: Store) = db.withTransaction {
        dao.copies(store).filterNot { it.manual }.forEach { removeCopy(it) }
        dao.deleteAccount(store)
    }

    suspend fun nextWithoutInfo() = dao.nextWithoutInfo()
    suspend fun retryMissingInfo() = dao.retryMissingInfo()

    /** Guarda lo encontrado, o solo que ya se buscó si [found] es nulo. */
    suspend fun setFoundInfo(id: Long, found: FoundInfo?) = db.withTransaction {
        // El juego puede haberse unido con otro mientras se buscaba.
        if (dao.game(id) == null) return@withTransaction
        dao.setFound(id, found?.metacritic, found?.steamAppId, found?.coverUrl, System.currentTimeMillis())
        found?.info?.let { dao.save(it.copy(gameId = id)) }
    }
}
