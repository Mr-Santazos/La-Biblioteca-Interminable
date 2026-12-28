package com.mrsantazos.biblioteca.info

import java.io.IOException

/** Consulta los datos de un juego que no está en la biblioteca, y los recuerda mientras la aplicación siga abierta. */
class GameLookup(
    private val findInfo: suspend (title: String, steamAppId: Long?) -> FoundInfo?,
    private val findDuration: suspend (title: String) -> Duration?,
) {
    private val infos = mutableMapOf<String, FoundInfo?>()
    private val durations = mutableMapOf<String, Duration?>()

    suspend fun info(title: String, steamAppId: Long?): FoundInfo? {
        if (title !in infos) infos[title] = findInfo(title, steamAppId)
        return infos[title]
    }

    /** Es un extra: si la web falla, se sigue sin ella y se prueba la próxima vez. */
    suspend fun duration(title: String): Duration? {
        if (title !in durations) {
            durations[title] = try {
                findDuration(title)
            } catch (e: IOException) {
                return null
            }
        }
        return durations[title]
    }
}
