package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.Store
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Base64

/**
 * Biblioteca de Steam mediante GetOwnedGames de su Web API.
 *
 * Admite la clave oficial del usuario o el token que la propia web de Steam da a quien ha iniciado
 * sesión. El token dura un día y no se puede renovar desde aquí: hay que volver a pasar por la web.
 */
class SteamClient(
    private val http: OkHttpClient,
    private val apiUrl: String = "https://api.steampowered.com",
) : StoreClient {
    override val store = Store.STEAM

    /** [code] es la respuesta de [TOKEN_URL]. */
    override suspend fun login(code: String): Credentials {
        val token = tokenFrom(code) ?: throw LoginRequiredException("Steam no ha iniciado la sesión")
        val claims = runCatching {
            json.parseToJsonElement(String(Base64.getUrlDecoder().decode(token.split('.')[1]))).jsonObject
        }.getOrElse { throw StoreException("Steam ha devuelto un token inesperado") }
        val steamId = claims["sub"]?.jsonPrimitive?.contentOrNull
            ?: throw StoreException("Steam no ha indicado la cuenta")
        return withName(
            Credentials(
                accountId = steamId,
                accessToken = token,
                expiresAt = (claims["exp"]?.jsonPrimitive?.longOrNull ?: 0) * 1000,
            ),
        )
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
        val expired = credentials.apiKey.isEmpty() &&
            credentials.expiresAt < System.currentTimeMillis() + EXPIRY_MARGIN_MS
        if (expired) throw LoginRequiredException("La sesión de Steam ha caducado")
        return credentials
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
        const val TOKEN_URL = "https://store.steampowered.com/pointssummary/ajaxgetasyncconfig"

        fun tokenFrom(body: String): String? = runCatching {
            json.parseToJsonElement(body).jsonObject["data"]?.jsonObject
                ?.get("webapi_token")?.jsonPrimitive?.contentOrNull
        }.getOrNull()?.ifBlank { null }
    }
}
