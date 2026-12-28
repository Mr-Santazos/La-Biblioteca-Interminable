package com.mrsantazos.biblioteca.info

import com.mrsantazos.biblioteca.data.TitleNormalizer
import com.mrsantazos.biblioteca.stores.HttpStatusException
import com.mrsantazos.biblioteca.stores.StoreException
import com.mrsantazos.biblioteca.stores.fetchJson
import com.mrsantazos.biblioteca.stores.get
import com.mrsantazos.biblioteca.stores.items
import com.mrsantazos.biblioteca.stores.jsonBody
import com.mrsantazos.biblioteca.stores.text
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

/** Minutos que se tarda en acabar la historia, hacerla con extras y completarlo todo. */
data class Duration(val main: Int?, val extra: Int?, val full: Int?)

/**
 * Duraciones de HowLongToBeat. No tiene API oficial: se usa el buscador de su web, como hace
 * https://github.com/jspenaq/hltb. Admite unas 60 búsquedas por minuto.
 */
class DurationClient(
    private val http: OkHttpClient,
    private val health: SourceHealth,
    private val baseUrl: String = "https://howlongtobeat.com",
) {
    private var token: String? = null

    suspend fun find(title: String): Duration? {
        val variants = TitleNormalizer.searchVariants(title)
        // Con el título completo y, si no está, con el más corto.
        for (variant in listOfNotNull(variants.firstOrNull(), variants.lastOrNull()).distinct()) {
            val wanted = TitleNormalizer.normalize(variant)
            val games = health.ask(SourceHealth.DURATIONS) { search(variant) }.orEmpty()
            games.find { game ->
                (listOf(game["game_name"].text) + game["game_alias"].text.split(','))
                    .any { it.isNotBlank() && TitleNormalizer.normalize(it) == wanted }
            }?.let { return duration(it) }
        }
        return null
    }

    private fun duration(game: JsonElement): Duration? {
        fun minutes(key: String) = game[key].text.toDoubleOrNull()?.let { (it / 60).toInt() }?.takeIf { it > 0 }
        return Duration(minutes("comp_main"), minutes("comp_plus"), minutes("comp_100"))
            .takeIf { it.main != null || it.extra != null || it.full != null }
    }

    private suspend fun search(text: String): List<JsonElement> {
        val saved = token
        return try {
            search(text, saved ?: newToken())
        } catch (e: HttpStatusException) {
            // Un permiso caduca pronto y deja de valer tras un aviso de ir más despacio.
            token = null
            if (e.code != 403 || saved == null) throw e
            search(text, newToken())
        }
    }

    private suspend fun newToken(): String {
        val answer = http.fetchJson(request("/api/search/site/init?t=${System.currentTimeMillis()}").build())
        return answer["token"].text.ifEmpty { throw StoreException("HowLongToBeat no ha dado permiso para buscar") }
            .also { token = it }
    }

    private suspend fun search(text: String, token: String): List<JsonElement> {
        val query = buildJsonObject {
            put("searchType", "games")
            putJsonArray("searchTerms") { text.split(' ').forEach { add(it) } }
            put("searchPage", 1)
            put("size", 20)
            putJsonObject("searchOptions") {
                putJsonObject("games") {
                    put("userId", 0)
                    put("platform", "")
                    put("sortCategory", "popular")
                    put("rangeCategory", "main")
                    putJsonObject("rangeTime") { put("min", 0); put("max", 0) }
                    putJsonObject("gameplay") { put("perspective", ""); put("flow", ""); put("genre", "") }
                    put("modifier", "")
                }
                putJsonObject("users") { put("sortCategory", "postcount") }
                putJsonObject("lists") { put("sortCategory", "follows") }
                put("filter", "")
                put("sort", 0)
                put("randomizer", 0)
            }
            put("useCache", true)
        }
        return http.fetchJson(
            request("/api/search/site").header("x-auth-token", token).post(jsonBody(query)).build(),
        )["data"].items
    }

    private fun request(path: String) = Request.Builder().url(baseUrl + path)
        .header("User-Agent", userAgentFor("howlongtobeat.com"))
        .header("Origin", baseUrl)
        .header("Referer", "$baseUrl/")
}
