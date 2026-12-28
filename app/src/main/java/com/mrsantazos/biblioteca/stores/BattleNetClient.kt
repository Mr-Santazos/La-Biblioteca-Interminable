package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.Store
import kotlinx.serialization.json.JsonElement
import okhttp3.OkHttpClient
import okhttp3.Request

/** Juegos de Battle.net leídos de la página de la cuenta, con las cookies de la sesión web. */
class BattleNetClient(
    private val http: OkHttpClient,
    private val accountUrl: String = "https://account.battle.net",
) : StoreClient {
    override val store = Store.BATTLENET
    override val cookieUrls = listOf("https://account.battle.net", "https://eu.account.battle.net", "https://battle.net")

    // Se empieza por la petición de acceso: la página de la cuenta también se abre sin haber iniciado sesión.
    override fun webLogin() = WebLogin("https://account.battle.net/oauth2/authorization/account-settings") { url, _ ->
        url.substringBefore('?').trimEnd('/').let {
            it == "https://account.battle.net" || it == "https://account.battle.net/overview"
        }
    }

    override suspend fun login(code: String): Credentials {
        get("/api/games-and-subs") // Falla aquí si la sesión no vale.
        return Credentials(UNKNOWN_ACCOUNT)
    }

    /** Esta visita renueva las cookies mientras la sesión siga viva. */
    override suspend fun refresh(credentials: Credentials): Credentials {
        try {
            http.fetchText(Request.Builder().url("$accountUrl/oauth2/authorization/account-settings").build())
        } catch (e: HttpStatusException) {
            if (e.code >= 500) throw e
        }
        return credentials
    }

    override suspend fun library(credentials: Credentials, knownIds: Set<String>): StoreLibrary {
        val current = get("/api/games-and-subs")["gameAccounts"]
            ?: throw StoreException("Battle.net no ha devuelto la lista de juegos")
        val classic = get("/api/classic-games")["classicGames"]
        val games = current.items
            // Las cuentas de prueba no son juegos comprados.
            .filterNot { it["gameAccountStatus"].text.contains("trial", ignoreCase = true) }
            .map { ExternalGame(it["titleId"].text, it["localizedGameName"].text) } +
            classic.items.map { it["localizedGameName"].text }.map { ExternalGame("classic:$it", it) }
        val unique = games.filter { it.title.isNotBlank() && it.externalId.isNotEmpty() }.distinctBy { it.externalId }
        return StoreLibrary(unique, unique.mapTo(HashSet()) { it.externalId })
    }

    private suspend fun get(path: String): JsonElement {
        val text = try {
            http.fetchText(Request.Builder().url(accountUrl + path).header("Accept", "application/json").build())
        } catch (e: HttpStatusException) {
            if (e.code == 401 || e.code == 403) throw expired()
            throw e
        }
        if (text.trimStart().startsWith("<")) throw expired()
        return parseJson(text, "Battle.net")
    }

    private fun expired() = LoginRequiredException("Battle.net pide volver a iniciar sesión")
}
