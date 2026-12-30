package com.mrsantazos.biblioteca.sync

import com.mrsantazos.biblioteca.data.LibraryRepository
import com.mrsantazos.biblioteca.data.Wish
import com.mrsantazos.biblioteca.data.WishSource
import com.mrsantazos.biblioteca.stores.Credentials
import com.mrsantazos.biblioteca.stores.StoreException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** Pone al día las listas de deseos y sus precios. */
class WishlistSync(
    private val repository: LibraryRepository,
    private val steamSession: suspend () -> Credentials?,
    private val steamWishlist: suspend (Credentials) -> List<Wish>,
    /** Las listas que solo cambia el usuario: de ellas se buscan los precios. */
    private val prices: Map<WishSource, suspend (List<Wish>) -> List<Wish>>,
) {
    private val mutex = Mutex()
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing

    suspend fun refresh() = mutex.withLock {
        _refreshing.value = true
        try {
            orError(WishSource.STEAM) {
                val session = steamSession() ?: throw StoreException("Enlaza Steam en Cuentas para ver tu lista")
                repository.replaceWishes(WishSource.STEAM, steamWishlist(session))
            }
            prices.keys.forEach { updatePrices(it) }
        } finally {
            _refreshing.value = false
        }
    }

    /** Con [keep], se añaden a los que ya se habían importado de esa tienda. */
    suspend fun import(source: WishSource, wishes: List<Wish>, keep: Boolean) {
        val before = if (keep) repository.currentWishes(source) else emptyList()
        repository.replaceWishes(source, (before + wishes).associateBy { it.externalId }.values.toList())
    }

    suspend fun add(titles: List<String>) {
        repository.addWishes(titles)
        updatePrices(WishSource.MANUAL)
    }

    private suspend fun updatePrices(source: WishSource) {
        val wishes = repository.currentWishes(source)
        val find = prices[source]
        if (wishes.isEmpty() || find == null) return
        // Una lista larga puede no caber en el tiempo que deja Android: se guarda por tandas y en otro orden cada vez.
        orError(source) { wishes.shuffled().chunked(25).forEach { repository.updateWishes(source, find(it)) } }
    }

    /** Si falla, se conserva lo que había. */
    private suspend fun orError(source: WishSource, update: suspend () -> Unit) = try {
        update()
    } catch (e: IOException) {
        repository.setWishError(source, readableMessage(e))
    }
}
