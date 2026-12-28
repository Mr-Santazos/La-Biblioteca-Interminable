package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.Store
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request

/** Biblioteca de EA con la sesión de su web y el servicio que usa EA app. No es una API oficial. */
class EaClient(
    private val http: OkHttpClient,
    private val accountsUrl: String = "https://accounts.ea.com",
    private val apiUrl: String = "https://service-aggregation-layer.juno.ea.com/graphql",
) : StoreClient {
    override val store = Store.EA
    override val cookieUrls = listOf("https://accounts.ea.com", "https://signin.ea.com", "https://www.ea.com")

    override fun webLogin() = WebLogin("https://www.ea.com/login") { url, cookies ->
        url.startsWith("https://www.ea.com/") &&
            cookies.get("https://accounts.ea.com").orEmpty().let { "remid=" in it || "sid=" in it }
    }

    override suspend fun login(code: String): Credentials {
        val session = token()
        val player = query(session, "query { me { id: pd player { displayName } } }")["me"]
        return session.copy(
            accountId = player["id"].text.ifEmpty { UNKNOWN_ACCOUNT },
            displayName = player["player"]["displayName"].text,
        )
    }

    override suspend fun refresh(credentials: Credentials): Credentials =
        if (credentials.isFresh()) {
            credentials
        } else {
            token().copy(accountId = credentials.accountId, displayName = credentials.displayName)
        }

    /** Las cookies de la sesión web se cambian por un token de unas horas. */
    private suspend fun token(): Credentials {
        val url = "$accountsUrl/connect/auth?client_id=ORIGIN_JS_SDK&response_type=token" +
            "&redirect_uri=nucleus:rest&prompt=none"
        val body = try {
            http.fetchJson(Request.Builder().url(url).build())
        } catch (e: HttpStatusException) {
            if (e.code in 400..403) throw expired()
            throw e
        }
        val token = body["access_token"].text.ifEmpty { throw expired() }
        val seconds = body["expires_in"].text.toLongOrNull() ?: 3600
        return Credentials(UNKNOWN_ACCOUNT, accessToken = token, expiresAt = System.currentTimeMillis() + seconds * 1000)
    }

    override suspend fun library(credentials: Credentials, knownIds: Set<String>): StoreLibrary {
        val owned = query(credentials, GAMES_QUERY)["me"]["ownedGameProducts"]["items"]
            ?: throw StoreException("EA no ha devuelto la lista de juegos")
        val games = owned.items.mapNotNull {
            val product = it["product"]
            val title = product["name"].text.ifBlank { product["baseItem"]["title"].text }
            val isGame = product["baseItem"]["gameType"].text.let { type -> type.isEmpty() || type == "BASE_GAME" }
            val id = product["gameSlug"].text.ifEmpty { it["originOfferId"].text }
            if (!isGame || title.isBlank() || id.isEmpty()) null else ExternalGame(id, title)
        }.distinctBy { it.externalId }
        return StoreLibrary(games, games.mapTo(HashSet()) { it.externalId })
    }

    private suspend fun query(credentials: Credentials, query: String): JsonElement? {
        val request = Request.Builder().url(apiUrl)
            .header("Authorization", "Bearer ${credentials.accessToken}")
            .post(jsonBody(buildJsonObject { put("query", query) }))
            .build()
        val body = try {
            http.fetchJson(request)
        } catch (e: HttpStatusException) {
            if (e.code == 401 || e.code == 403) throw expired()
            throw e
        }
        return body["data"]
    }

    private fun expired() = LoginRequiredException("EA pide volver a iniciar sesión")

    private companion object {
        // Solo los comprados en EA: los de Steam y Epic ya llegan por su tienda.
        const val GAMES_QUERY = "query { me { ownedGameProducts(locale: \"en_US\", entitlementEnabled: true, " +
            "storefronts: [EA], type: [DIGITAL_FULL_GAME, PACKAGED_FULL_GAME], platforms: [PC], " +
            "paging: {limit: 9999}) { items { originOfferId product { id name gameSlug " +
            "baseItem { title gameType } } } } } }"
    }
}
