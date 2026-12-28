package com.mrsantazos.biblioteca.info

import com.mrsantazos.biblioteca.data.GameInfo
import com.mrsantazos.biblioteca.data.TitleNormalizer
import com.mrsantazos.biblioteca.stores.HttpStatusException
import com.mrsantazos.biblioteca.stores.StoreException
import com.mrsantazos.biblioteca.stores.fetchJson
import com.mrsantazos.biblioteca.stores.get
import com.mrsantazos.biblioteca.stores.items
import com.mrsantazos.biblioteca.stores.text
import com.mrsantazos.biblioteca.stores.unescapeHtml
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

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
) {
    suspend fun find(title: String, steamAppId: Long?): FoundInfo? {
        val appId = steamAppId ?: searchSteam(title)
        val steam = appId?.let { steamInfo(it) }
        if (steam?.info != null) return steam
        // Una copia de Steam retirada de la venta puede no tener ficha; Wikipedia completa lo que falte.
        val wikipedia = wikipediaInfo(title) ?: return steam
        return wikipedia.copy(steamAppId = appId, coverUrl = steam?.coverUrl ?: wikipedia.coverUrl)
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

    /** Carátula vertical. En los juegos recientes su dirección no se puede deducir y hay que preguntarla. */
    private suspend fun steamCover(appId: Long): String? = try {
        val assets = get("$steamApiUrl/IStoreBrowseService/GetItems/v1/") {
            addQueryParameter(
                "input_json",
                """{"ids":[{"appid":$appId}],"context":{"language":"spanish","country_code":"ES"},""" +
                    """"data_request":{"include_assets":true}}""",
            )
        }["response"]["store_items"].items.firstOrNull()["assets"]
        val file = assets["library_capsule_2x"].text.ifEmpty { assets["library_capsule"].text }
        val format = assets["asset_url_format"].text
        if (file.isEmpty() || format.isEmpty()) null else STEAM_ASSETS + format.replace("\${FILENAME}", file)
    } catch (e: HttpStatusException) {
        null
    } catch (e: StoreException) {
        null
    }

    private suspend fun wikipediaInfo(title: String): FoundInfo? {
        val wanted = TitleNormalizer.normalize(title)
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

    private suspend fun get(url: String, params: HttpUrl.Builder.() -> Unit): JsonElement =
        http.fetchJson(
            Request.Builder().url(url.toHttpUrl().newBuilder().apply(params).build())
                .header("User-Agent", "GameLibraryAndroid/1.0")
                .build(),
        )

    private companion object {
        const val STEAM_ASSETS = "https://shared.fastly.steamstatic.com/store_item_assets/"
    }
}
