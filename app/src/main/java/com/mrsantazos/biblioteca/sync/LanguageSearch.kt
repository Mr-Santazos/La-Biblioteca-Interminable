package com.mrsantazos.biblioteca.sync

import com.mrsantazos.biblioteca.data.GameLanguages
import com.mrsantazos.biblioteca.data.InfoCount
import com.mrsantazos.biblioteca.data.LibraryRepository
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.info.SourceFailedException
import com.mrsantazos.biblioteca.info.StoreLanguageClient
import kotlinx.coroutines.delay

/** Busca en otras tiendas los idiomas que Steam no da, juego a juego. */
class LanguageSearch(
    private val repository: LibraryRepository,
    private val find: suspend (store: Store, title: String) -> GameLanguages?,
    private val pause: suspend (millis: Long) -> Unit = { delay(it) },
) {
    suspend fun hasWork() = repository.withoutStoreLanguages(STORES).isNotEmpty()

    /**
     * Las tiendas que fallan quedan pendientes para la próxima vez.
     *
     * @return falso si se ha acabado el tiempo antes de terminar.
     */
    suspend fun run(expired: () -> Boolean, onGame: suspend (title: String, progress: InfoCount) -> Unit): Boolean {
        val games = repository.withoutStoreLanguages(STORES)
        var unanswered = 0
        games.forEachIndexed { index, game ->
            if (expired()) return false
            onGame(game.title, InfoCount(games.size, games.size - index))
            if (search(game.id)) {
                unanswered = 0
                pause(1_000)
            } else if (++unanswered >= MAX_UNANSWERED) {
                return true
            }
        }
        return true
    }

    /** @return si ha contestado alguna tienda. */
    private suspend fun search(id: Long): Boolean {
        val item = repository.gameNow(id) ?: return true
        val owned = item.copies.map { it.store }
        val before = repository.languages(id)?.searched.orEmpty().split(',')
        val searched = STORES.filterTo(mutableSetOf()) { it.name in before }
        var answered = false
        // Primero, las tiendas donde está el juego.
        for (store in (STORES - searched).sortedByDescending { it in owned }) {
            val found = try {
                find(store, item.game.title)
            } catch (e: SourceFailedException) {
                continue
            }
            answered = true
            searched += store
            if (found != null) {
                repository.saveLanguages(found.copy(gameId = id))
                return true
            }
        }
        if (answered) repository.saveLanguages(GameLanguages(id, searched = STORES.filter { it in searched }.joinToString(",") { it.name }))
        return answered
    }

    private companion object {
        val STORES = StoreLanguageClient.STORES
        const val MAX_UNANSWERED = 5
    }
}
