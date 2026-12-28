package com.mrsantazos.biblioteca.info

import com.mrsantazos.biblioteca.data.GameInfo
import com.mrsantazos.biblioteca.data.TitleNormalizer
import com.mrsantazos.biblioteca.stores.HttpStatusException
import com.mrsantazos.biblioteca.stores.StoreException
import com.mrsantazos.biblioteca.stores.get
import com.mrsantazos.biblioteca.stores.items
import com.mrsantazos.biblioteca.stores.text
import com.mrsantazos.biblioteca.stores.unescapeHtml
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/** Lo que se ha averiguado de un juego. El `gameId` de [info] lo pone quien lo guarda. */
data class FoundInfo(
    val steamAppId: Long? = null,
    val metacritic: Int? = null,
    val coverUrl: String? = null,
    val info: GameInfo? = null,
)

/**
 * Busca carátula, descripción y nota de Metacritic.
 *
 * Primero en la tienda de Steam, que incluye la nota. Si el juego no está, por ejemplo por ser exclusivo
 * de consola, en Wikipedia. Ninguna de las dos pide clave.
 */
class GameInfoClient(
    private val http: OkHttpClient,
    private val storeUrl: String = "https://store.steampowered.com",
    private val steamApiUrl: String = "https://api.steampowered.com",
    private val wikipediaUrl: (lang: String) -> String = { "https://$it.wikipedia.org" },
    private val health: SourceHealth = SourceHealth(),
) {
    /** Solo falla si falla Steam: lo que no se encuentra allí puede no estar tampoco en Wikipedia. */
    suspend fun find(title: String, steamAppId: Long?): FoundInfo? {
        val steam = health.ask(SourceHealth.STEAM) { (steamAppId ?: searchSteam(title))?.let { steamInfo(it) } }
        if (steam?.info != null) return steam
        // Una copia de Steam retirada de la venta puede no tener ficha; Wikipedia completa lo que falte.
        val wikipedia = try {
            health.ask(SourceHealth.WIKIPEDIA) { wikipediaInfo(title) }
        } catch (e: SourceFailedException) {
            null
        } ?: return steam
        return wikipedia.copy(steamAppId = steam?.steamAppId ?: steamAppId, coverUrl = steam?.coverUrl ?: wikipedia.coverUrl)
    }

    /** Solo acepta la ficha cuyo título coincide: es mejor no dar datos que dar los de otro juego. */
    private suspend fun searchSteam(title: String): Long? {
        val wanted = TitleNormalizer.normalize(title)
        val body = get("$storeUrl/api/storesearch/") {
            addQueryParameter("term", TitleNormalizer.searchable(title))
            addQueryParameter("l", "english")
            addQueryParameter("cc", "ES")
        }
        return body["items"].items.firstOrNull { TitleNormalizer.normalize(it["name"].text) == wanted }
            ?.get("id").text.toLongOrNull()
    }

    private suspend fun steamInfo(appId: Long): FoundInfo {
        val data = get("$storeUrl/api/appdetails") {
            addQueryParameter("appids", appId.toString())
            addQueryParameter("l", "spanish")
            addQueryParameter("cc", "ES")
        }[appId.toString()]["data"]
        fun list(key: String) = data[key].items.joinToString(", ") { it.text }
        val name = data["name"].text
        return FoundInfo(
            steamAppId = appId,
            metacritic = data["metacritic"]["score"].text.toIntOrNull(),
            coverUrl = steamCover(appId) ?: data["header_image"].text.ifBlank { null },
            info = if (name.isEmpty()) {
                null
            } else {
                GameInfo(
                    gameId = 0,
                    description = unescapeHtml(data["short_description"].text).trim(),
                    genres = data["genres"].items.joinToString(", ") { it["description"].text },
                    developers = list("developers"),
                    publishers = list("publishers"),
                    releaseDate = data["release_date"]["date"].text,
                    screenshots = data["screenshots"].items.take(10).joinToString("\n") { it["path_full"].text },
                    source = "Steam",
                    sourceUrl = "https://store.steampowered.com/app/$appId",
                )
            },
        )
    }

    private suspend fun steamCover(appId: Long): String? = try {
        steamCovers(http, steamApiUrl, listOf(appId))[appId]
    } catch (e: HttpStatusException) {
        null
    } catch (e: StoreException) {
        null
    }

    private suspend fun wikipediaInfo(title: String): FoundInfo? {
        val wanted = TitleNormalizer.normalize(title)
        health.wikipediaTurn()
        val pages = get("${wikipediaUrl("en")}/w/api.php") {
            addQueryParameter("action", "query")
            addQueryParameter("format", "json")
            addQueryParameter("formatversion", "2")
            addQueryParameter("generator", "search")
            addQueryParameter("gsrsearch", "$title video game")
            addQueryParameter("gsrlimit", "5")
            addQueryParameter("prop", "pageimages|extracts|langlinks|info")
            addQueryParameter("piprop", "thumbnail")
            addQueryParameter("pithumbsize", "600")
            addQueryParameter("pilicense", "any") // Las carátulas son contenido con derechos.
            addQueryParameter("exintro", "1")
            addQueryParameter("explaintext", "1")
            addQueryParameter("lllang", "es")
            addQueryParameter("lllimit", "50")
            addQueryParameter("inprop", "url")
        }["query"]["pages"].items
        val page = pages.sortedBy { it["index"].text.toIntOrNull() ?: Int.MAX_VALUE }.firstOrNull {
            val name = it["title"].text.replace(Regex(" \\([^)]*\\)$"), "")
            TitleNormalizer.normalize(name) == wanted && it["extract"].text.contains("game", ignoreCase = true)
        } ?: return null

        val spanish = page["langlinks"].items.firstOrNull()["title"].text.ifEmpty { null }?.let { spanishExtract(it) }
        return FoundInfo(
            coverUrl = page["thumbnail"]["source"].text.ifBlank { null },
            info = GameInfo(
                gameId = 0,
                description = (spanish?.first ?: page["extract"].text).trim(),
                source = "Wikipedia",
                sourceUrl = spanish?.second ?: page["fullurl"].text,
            ),
        )
    }

    private suspend fun spanishExtract(title: String): Pair<String, String>? {
        health.wikipediaTurn()
        val page = get("${wikipediaUrl("es")}/w/api.php") {
            addQueryParameter("action", "query")
            addQueryParameter("format", "json")
            addQueryParameter("formatversion", "2")
            addQueryParameter("titles", title)
            addQueryParameter("redirects", "1")
            addQueryParameter("prop", "extracts|info")
            addQueryParameter("exintro", "1")
            addQueryParameter("explaintext", "1")
            addQueryParameter("inprop", "url")
        }["query"]["pages"].items.firstOrNull()
        return page["extract"].text.ifBlank { null }?.let { it to page["fullurl"].text }
    }

    private suspend fun get(url: String, params: HttpUrl.Builder.() -> Unit): JsonElement = http.getPublic(url, params = params)
}
