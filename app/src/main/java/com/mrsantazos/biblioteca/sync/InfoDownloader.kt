package com.mrsantazos.biblioteca.sync

import com.mrsantazos.biblioteca.data.Game
import com.mrsantazos.biblioteca.data.LibraryRepository
import com.mrsantazos.biblioteca.data.coverCandidates
import com.mrsantazos.biblioteca.info.FoundInfo
import com.mrsantazos.biblioteca.stores.HttpStatusException
import com.mrsantazos.biblioteca.stores.StoreException
import kotlinx.coroutines.delay
import java.io.IOException

/** Descarga las fichas y carátulas pendientes, juego a juego. */
class InfoDownloader(
    private val repository: LibraryRepository,
    private val findInfo: suspend (title: String, steamAppId: Long?) -> FoundInfo?,
    private val findCover: suspend (title: String) -> String?,
    /** Guarda la imagen en el móvil. Falso si no se puede. */
    private val download: suspend (url: String) -> Boolean,
    private val pause: suspend (millis: Long) -> Unit = { delay(it) },
) {
    enum class Outcome {
        DONE,
        /** Se ha acabado el tiempo, pero todo va bien: se puede seguir enseguida. */
        MORE,
        /** Falla la conexión o las webs: hay que esperar. */
        STUCK,
    }

    /** @param onGame recibe cada juego que empieza, y si se está esperando porque Steam pide ir más despacio. */
    suspend fun run(expired: () -> Boolean, onGame: suspend (title: String, waiting: Boolean) -> Unit): Outcome {
        val skipped = mutableSetOf<Long>()
        var secondRound = false
        var failuresInARow = 0
        var waits = 0
        while (!expired()) {
            val game = repository.nextWithoutInfo(skipped)
            if (game == null) {
                if (skipped.isEmpty()) return Outcome.DONE
                if (secondRound) return Outcome.STUCK
                secondRound = true
                skipped.clear()
                continue
            }
            onGame(game.title, false)
            try {
                process(game)
                failuresInARow = 0
                waits = 0
            } catch (e: IOException) {
                if (e is HttpStatusException && e.code == 429) {
                    if (++waits > MAX_WAITS) return Outcome.STUCK
                    onGame(game.title, true)
                    pause(60_000)
                    continue
                }
                // Un juego que falla no detiene a los demás. Si la web lo rechaza dos veces, se da por no encontrado.
                if (secondRound && e is HttpStatusException) giveUp(game) else skipped += game.id
                if (++failuresInARow >= MAX_FAILURES) return Outcome.STUCK
            }
        }
        return Outcome.MORE
    }

    /** Despacio: Steam corta a partir de unas 200 consultas cada 5 minutos. */
    private suspend fun process(game: Game) {
        if (game.infoCheckedAt == null) {
            val found = try {
                findInfo(game.title, game.steamAppId)
            } catch (e: HttpStatusException) {
                if (e.code == 429 || e.code == 403 || e.code >= 500) throw e
                null
            } catch (e: StoreException) {
                null
            }
            repository.setFoundInfo(game.id, found)
            pause(if (game.steamAppId == null) 3_200 else 1_600)
        }
        checkCover(game.id)
    }

    /** Deja la carátula guardada en el móvil para verla sin conexión. Si no hay o no se descarga, busca otra. */
    private suspend fun checkCover(gameId: Long) {
        val game = repository.currentGame(gameId) ?: return
        val other = if (coverCandidates(game).any { download(it) }) {
            null
        } else {
            findCover(game.title)?.also { download(it) }.also { pause(1_600) }
        }
        repository.setCheckedCover(gameId, other)
    }

    private suspend fun giveUp(game: Game) {
        if (repository.currentGame(game.id)?.infoCheckedAt == null) repository.setFoundInfo(game.id, null)
        repository.setCheckedCover(game.id, null)
    }

    private companion object {
        const val MAX_FAILURES = 3
        const val MAX_WAITS = 6
    }
}
