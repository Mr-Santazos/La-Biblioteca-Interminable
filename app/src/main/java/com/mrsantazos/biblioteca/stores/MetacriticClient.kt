package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.TitleNormalizer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Notas de Metacritic a través de las fichas de la tienda de Steam, que las incluyen.
 *
 * Metacritic no tiene API pública. Los juegos que no estén en Steam se quedan sin nota y se puede
 * escribir a mano.
 */
class MetacriticClient(
    private val http: OkHttpClient,
    private val storeUrl: String = "https://store.steampowered.com",
) {
    data class Result(val steamAppId: Long?, val score: Int?)

    suspend fun lookup(title: String, steamAppId: Long?): Result {
        val appId = steamAppId ?: search(title) ?: return Result(null, null)
        return Result(appId, score(appId))
    }

    /** Solo acepta la ficha cuyo título coincide: es mejor no dar nota que dar la de otro juego. */
    private suspend fun search(title: String): Long? {
        val wanted = TitleNormalizer.normalize(title)
        val url = "$storeUrl/api/storesearch/".toHttpUrl().newBuilder()
            .addQueryParameter("term", TitleNormalizer.searchable(title))
            .addQueryParameter("l", "english")
            .addQueryParameter("cc", "ES")
            .build()
        val body = http.fetchText(Request.Builder().url(url).build())
        return decode<SearchPage>(body, "Steam").items
            .firstOrNull { TitleNormalizer.normalize(it.name) == wanted }?.id
    }

    private suspend fun score(appId: Long): Int? {
        val url = "$storeUrl/api/appdetails?appids=$appId&filters=metacritic"
        val root = http.fetchJson(Request.Builder().url(url).build()) as? JsonObject
        val app = root?.get(appId.toString()) as? JsonObject
        // Si el juego no tiene nota, "data" es una lista vacía en vez de un objeto.
        val data = app?.get("data") as? JsonObject
        return (data?.get("metacritic") as? JsonObject)?.get("score")?.jsonPrimitive?.intOrNull
    }

    @Serializable private data class SearchPage(val items: List<Item> = emptyList())

    @Serializable private data class Item(val id: Long, val name: String = "")
}
