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
    private val instantGamingPrices: suspend (List<Wish>) -> List<Wish>,
) {
    private val mutex = Mutex()
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing

    suspend fun refresh() = mutex.withLock {
        _refreshing.value = true
        try {
            update(WishSource.STEAM) {
                steamWishlist(steamSession() ?: throw StoreException("Enlaza Steam en Cuentas para ver tu lista"))
            }
            val imported = repository.currentWishes(WishSource.INSTANT_GAMING)
            if (imported.isNotEmpty()) update(WishSource.INSTANT_GAMING) { instantGamingPrices(imported) }
        } finally {
            _refreshing.value = false
        }
    }

    suspend fun import(wishes: List<Wish>) = mutex.withLock {
        repository.replaceWishes(WishSource.INSTANT_GAMING, wishes)
    }

    /** Si falla, se conserva lo que había. */
    private suspend fun update(source: WishSource, load: suspend () -> List<Wish>) = try {
        repository.replaceWishes(source, load())
    } catch (e: IOException) {
        repository.setWishError(source, readableMessage(e))
    }
}
