package com.mrsantazos.biblioteca.info

import com.mrsantazos.biblioteca.stores.HttpStatusException
import com.mrsantazos.biblioteca.stores.StoreException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** @property offline la web no ha llegado a contestar, así que puede ser cosa de la conexión. */
class SourceFailedException(val source: String, val offline: Boolean) : IOException("$source no responde")

/** Steam pide ir más despacio. */
class SteamBusyException : IOException("Steam pide ir más despacio")

/**
 * Recuerda qué webs están fallando, para no perder el tiempo con ellas ni detener la descarga por su culpa.
 */
class SourceHealth(
    private val now: () -> Long = System::currentTimeMillis,
    private val pause: suspend (millis: Long) -> Unit = { delay(it) },
) {
    private class Paused(val until: Long, val offline: Boolean)

    private val failures = ConcurrentHashMap<String, Int>()
    private val paused = ConcurrentHashMap<String, Paused>()
    private val _problems = MutableStateFlow<Map<String, String>>(emptyMap())

    /** El motivo por el que falla cada web. */
    val problems: StateFlow<Map<String, String>> = _problems

    /** Olvida las pausas, por ejemplo porque puede haber vuelto la conexión. */
    fun reset() {
        failures.clear()
        paused.clear()
    }

    fun rest(source: String, offline: Boolean = false) {
        paused[source] = Paused(now() + REST_MILLIS, offline)
    }

    /** Lo que contesta la web, o nulo si no tiene nada. Si falla, lo intenta otra vez antes de lanzar la excepción. */
    suspend fun <T> ask(source: String, question: suspend () -> T): T? {
        paused[source]?.let { if (now() < it.until) throw SourceFailedException(source, it.offline) }
        repeat(ATTEMPTS) { attempt ->
            if (attempt > 0) pause(2_000)
            try {
                return question().also { worked(source) }
            } catch (e: StoreException) {
                worked(source)
                return null
            } catch (e: HttpStatusException) {
                val refused = e.code == 403 || e.code == 429
                if (!refused && e.code < 500) {
                    worked(source)
                    return null
                }
                _problems.update { it + (source to "error ${e.code}") }
                if (refused && source == STEAM) throw SteamBusyException()
                if (refused) {
                    rest(source)
                    throw SourceFailedException(source, offline = false)
                }
                if (attempt == ATTEMPTS - 1) failed(source, offline = false)
            } catch (e: IOException) {
                _problems.update { it + (source to "no se puede conectar") }
                if (attempt == ATTEMPTS - 1) failed(source, offline = true)
            }
        }
        error("Inalcanzable")
    }

    private fun worked(source: String) {
        failures.remove(source)
        _problems.update { it - source }
    }

    private fun failed(source: String, offline: Boolean): Nothing {
        val count = (failures[source] ?: 0) + 1
        failures[source] = count
        if (count >= MAX_FAILURES) rest(source, offline)
        throw SourceFailedException(source, offline)
    }

    companion object {
        const val STEAM = "Steam"
        const val WIKIPEDIA = "Wikipedia"
        private const val ATTEMPTS = 2
        private const val MAX_FAILURES = 3
        private const val REST_MILLIS = 10 * 60_000L
    }
}
