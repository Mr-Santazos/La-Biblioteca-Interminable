package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.Store
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant

/**
 * Biblioteca de Ubisoft Connect (antes Uplay), con la API de su propia web. El recorrido es el del
 * complemento de GOG Galaxy: https://github.com/FriendsOfGalaxy/galaxy-integration-uplay
 */
class UbisoftClient(
    private val http: OkHttpClient,
    private val apiUrl: String = "https://public-ubiservices.ubi.com",
) : StoreClient {
    override val store = Store.UBISOFT

    // La web guarda la sesión en su almacenamiento local, no en cookies.
    override fun webLogin() = WebLogin(LOGIN_URL, READ_SESSION, blankPage = READY_URL) { url, _ ->
        url.startsWith(READY_URL)
    }

    override val cookieUrls = listOf("https://connect.ubisoft.com")

    override suspend fun login(code: String): Credentials {
        val parts = parseJson(code, "Ubisoft").items
        fun field(name: String) = parts.firstNotNullOfOrNull { it[name].text.ifEmpty { null } }.orEmpty()
        val session = Credentials(
            accountId = field("userId"),
            displayName = field("nameOnPlatform"),
            accessToken = field("ticket"),
            refreshToken = field("rememberMeTicket"),
            sessionId = field("sessionId"),
        )
        if (session.accessToken.isEmpty() && session.refreshToken.isEmpty()) {
            // Los nombres, sin valores, bastan para saber si la web ha cambiado su forma de guardarla.
            val found = field("keys").ifEmpty { "nada" }
            throw LoginRequiredException("Ubisoft no ha entregado la sesión. Datos encontrados: $found")
        }
        return if (session.refreshToken.isEmpty()) session.copy(expiresAt = ticketEnd()) else refresh(session)
    }

    private fun ticketEnd() = System.currentTimeMillis() + 2 * 60 * 60 * 1000

    override suspend fun refresh(credentials: Credentials): Credentials {
        if (credentials.isFresh()) return credentials
        if (credentials.refreshToken.isEmpty()) throw expired()
        val body = send(
            request("/v3/profiles/sessions")
                .header("Authorization", "rm_v1 t=${credentials.refreshToken}")
                .post(jsonBody(buildJsonObject { put("rememberMe", true) })),
        )
        val ticket = body["ticket"].text.ifEmpty { throw expired() }
        return credentials.copy(
            accountId = body["userId"].text.ifEmpty { credentials.accountId },
            displayName = body["nameOnPlatform"].text.ifEmpty { credentials.displayName },
            accessToken = ticket,
            refreshToken = body["rememberMeTicket"].text.ifEmpty { credentials.refreshToken },
            sessionId = body["sessionId"].text,
            expiresAt = runCatching { Instant.parse(body["expiration"].text).toEpochMilli() }.getOrDefault(ticketEnd()),
        )
    }

    override suspend fun library(credentials: Credentials, knownIds: Set<String>): StoreLibrary {
        val body = send(
            request("/v1/profiles/me/uplay/graphql")
                .header("Authorization", "Ubi_v1 t=${credentials.accessToken}")
                .header("Ubi-SessionId", credentials.sessionId)
                .post(
                    jsonBody(
                        buildJsonObject {
                            put("operationName", "AllGames")
                            putJsonObject("variables") { }
                            put("query", QUERY)
                        },
                    ),
                ),
        )
        val owned = body["data"]["viewer"]["ownedGames"]["nodes"]
            ?: throw StoreException("Ubisoft no ha devuelto la lista de juegos")
        val games = owned.items.filter(::isOnPc).mapNotNull {
            val name = it["name"].text.ifBlank { return@mapNotNull null }
            ExternalGame(externalId = it["spaceId"].text.ifEmpty { it["id"].text }, title = name)
        }.distinctBy { it.externalId }
        return StoreLibrary(games, games.mapTo(HashSet()) { it.externalId })
    }

    /** Ubisoft lista también las copias de consola, que ya llegan por su propia tienda. */
    private fun isOnPc(game: JsonElement): Boolean {
        val groups = game["viewer"]["meta"]["ownedPlatformGroups"].items.flatMap { it.items.ifEmpty { listOf(it) } }
        return groups.isEmpty() || groups.any { it["type"].text.equals("PC", ignoreCase = true) }
    }

    private fun request(path: String) = Request.Builder().url(apiUrl + path).header("Ubi-AppId", APP_ID)

    private suspend fun send(request: Request.Builder): JsonElement = try {
        http.fetchJson(request.build())
    } catch (e: HttpStatusException) {
        if (e.code == 401 || e.code == 403) throw expired()
        throw e
    }

    private fun expired() = LoginRequiredException("Ubisoft pide volver a iniciar sesión")

    private companion object {
        const val APP_ID = "b8fde481-327d-4031-85ce-7c10a202a700"
        const val LOGIN_URL = "https://connect.ubisoft.com/login?appId=$APP_ID" +
            "&genomeId=fbd6791c-a6c6-4206-a75e-77234080b87b&lang=es-ES" +
            "&nextUrl=https:%2F%2Fconnect.ubisoft.com%2Fready"
        const val READY_URL = "https://connect.ubisoft.com/ready"

        /** Reúne los datos guardados que contienen parte de la sesión, estén bajo el nombre que estén. */
        const val READ_SESSION = """(function () {
            var found = [], keys = [];
            [localStorage, sessionStorage].forEach(function (storage) {
                for (var i = 0; i < storage.length; i++) {
                    keys.push(storage.key(i));
                    try {
                        var data = JSON.parse(storage.getItem(storage.key(i)));
                        if (data && (data.ticket || data.rememberMeTicket || data.userId)) found.push(data);
                    } catch (e) {}
                }
            });
            found.push({ keys: keys.join(', ') });
            return JSON.stringify(found);
        })()"""
        const val QUERY = "query AllGames { viewer { id ownedGames: games(filterBy: {isOwned: true}) { totalCount " +
            "nodes { id spaceId name viewer { meta { id ownedPlatformGroups { id name type } } } } } } }"
    }
}
