package com.mrsantazos.biblioteca.data

import androidx.room.withTransaction
import com.mrsantazos.biblioteca.info.Duration
import com.mrsantazos.biblioteca.info.FoundInfo
import com.mrsantazos.biblioteca.stores.StoreLibrary
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

class LibraryRepository(private val db: BibliotecaDatabase) {
    private val dao = db.dao()

    val games = dao.observeGames()
    val accounts = dao.observeAccounts()
    val genres: Flow<Map<Long, List<String>>> = dao.observeGenres().map { rows ->
        rows.associate { row -> row.gameId to row.genres.split(',').map { it.trim() }.filter { it.isNotEmpty() } }
    }
    val languages: Flow<Map<Long, GameLanguages>> = dao.observeLanguages().map { all -> all.associateBy { it.gameId } }

    /** Lo que ya se ha buscado sin encontrarlo. */
    val missing: Flow<List<MissingInfo>> = combine(games, dao.observeGamesWithInfo(), languages) { games, withInfo, languages ->
        findMissing(games, withInfo.toSet(), languages)
    }.flowOn(Dispatchers.Default)

    suspend fun withoutLanguages() = dao.withoutLanguages()

    suspend fun saveLanguages(languages: GameLanguages) = db.withTransaction {
        // El juego puede haberse unido con otro mientras se buscaba.
        // Lo que el usuario pone a mano no lo cambia una búsqueda.
        if (dao.game(languages.gameId) != null && dao.languages(languages.gameId)?.byHand != true) dao.save(languages)
    }

    suspend fun withoutStoreLanguages(stores: List<Store>) = dao.withoutStoreLanguages(stores.joinToString(",") { it.name })

    suspend fun gameNow(id: Long) = dao.game(id)
    suspend fun languages(id: Long) = dao.languages(id)

    /** Los idiomas que elige el usuario. Sin ninguno, se vuelven a buscar en las tiendas. */
    suspend fun setLanguages(id: Long, audio: Set<Language>, text: Set<Language>, subtitles: Set<Language>) = db.withTransaction {
        fun codes(languages: Set<Language>) = languages.sorted().joinToString(",") { it.code.toString() }
        val chosen = GameLanguages(id, codes(audio), codes(text), codes(subtitles), GameLanguages.BY_HAND)
        if (chosen.isEmpty) dao.deleteLanguages(id) else if (dao.game(id) != null) dao.save(chosen)
    }

    suspend fun untranslated() = dao.untranslated()

    suspend fun setSpanish(info: GameInfo, spanish: String) = dao.setSpanish(info.gameId, info.description, spanish)

    val infoCount = dao.observeInfoCount()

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
                external.coverUrl?.let { dao.fillCover(gameId, it) }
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

    suspend fun barcode(code: String): Barcode? = dao.barcode(code)

    suspend fun remember(barcode: Barcode) = dao.save(barcode)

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

    /** Cambia varios juegos de una vez, para que la biblioteca se repinte solo al final. */
    suspend fun forAll(ids: List<Long>, change: suspend LibraryRepository.(Long) -> Unit) =
        db.withTransaction { ids.forEach { change(it) } }

    private suspend fun edit(id: Long, change: (Game) -> Game) = db.withTransaction {
        dao.game(id)?.game?.let { dao.update(change(it)) }
    }

    suspend fun setPlayed(id: Long, played: Boolean) =
        edit(id) { it.copy(played = played, completed = it.completed && played) }

    suspend fun setCompleted(id: Long, completed: Boolean) =
        edit(id) {
            it.copy(
                completed = completed,
                played = it.played || completed,
                // Lo terminado ya no es de lo próximo.
                queuePosition = if (completed) null else it.queuePosition,
            )
        }

    suspend fun setQueued(id: Long, queued: Boolean) = db.withTransaction {
        val queue = dao.queue()
        if (queued && queue.none { it.id == id }) dao.setQueuePosition(id, (queue.lastOrNull()?.queuePosition ?: 0) + 1)
        if (!queued) dao.setQueuePosition(id, null)
    }

    /** Cambia el sitio de un juego en la lista de próximos. */
    suspend fun moveInQueue(id: Long, up: Boolean) = db.withTransaction {
        val queue = dao.queue().toMutableList()
        val from = queue.indexOfFirst { it.id == id }
        val to = if (up) from - 1 else from + 1
        if (from < 0 || to !in queue.indices) return@withTransaction
        queue.add(to, queue.removeAt(from))
        queue.forEachIndexed { index, game -> dao.setQueuePosition(game.id, index + 1) }
    }

    suspend fun setDuration(id: Long, found: Duration?) =
        dao.setDuration(id, found?.main, found?.extra, found?.full, System.currentTimeMillis())

    val wishes = dao.observeWishes()
    val favoriteWishes = dao.observeFavoriteWishes()

    /** Un juego unido tiene varios títulos: basta uno para que sea favorito. */
    suspend fun setFavoriteWish(titles: Collection<String>, favorite: Boolean) = db.withTransaction {
        if (favorite) dao.save(FavoriteWish(titles.first())) else titles.forEach { dao.delete(FavoriteWish(it)) }
    }

    /**
     * Pasa los favoritos y las uniones de los deseos a sus títulos reducidos de ahora, cuando ha cambiado la forma de
     * reducirlos. [old] y [new] dan el de antes y el de ahora.
     */
    suspend fun renameWishKeys(old: (Wish) -> String, new: (Wish) -> String) = db.withTransaction {
        val renamed = dao.everyWish().associate { old(it) to new(it) }.filter { (before, after) -> before != after }
        dao.favoriteWishes().forEach { title ->
            val now = renamed[title] ?: return@forEach
            dao.delete(FavoriteWish(title))
            dao.save(FavoriteWish(now))
        }
        dao.wishMerges().forEach { merge ->
            val now = WishMerge(renamed[merge.title] ?: merge.title, renamed[merge.into] ?: merge.into)
            if (now == merge) return@forEach
            dao.deleteWishMerge(merge.title)
            // Si ya son el mismo sin ayuda, la unión sobra.
            if (now.title != now.into) dao.save(now)
        }
    }

    val wishMerges = dao.observeWishMerges()

    suspend fun mergeWishes(title: String, into: String) = dao.save(WishMerge(title, into))

    suspend fun separateWish(title: String) = dao.deleteWishMerge(title)

    val wishStatus = dao.observeWishStatus()

    suspend fun currentWishes(source: WishSource) = dao.wishes(source)

    val removedWishes = dao.observeRemovedWishes()

    /** Pone la lista como está en la tienda. Lo borrado sigue borrado. */
    suspend fun replaceWishes(source: WishSource, wishes: List<Wish>) = db.withTransaction {
        val removed = dao.wishes(source, removed = true).mapTo(HashSet()) { it.externalId }
        dao.deleteWishes(source)
        dao.saveWishes(wishes.map { it.copy(removed = it.externalId in removed) })
        dao.save(WishStatus(source, System.currentTimeMillis()))
    }

    /** Guarda los que ha elegido el usuario, aunque antes los borrara. Con [keep], junto a los que ya había. */
    suspend fun importWishes(source: WishSource, wishes: List<Wish>, keep: Boolean) = db.withTransaction {
        val before = dao.wishes(source, removed = true) + if (keep) dao.wishes(source) else emptyList()
        dao.deleteWishes(source)
        dao.saveWishes((before + wishes).associateBy { it.externalId }.values.toList())
        dao.save(WishStatus(source, System.currentTimeMillis()))
    }

    /** Guarda los precios nuevos, sin recuperar lo que se haya quitado de la lista mientras se buscaban. */
    suspend fun updateWishes(source: WishSource, wishes: List<Wish>) = db.withTransaction {
        val current = dao.wishes(source).mapTo(HashSet()) { it.externalId }
        dao.saveWishes(wishes.filter { it.externalId in current })
        dao.save(WishStatus(source, System.currentTimeMillis()))
    }

    /** Añade a la lista escrita a mano los que no estuvieran ya. */
    suspend fun addWishes(titles: List<String>) = db.withTransaction {
        val current = dao.wishes(WishSource.MANUAL).mapTo(HashSet()) { it.externalId }
        dao.saveWishes(
            titles.map { Wish(WishSource.MANUAL, TitleNormalizer.normalize(it), it, url = "") }
                .distinctBy { it.externalId }.filter { it.externalId !in current },
        )
    }

    suspend fun setWishesRemoved(wishes: List<Wish>, removed: Boolean) = db.withTransaction {
        wishes.forEach { dao.setWishRemoved(it.source, it.externalId, removed) }
    }

    suspend fun setWishError(source: WishSource, error: String) =
        dao.save((dao.wishStatus(source) ?: WishStatus(source)).copy(error = error))

    suspend fun setRating(id: Long, rating: Int) = edit(id) { it.copy(rating = rating.coerceIn(0, 5)) }

    suspend fun setNotes(id: Long, notes: String) = edit(id) { it.copy(notes = notes) }

    suspend fun setFavorite(id: Long, favorite: Boolean) = edit(id) { it.copy(favorite = favorite) }

    suspend fun setHidden(id: Long, hidden: Boolean) = edit(id) { it.copy(hidden = hidden) }

    suspend fun setMetacritic(id: Long, score: Int?) =
        edit(id) { it.copy(metacritic = score, metacriticCheckedAt = System.currentTimeMillis()) }

    /** Con otro título puede ser otro juego para los buscadores, así que se vuelve a consultar la ficha. */
    suspend fun rename(id: Long, title: String) = db.withTransaction {
        edit(id) {
            it.copy(title = title.trim(), normalizedTitle = TitleNormalizer.normalize(title), infoCheckedAt = null, coverCheckedAt = null, durationCheckedAt = null)
        }
        if (dao.languages(id)?.isEmpty == true) dao.deleteLanguages(id)
    }

    /** Une [from] dentro de [into] sin perder valoraciones ni notas. */
    suspend fun merge(from: Long, into: Long, reason: String = "") = db.withTransaction {
        if (from == into) return@withTransaction
        val a = dao.game(from)?.game ?: return@withTransaction
        val b = dao.game(into)?.game ?: return@withTransaction
        val languages = dao.languages(from)?.takeUnless { it.isEmpty }
        val known = dao.languages(into)?.takeUnless { it.isEmpty }
        val byHand = languages?.byHand == true
        val moveLanguages = languages != null && (known == null || byHand && !known.byHand)
        dao.insert(
            Merge(
                intoId = into,
                title = a.title,
                from = Json.encodeToString(a),
                into = Json.encodeToString(b),
                copyIds = dao.game(from)!!.copies.joinToString(",") { it.id.toString() },
                reason = reason,
                languages = if (byHand) Json.encodeToString(languages) else "",
                languagesMoved = byHand && moveLanguages,
            ),
        )
        if (moveLanguages) dao.save(languages.copy(gameId = into))
        dao.update(merged(a, b))
        dao.moveCopies(from, into)
        dao.moveInfo(from, into) // Solo si el otro no tenía ficha.
        dao.deleteGame(from)
    }

    private val same: Flow<List<SameGame>> = combine(games, dao.observeKeptApart(), SameGameFinder::find)

    /** Parejas que podrían ser el mismo juego, para que decida el usuario. */
    val suggestions: Flow<List<SameGame>> = same.map { all -> all.filterNot { it.sure } }.flowOn(Dispatchers.Default)

    val automaticMerges = dao.observeAutomaticMerges()

    /** Une los juegos que son el mismo sin duda. Se puede deshacer uno a uno. */
    suspend fun mergeSameGames() {
        while (true) {
            val used = hashSetOf<Long>()
            // Cada unión cambia el juego resultante, así que en cada vuelta se toca una sola vez.
            val pairs = same.flowOn(Dispatchers.Default).first()
                .filter { it.sure && it.from.game.id !in used && it.into.game.id !in used && used.add(it.from.game.id) && used.add(it.into.game.id) }
            if (pairs.isEmpty()) return
            db.withTransaction { pairs.forEach { merge(it.from.game.id, it.into.game.id, it.reason) } }
        }
    }

    /** El usuario dice que son juegos distintos: no se vuelven a unir ni a sugerir. */
    suspend fun keepApart(a: Long, b: Long) = db.withTransaction {
        keepApart(SameGameFinder.titles(dao.game(a) ?: return@withTransaction), SameGameFinder.titles(dao.game(b) ?: return@withTransaction))
    }

    private suspend fun keepApart(a: Set<String>, b: Set<String>) =
        dao.saveKeptApart(a.flatMap { x -> b.map { y -> KeptApart.of(x, y) } }.distinct())

    private fun merged(from: Game, into: Game) = into.copy(
        coverUrl = coverOwner(from, into).coverUrl,
        coverChosen = coverOwner(from, into).coverChosen,
        steamAppId = into.steamAppId ?: from.steamAppId,
        queuePosition = into.queuePosition ?: from.queuePosition,
        favorite = from.favorite || into.favorite,
        played = from.played || into.played,
        completed = from.completed || into.completed,
        rating = if (into.rating > 0) into.rating else from.rating,
        metacritic = into.metacritic ?: from.metacritic,
        notes = listOf(into.notes, from.notes).filter { it.isNotBlank() }.distinct().joinToString("\n\n"),
    )

    /** Gana la carátula elegida a mano. */
    private fun coverOwner(from: Game, into: Game) = when {
        into.coverChosen -> into
        from.coverChosen || into.coverUrl == null -> from
        else -> into
    }

    fun merges(gameId: Long) = dao.observeMerges(gameId)

    /**
     * Deshace una unión: el juego unido vuelve con sus copias y con lo que tenía anotado. El otro recupera lo
     * suyo, salvo lo que el usuario haya cambiado desde entonces.
     */
    suspend fun unmerge(mergeId: Long) = db.withTransaction {
        val merge = dao.merge(mergeId) ?: return@withTransaction
        val current = dao.game(merge.intoId) ?: return@withTransaction
        val from = Json.decodeFromString<Game>(merge.from)
        val before = Json.decodeFromString<Game>(merge.into)
        val after = merged(from, before)
        fun <T> restored(field: (Game) -> T): T =
            if (field(current.game) == field(after)) field(before) else field(current.game)

        // Al borrarlo se perdió su ficha, así que se vuelve a buscar.
        dao.insert(from.copy(infoCheckedAt = null, coverCheckedAt = null))
        val ids = merge.copyIds.split(',').mapNotNullTo(HashSet()) { it.toLongOrNull() }
        current.copies.filter { it.id in ids }.forEach { dao.update(it.copy(gameId = from.id)) }
        dao.update(
            current.game.copy(
                coverUrl = restored { it.coverUrl },
                coverChosen = restored { it.coverChosen },
                steamAppId = restored { it.steamAppId },
                queuePosition = restored { it.queuePosition },
                favorite = restored { it.favorite },
                played = restored { it.played },
                completed = restored { it.completed },
                rating = restored { it.rating },
                metacritic = restored { it.metacritic },
                notes = restored { it.notes },
            ),
        )
        val languages = merge.languages.ifEmpty { null }?.let { Json.decodeFromString<GameLanguages>(it) }
        val shown = dao.languages(merge.intoId)
        // Los de una tienda se vuelven a buscar, porque podían ser los del juego que se separa.
        if (shown?.byHand != true || merge.languagesMoved && shown == languages?.copy(gameId = merge.intoId)) {
            dao.deleteLanguages(merge.intoId)
        }
        languages?.let { dao.save(it.copy(gameId = from.id)) }
        dao.deleteMerge(mergeId)
        keepApart(from.id, merge.intoId)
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
        keepApart(newId, copy.gameId)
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
        if (!game.hasUserData && dao.languages(game.id)?.byHand != true) dao.deleteGame(game.id)
    }

    suspend fun account(store: Store) = dao.account(store)
    suspend fun linkedAccounts() = dao.accounts()
    suspend fun saveAccount(account: Account) = dao.save(account)

    suspend fun unlink(store: Store) = db.withTransaction {
        dao.copies(store).filterNot { it.manual }.forEach { removeCopy(it) }
        dao.deleteAccount(store)
    }

    suspend fun nextWithoutInfo(after: Long = 0) = dao.nextWithoutInfo(after)
    suspend fun retryMissingInfo() = db.withTransaction {
        dao.retryMissingInfo()
        dao.recheckCovers()
        dao.retryMissingDurations()
        dao.retryMissingLanguages()
    }

    /** Hasta la 0.2.10 Wikipedia rechazaba a la aplicación: se repite lo que pudo quedarse sin encontrar. */
    suspend fun retryAfterWikipediaFix() = db.withTransaction {
        dao.retryGamesWithoutInfo()
        dao.recheckWikipediaCovers()
    }

    /** La carátula que se ha encontrado, o nulo si vale la que había o no hay ninguna. */
    suspend fun setCheckedCover(id: Long, coverUrl: String?) = db.withTransaction {
        dao.setCheckedCover(id, coverUrl, System.currentTimeMillis())
        dao.setCoverChecked(id, System.currentTimeMillis())
    }

    suspend fun chooseCover(id: Long, coverUrl: String) =
        edit(id) { it.copy(coverUrl = coverUrl, coverChosen = true, coverCheckedAt = null) }

    /** Guarda lo encontrado, o solo que ya se buscó si [found] es nulo. */
    suspend fun setFoundInfo(id: Long, found: FoundInfo?) = db.withTransaction {
        // El juego puede haberse unido con otro mientras se buscaba.
        if (dao.game(id) == null) return@withTransaction
        dao.setFound(id, found?.metacritic, found?.steamAppId, found?.coverUrl, System.currentTimeMillis())
        found?.info?.let { dao.save(it.copy(gameId = id)) }
    }
}
