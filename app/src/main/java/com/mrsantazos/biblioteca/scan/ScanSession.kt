package com.mrsantazos.biblioteca.scan

import com.mrsantazos.biblioteca.data.TitleNormalizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.io.IOException

enum class ScanStatus { SEARCHING, READY, UNKNOWN, FAILED }

/** Un juego escaneado que aún no se ha guardado. */
@Serializable
data class ScannedGame(
    val key: Long,
    /** Nulo si se ha leído la portada. */
    val code: String? = null,
    val title: String = "",
    val platform: String = "",
    val status: ScanStatus = ScanStatus.SEARCHING,
    /** Por qué ha fallado la búsqueda. */
    val problem: String = "",
)

/** Elegir o corregir el título de un juego. [key] es nulo si aún no está en la lista. */
data class TitlePick(
    val key: Long?,
    val title: String,
    val platform: String,
    val options: List<String> = emptyList(),
    val searching: Boolean = false,
    val message: String = "",
)

/** Lo que hay escaneado. Las búsquedas siguen mientras se escanean más. */
class ScanSession internal constructor(
    private val scope: CoroutineScope,
    /** Lo que se guardó de ese código otra vez, si se guardó. */
    private val remembered: suspend (code: String) -> BoxTitle?,
    private val find: suspend (code: String) -> BoxTitle?,
    private val searchTitles: suspend (text: String) -> List<String>,
    private val save: suspend (List<ScannedGame>) -> Unit,
    start: List<ScannedGame> = emptyList(),
) {
    private val _games = MutableStateFlow(start)
    val games: StateFlow<List<ScannedGame>> = _games
    private val _pick = MutableStateFlow<TitlePick?>(null)
    val pick: StateFlow<TitlePick?> = _pick
    private val _platform = MutableStateFlow(start.firstOrNull()?.platform.orEmpty())

    /** La consola de los próximos que se escaneen. Vacía si se deduce del código. */
    val platform: StateFlow<String> = _platform

    /** El juego de la lista cuya portada se va a fotografiar. */
    private val _target = MutableStateFlow<Long?>(null)
    val target: StateFlow<Long?> = _target

    private var lastRead: String? = null
    private var nextKey = (start.maxOfOrNull { it.key } ?: 0) + 1

    init {
        start.filter { it.status == ScanStatus.SEARCHING }.forEach { search(it) }
    }

    fun setPlatform(platform: String) {
        _platform.value = platform
    }

    /** Devuelve si es uno nuevo. Hace falta leer dos veces seguidas lo mismo, porque la cámara se equivoca. */
    fun onBarcode(raw: String): Boolean {
        val code = BarcodeClient.normalize(raw) ?: return false
        val confirmed = code == lastRead
        lastRead = code
        if (!confirmed || _target.value != null || _pick.value != null || _games.value.any { it.code == code }) return false
        val game = ScannedGame(nextKey++, code, platform = _platform.value)
        _games.update { listOf(game) + it }
        search(game)
        return true
    }

    fun retry(key: Long) {
        change(key) { it.copy(status = ScanStatus.SEARCHING, problem = "") }
        _games.value.find { it.key == key }?.let(::search)
    }

    private fun search(game: ScannedGame) {
        val code = game.code ?: return
        scope.launch {
            var problem = ""
            val found = try {
                remembered(code) ?: find(code)
            } catch (e: BarcodeLimitException) {
                problem = "Se han gastado las búsquedas gratuitas de hoy"
                null
            } catch (e: IOException) {
                problem = "No se ha podido buscar el código"
                null
            }
            change(game.key) {
                when {
                    // Mientras tanto se ha podido poner el título a mano.
                    it.status != ScanStatus.SEARCHING -> it
                    found != null -> it.copy(title = found.title, platform = it.platform.ifEmpty { found.platform }, status = ScanStatus.READY)
                    else -> it.copy(status = if (problem.isEmpty()) ScanStatus.UNKNOWN else ScanStatus.FAILED, problem = problem)
                }
            }
        }
    }

    fun remove(key: Long) {
        _games.update { all -> all.filter { it.key != key } }
        if (_target.value == key) _target.value = null
        lastRead = null
    }

    /** La próxima portada es la de este juego. Con nulo, la de uno nuevo. */
    fun aimAt(key: Long?) {
        _target.value = key
    }

    fun edit(key: Long?) {
        val game = _games.value.find { it.key == key }
        _pick.value = TitlePick(game?.key, game?.title.orEmpty(), game?.platform ?: _platform.value)
    }

    fun cancelPick() {
        _pick.value = null
    }

    fun onCover(lines: List<TextLine>) {
        val game = _games.value.find { it.key == _target.value }
        val queries = CoverText.queries(lines)
        val platform = game?.platform.orEmpty().ifEmpty { _platform.value }
            .ifEmpty { BoxTitle.platformIn(lines.joinToString(" ") { it.text }) }
        val opened = TitlePick(
            game?.key, queries.firstOrNull().orEmpty(), platform, searching = queries.isNotEmpty(),
            message = if (queries.isEmpty()) "No se ha podido leer nada. Prueba con más luz o escribe el título." else "",
        )
        _pick.value = opened
        if (queries.isEmpty()) return
        scope.launch {
            var failed = 0
            val found = queries.flatMap {
                try {
                    searchTitles(it)
                } catch (e: IOException) {
                    failed++
                    emptyList()
                }
            }
            val options = CoverText.rank(found, lines)
            _pick.update { current ->
                // Puede haberse cerrado, o estar ya con otra portada.
                if (current == null || current.key != opened.key || current.title != opened.title) return@update current
                current.copy(
                    options = options,
                    searching = false,
                    message = when {
                        options.isNotEmpty() -> ""
                        failed == queries.size -> "No hay conexión para buscarlo. Revisa el título leído."
                        else -> "No se ha encontrado ninguno parecido. Revisa el título leído."
                    },
                )
            }
        }
    }

    fun choose(title: String, platform: String) {
        val pick = _pick.value ?: return
        val name = title.trim().ifEmpty { return }
        if (pick.key != null && _games.value.any { it.key == pick.key }) {
            change(pick.key) { it.copy(title = name, platform = platform, status = ScanStatus.READY, problem = "") }
        } else {
            _games.update { listOf(ScannedGame(nextKey++, null, name, platform, ScanStatus.READY)) + it }
        }
        _pick.value = null
        _target.value = null
    }

    /** Guarda los que ya tienen título. Los demás siguen en la lista. */
    suspend fun saveReady(): Int {
        val ready = _games.value.filter { it.status == ScanStatus.READY }
        // De abajo arriba: en el orden en que se han escaneado.
        save(ready.reversed())
        val keys = ready.map { it.key }.toSet()
        _games.update { all -> all.filter { it.key !in keys } }
        return ready.size
    }

    private fun change(key: Long, change: (ScannedGame) -> ScannedGame) =
        _games.update { all -> all.map { if (it.key == key) change(it) else it } }
}

/** Para avisar de los que ya están en la biblioteca. */
internal fun ownedKey(title: String) = TitleNormalizer.core(title)
