package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Biblioteca de EA con la sesión de su web y el servicio que usa EA app, tal y como los usa
 * https://github.com/1959771708/ea-library-export. No es una API oficial.
 */
class EaClient(
    private val http: OkHttpClient,
    private val accountsUrl: String = "https://accounts.ea.com",
    private val apiUrl: String = "https://service-aggregation-layer.juno.ea.com/graphql",
) : StoreClient {
    override val store = Store.EA
    override val cookieUrls = listOf("https://accounts.ea.com/connect", "https://signin.ea.com", "https://www.ea.com")

    // Se empieza en la página de acceso, que solo lleva a la portada después de entrar.
    override fun webLogin() = WebLogin(LOGIN_URL) { url, _ -> url.startsWith("https://www.ea.com/") }

    override suspend fun login(code: String): Credentials {
        val session = token()
        val player = query(session, "query { me { player { pd displayName } } }")["me"]["player"]
        return session.copy(
            accountId = player["pd"].text.ifEmpty { UNKNOWN_ACCOUNT },
            displayName = player["displayName"].text,
        )
    }

    override suspend fun refresh(credentials: Credentials): Credentials =
        if (credentials.isFresh()) {
            credentials
        } else {
            token().copy(accountId = credentials.accountId, displayName = credentials.displayName)
        }

    /** Las cookies de la sesión web se cambian por un token de unas horas, que llega en la dirección de vuelta. */
    private suspend fun token(): Credentials {
        val url = "$accountsUrl/connect/auth?client_id=DX_DROP_JS_WEB_APP&response_type=token&prompt=none" +
            "&redirect_uri=https%3A%2F%2Fwww.ea.com%2Fstatic-pages%2Fauth.html"
        // Se siguen las redirecciones a mano porque la página de vuelta no hace falta cargarla.
        val direct = http.newBuilder().followRedirects(false).build()
        var next = url.toHttpUrl()
        repeat(MAX_REDIRECTS) {
            next = runInterruptible(Dispatchers.IO) {
                direct.newCall(Request.Builder().url(next).build()).execute().use { response ->
                    if (response.code >= 500) throw HttpStatusException(response.code, next.host)
                    response.header("Location")?.let(next::resolve)
                }
            } ?: throw expired()
            val answer = "https://ea/?${next.encodedFragment.orEmpty()}".toHttpUrl()
            answer.queryParameter("error")?.let { throw expired(" ($it)") }
            answer.queryParameter("access_token")?.let { token ->
                val seconds = answer.queryParameter("expires_in")?.toLongOrNull() ?: 3600
                return Credentials(
                    UNKNOWN_ACCOUNT,
                    accessToken = token,
                    expiresAt = System.currentTimeMillis() + seconds * 1000,
                )
            }
        }
        throw expired()
    }

    override suspend fun library(credentials: Credentials, knownIds: Set<String>): StoreLibrary {
        val owned = query(credentials, GAMES_QUERY)["me"]["ownedGameProducts"]["items"]
            ?: throw StoreException("EA no ha devuelto la lista de juegos")
        val games = owned.items.mapNotNull {
            val product = it["product"]
            val title = product["name"].text.ifBlank { product["baseItem"]["title"].text }
            val isGame = product["baseItem"]["gameType"].text.let { type -> type.isEmpty() || type == "BASE_GAME" }
            val id = product["gameSlug"].text.ifEmpty { it["originOfferId"].text }
            val isTrial = product["trialDetails"]["trialType"].text.isNotEmpty()
            if (!isGame || isTrial || title.isBlank() || id.isEmpty()) null else ExternalGame(id, title)
        }.distinctBy { it.externalId }
        return StoreLibrary(games, games.mapTo(HashSet()) { it.externalId })
    }

    private suspend fun query(credentials: Credentials, query: String): JsonElement? {
        val request = Request.Builder().url(apiUrl.toHttpUrl().newBuilder().addQueryParameter("query", query).build())
            .header("Authorization", "Bearer ${credentials.accessToken}")
            .header("x-client-id", "EAX-JUNO-CLIENT")
            .build()
        val body = try {
            http.fetchJson(request)
        } catch (e: HttpStatusException) {
            if (e.code == 401 || e.code == 403) throw expired(" (${e.code})")
            throw e
        }
        return body["data"]
    }

    private fun expired(detail: String = "") = LoginRequiredException("EA pide volver a iniciar sesión$detail")

    private companion object {
        // Solo los comprados en EA: los de Steam y Epic ya llegan por su tienda.
        const val GAMES_QUERY = "query { me { ownedGameProducts(storefronts: [EA], locale: \"DEFAULT\", " +
            "paging: {limit: 9999, next: null}, orderBy: {field: NAME, direction: ASC}) { " +
            "items { originOfferId product { name gameSlug trialDetails { trialType } " +
            "baseItem(availabilities: [VISIBLE]) { title gameType } } } } } }"
        const val LOGIN_URL = "https://accounts.ea.com/connect/auth?response_type=code&client_id=EADOTCOM-WEB-SERVER" +
            "&display=junoWeb/login&release_type=prod&redirect_uri=https%3A%2F%2Fwww.ea.com%2F"
        const val MAX_REDIRECTS = 5
    }
}
