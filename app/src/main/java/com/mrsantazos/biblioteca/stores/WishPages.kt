package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.Wish
import kotlinx.coroutines.delay

/**
 * Lee una lista de deseos que puede ocupar varias páginas, desde la que está abierta hasta la última.
 *
 * @param read los juegos de la página abierta.
 * @param next pasa a la página siguiente. Falso si no la hay.
 */
suspend fun readPages(
    read: suspend () -> List<Wish>,
    next: suspend () -> Boolean,
    onProgress: (found: Int) -> Unit = {},
    pause: suspend (millis: Long) -> Unit = { delay(it) },
): List<Wish> {
    val found = LinkedHashMap<String, Wish>()
    fun add(wishes: List<Wish>) {
        wishes.forEach { found.putIfAbsent(it.externalId, it) }
        onProgress(found.size)
    }
    add(read())
    var pages = 1
    while (found.isNotEmpty() && pages < MAX_PAGES && next()) {
        // La página tarda en cambiar: vale cuando trae juegos nuevos y dos lecturas seguidas coinciden.
        var last = emptyList<Wish>()
        var ready = false
        for (attempt in 1..20) {
            pause(500)
            val now = read()
            ready = now == last && now.any { it.externalId !in found }
            if (ready) break
            last = now
        }
        if (!ready) break
        add(last)
        pages++
    }
    return found.values.toList()
}

private const val MAX_PAGES = 100
