package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.Wish
import com.mrsantazos.biblioteca.info.FoundInfo

/** Completa los juegos deseados que se escriben a mano con la carátula y, si están en Steam, su precio. */
class ManualWishes(
    private val find: suspend (title: String, steamAppId: Long?) -> FoundInfo?,
    private val steamOffers: suspend (List<Long>) -> List<Wish>,
) {
    suspend fun refresh(wishes: List<Wish>): List<Wish> {
        val found = wishes.map { wish ->
            val known = steamAppId(wish)
            val info = if (known == null) find(wish.title, null) else null
            wish.copy(coverUrl = wish.coverUrl ?: info?.coverUrl) to (known ?: info?.steamAppId)
        }
        val ids = found.mapNotNull { it.second }.distinct()
        val offers = if (ids.isEmpty()) emptyMap() else steamOffers(ids).associateBy { it.externalId }
        return found.map { (wish, id) ->
            val offer = offers[id?.toString()] ?: return@map wish
            wish.copy(
                url = offer.url,
                coverUrl = offer.coverUrl ?: wish.coverUrl,
                price = offer.price,
                fullPrice = offer.fullPrice,
                free = offer.free,
            )
        }
    }

    companion object {
        private val steamPage = Regex("store\\.steampowered\\.com/app/(\\d+)")

        fun steamAppId(wish: Wish): Long? = steamPage.find(wish.url)?.groupValues?.get(1)?.toLongOrNull()
    }
}
