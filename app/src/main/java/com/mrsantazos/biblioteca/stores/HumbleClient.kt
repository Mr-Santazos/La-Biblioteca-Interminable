package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.Store
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Juegos que Humble deja descargar directamente. Las claves de Steam y otras tiendas no se cuentan: ya
 * aparecen en la tienda donde se canjean.
 */
class HumbleClient(
    private val http: OkHttpClient,
    private val baseUrl: String = "https://www.humblebundle.com",
) : StoreClient {
    override val store = Store.HUMBLE
    override val cookieUrls = listOf("https://www.humblebundle.com")

    override fun webLogin() = WebLogin("https://www.humblebundle.com/login?goto=%2Fhome%2Flibrary") { url, _ ->
        url.startsWith("https://www.humblebundle.com/home/library")
    }

    override suspend fun login(code: String): Credentials {
        orderKeys()
        return Credentials(UNKNOWN_ACCOUNT)
    }

    override suspend fun refresh(credentials: Credentials) = credentials

    private suspend fun orderKeys(): List<String> {
        val html = http.fetchText(Request.Builder().url("$baseUrl/home/library").build())
        val data = Regex("""id="user-home-json-data"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).find(html)
            ?: throw LoginRequiredException("Humble pide volver a iniciar sesión")
        return parseJson(data.groupValues[1].trim(), "Humble")["gamekeys"].items.map { it.text }
    }

    override suspend fun library(credentials: Credentials, knownIds: Set<String>): StoreLibrary {
        val games = orderKeys().chunked(40).flatMap { keys ->
            val query = keys.joinToString("") { "&gamekeys=$it" }
            val orders = http.fetchJson(Request.Builder().url("$baseUrl/api/v1/orders?all_tpkds=true$query").build())
            (orders as? JsonObject)?.values.orEmpty().flatMap { it["subproducts"].items }
        }.filter { product ->
            product["downloads"].items.any { it["platform"].text in GAME_PLATFORMS && it["download_struct"].items.isNotEmpty() }
        }.map {
            ExternalGame(it["machine_name"].text, it["human_name"].text, it["icon"].text.ifBlank { null })
        }.filter { it.title.isNotBlank() && it.externalId.isNotEmpty() }.distinctBy { it.externalId }
        return StoreLibrary(games, games.mapTo(HashSet()) { it.externalId })
    }

    private companion object {
        val GAME_PLATFORMS = setOf("windows", "mac", "linux", "android")
    }
}
