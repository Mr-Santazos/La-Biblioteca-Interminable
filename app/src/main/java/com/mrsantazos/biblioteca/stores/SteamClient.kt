package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.data.Wish
import com.mrsantazos.biblioteca.data.WishSource
import com.mrsantazos.biblioteca.info.steamCover
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.Base64
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Biblioteca de Steam mediante GetOwnedGames de su Web API.
 *
 * Admite la clave oficial del usuario o el token que la propia web de Steam da a quien ha iniciado
 * sesión, que dura un día y se renueva con las cookies de esa sesión.
 */
class SteamClient(
    private val http: OkHttpClient,
    private val apiUrl: String = "https://api.steampowered.com",
    private val storeUrl: String = "https://store.steampowered.com",
    private val loginUrl: String = "https://login.steampowered.com",
) : StoreClient {
    override val store = Store.STEAM

    override val cookieUrls =
        listOf("https://store.steampowered.com", "https://login.steampowered.com", "https://steamcommunity.com")

    override fun webLogin() = WebLogin(LOGIN_URL) { url, cookies ->
        url.startsWith("https://store.steampowered.com/") &&
            cookies.get("https://store.steampowered.com")?.contains("steamLoginSecure=") == true
    }

    /** La web ya ha iniciado la sesión y sus cookies están en [http]; [code] no hace falta. */
    override suspend fun login(code: String): Credentials = withName(webSession())

    private suspend fun webSession(): Credentials {
        val token = webToken("$storeUrl$TOKEN_PATH")
            // La sesión de la tienda dura un día, pero la de acceso dura meses y sabe renovarla.
            ?: webToken("$loginUrl/jwt/refresh?redir=${URLEncoder.encode("$storeUrl$TOKEN_PATH", "UTF-8")}")
            ?: throw LoginRequiredException("La sesión de Steam ha caducado")
        val claims = runCatching {
            json.parseToJsonElement(String(Base64.getUrlDecoder().decode(token.split('.')[1]))).jsonObject
        }.getOrElse { throw StoreException("Steam ha devuelto un token inesperado") }
        val steamId = claims["sub"]?.jsonPrimitive?.contentOrNull
            ?: throw StoreException("Steam no ha indicado la cuenta")
        return Credentials(
            accountId = steamId,
            accessToken = token,
            expiresAt = (claims["exp"]?.jsonPrimitive?.longOrNull ?: 0) * 1000,
        )
    }

    private suspend fun webToken(url: String): String? = try {
        tokenFrom(http.fetchText(Request.Builder().url(url).build()))
    } catch (e: HttpStatusException) {
        if (e.code >= 500 || e.code == 429) throw e
        null
    }

    suspend fun loginWithKey(steamId: String, apiKey: String): Credentials {
        val credentials = Credentials(accountId = steamId.trim(), apiKey = apiKey.trim())
        if (!credentials.accountId.matches(Regex("\\d{17}"))) {
            throw StoreException("El SteamID son 17 cifras y empieza por 7656")
        }
        return withName(credentials)
    }

    private suspend fun withName(credentials: Credentials): Credentials {
        val response = call("ISteamUser/GetPlayerSummaries/v2", credentials) {
            addQueryParameter("steamids", credentials.accountId)
        }
        val name = decode<Envelope<Players>>(response, "Steam").response.players.firstOrNull()?.name
        return credentials.copy(displayName = name.orEmpty())
    }

    override suspend fun refresh(credentials: Credentials): Credentials {
        if (credentials.apiKey.isNotEmpty() || credentials.isFresh()) return credentials
        return webSession().copy(displayName = credentials.displayName)
    }

    override suspend fun library(credentials: Credentials, knownIds: Set<String>): StoreLibrary {
        val response = call("IPlayerService/GetOwnedGames/v1", credentials) {
            addQueryParameter("steamid", credentials.accountId)
            addQueryParameter("include_appinfo", "true")
            addQueryParameter("include_played_free_games", "true")
        }
        // Con el perfil privado, Steam no da error: contesta sin la lista de juegos.
        val owned = decode<Envelope<OwnedGames>>(response, "Steam").response
        if (owned.games == null && owned.count != 0) {
            throw StoreException("Steam no deja ver tus juegos: pon «Detalles de los juegos» en público")
        }
        val games = owned.games.orEmpty().filter { it.name.isNotBlank() }.map {
            ExternalGame(
                externalId = it.appId.toString(),
                title = it.name,
                playtimeMinutes = it.playtime,
                steamAppId = it.appId,
            )
        }
        return StoreLibrary(games, games.mapTo(HashSet()) { it.externalId })
    }

    /** La lista de deseos, con los precios de España. */
    suspend fun wishlist(credentials: Credentials): List<Wish> {
        val answer = call("IWishlistService/GetWishlist/v1", credentials) {
            addQueryParameter("steamid", credentials.accountId)
        }
        val ids = parseJson(answer, "Steam")["response"]["items"].items.mapNotNull { it["appid"].text.toLongOrNull() }
        return offers(ids)
    }

    /** El título y el precio de España de unos juegos de la tienda. No hace falta sesión. */
    suspend fun offers(ids: List<Long>): List<Wish> =
        ids.chunked(50).flatMap { chunk ->
            val query = chunk.joinToString(",") { """{"appid":$it}""" }
            val url = "$apiUrl/IStoreBrowseService/GetItems/v1/".toHttpUrl().newBuilder().addQueryParameter(
                "input_json",
                """{"ids":[$query],"context":{"language":"spanish","country_code":"ES"},""" +
                    """"data_request":{"include_assets":true,"include_basic_info":true}}""",
            ).build()
            http.fetchJson(Request.Builder().url(url).build())["response"]["store_items"].items.mapNotNull(::wish)
        }

    private fun wish(item: JsonElement): Wish? {
        val id = item["appid"].text
        val offer = item["best_purchase_option"]
        val price = offer["final_price_in_cents"].text.toIntOrNull()
        if (id.isEmpty() || item["name"].text.isBlank()) return null
        return Wish(
            source = WishSource.STEAM,
            externalId = id,
            title = item["name"].text,
            url = "https://store.steampowered.com/app/$id",
            coverUrl = steamCover(item),
            price = price,
            fullPrice = offer["original_price_in_cents"].text.toIntOrNull() ?: price,
            free = item["is_free"].text == "true",
        )
    }

    private suspend fun call(
        path: String,
        credentials: Credentials,
        params: okhttp3.HttpUrl.Builder.() -> Unit,
    ): String {
        val url = "$apiUrl/$path/".toHttpUrl().newBuilder().apply {
            if (credentials.apiKey.isNotEmpty()) {
                addQueryParameter("key", credentials.apiKey)
            } else {
                addQueryParameter("access_token", credentials.accessToken)
            }
            params()
        }.build()
        return try {
            http.fetchText(Request.Builder().url(url).build())
        } catch (e: HttpStatusException) {
            if (e.code == 401 || e.code == 403) {
                throw LoginRequiredException("Steam ha rechazado la sesión o la clave")
            }
            throw e
        }
    }

    @Serializable private data class Envelope<T>(val response: T)

    @Serializable private data class Players(val players: List<Player> = emptyList())

    @Serializable private data class Player(@SerialName("personaname") val name: String = "")

    @Serializable
    private data class OwnedGames(
        @SerialName("game_count") val count: Int? = null,
        val games: List<OwnedGame>? = null,
    )

    @Serializable
    private data class OwnedGame(
        @SerialName("appid") val appId: Long,
        val name: String = "",
        @SerialName("playtime_forever") val playtime: Int = 0,
    )

    companion object {
        const val LOGIN_URL = "https://store.steampowered.com/login/"
        private const val TOKEN_PATH = "/pointssummary/ajaxgetasyncconfig"

        fun tokenFrom(body: String): String? = runCatching {
            json.parseToJsonElement(body).jsonObject["data"]?.jsonObject
                ?.get("webapi_token")?.jsonPrimitive?.contentOrNull
        }.getOrNull()?.ifBlank { null }
    }
}
