package com.mrsantazos.biblioteca.sync

import com.mrsantazos.biblioteca.data.Game
import com.mrsantazos.biblioteca.data.LibraryRepository
import com.mrsantazos.biblioteca.data.coverCandidates
import com.mrsantazos.biblioteca.info.Duration
import com.mrsantazos.biblioteca.info.FoundInfo
import com.mrsantazos.biblioteca.info.SourceFailedException
import com.mrsantazos.biblioteca.info.SourceHealth
import com.mrsantazos.biblioteca.info.SteamBusyException
import kotlinx.coroutines.delay

/** Descarga las fichas y carátulas pendientes, juego a juego. Un juego que falla no detiene a los demás. */
class InfoDownloader(
    private val repository: LibraryRepository,
    private val health: SourceHealth,
    private val findInfo: suspend (title: String, steamAppId: Long?) -> FoundInfo?,
    private val findCover: suspend (title: String) -> String?,
    private val findDuration: suspend (title: String) -> Duration?,
    /** Guarda la imagen en el móvil. Falso si no se puede. */
    private val download: suspend (url: String) -> Boolean,
    private val pause: suspend (millis: Long) -> Unit = { delay(it) },
) {
    enum class Outcome {
        DONE,
        /** Se ha acabado el tiempo, pero todo va bien: se puede seguir enseguida. */
        MORE,
        /** No hay conexión, o Steam no contesta: hay que esperar. */
        STUCK,
    }

    /** @param onGame recibe cada juego que empieza, y si se está esperando porque Steam pide ir más despacio. */
    suspend fun run(expired: () -> Boolean, onGame: suspend (title: String, waiting: Boolean) -> Unit): Outcome {
        health.reset()
        var last = 0L
        var secondRound = false
        var offlineInARow = 0
        var waits = 0
        while (!expired()) {
            val game = repository.nextWithoutInfo(after = last)
            if (game == null) {
                // Los que se han saltado, más los que se hayan añadido o cambiado mientras tanto.
                if (repository.nextWithoutInfo() == null) return Outcome.DONE
                if (secondRound) return Outcome.STUCK
                secondRound = true
                last = 0
                continue
            }
            onGame(game.title, false)
            try {
                val offline = process(game)
                waits = 0
                offlineInARow = if (offline) offlineInARow + 1 else 0
                if (offlineInARow >= MAX_OFFLINE) return Outcome.STUCK
                last = game.id
            } catch (e: SteamBusyException) {
                if (++waits <= MAX_WAITS) {
                    onGame(game.title, true)
                    pause(60_000)
                } else {
                    // Se sigue sin Steam con las carátulas de las demás webs.
                    health.rest(SourceHealth.STEAM)
                    waits = 0
                }
            }
        }
        return Outcome.MORE
    }

    /**
     * Despacio: Steam corta a partir de unas 200 consultas cada 5 minutos.
     *
     * @return si no ha contestado ninguna web, señal de que no hay conexión.
     */
    private suspend fun process(game: Game): Boolean {
        var infoFailure: SourceFailedException? = null
        if (game.infoCheckedAt == null) {
            try {
                repository.setFoundInfo(game.id, findInfo(game.title, game.steamAppId))
                pause(if (game.steamAppId == null) 3_200 else 1_600)
            } catch (e: SourceFailedException) {
                infoFailure = e
            }
        }
        // Aunque falte la ficha, la carátula puede estar en otra web.
        val coverFailure = if (game.coverCheckedAt == null) checkCover(game.id) else null
        if (game.durationCheckedAt == null) checkDuration(game)
        return coverFailure?.offline == true && infoFailure?.offline != false
    }

    /** Si la web rechaza la consulta, se da por no encontrada. Si no se llega a ella, queda pendiente. */
    private suspend fun checkDuration(game: Game) {
        val found = try {
            findDuration(game.title).also { pause(1_600) }
        } catch (e: SourceFailedException) {
            if (e.offline) return
            null
        }
        repository.setDuration(game.id, found)
    }

    /** Deja la carátula guardada en el móvil para verla sin conexión. Si no hay o no se descarga, busca otra. */
    private suspend fun checkCover(gameId: Long): SourceFailedException? {
        val game = repository.currentGame(gameId) ?: return null
        val other = if (coverCandidates(game).any { download(it) }) {
            null
        } else {
            try {
                findCover(game.title)?.also { download(it) }.also { pause(1_600) }
            } catch (e: SourceFailedException) {
                return e
            }
        }
        repository.setCheckedCover(gameId, other)
        return null
    }

    private companion object {
        const val MAX_OFFLINE = 3
        const val MAX_WAITS = 5
    }
}
