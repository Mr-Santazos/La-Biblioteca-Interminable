package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.Store
import kotlinx.serialization.json.JsonElement
import okhttp3.OkHttpClient
import okhttp3.Request

/** Compras de itch.io, con la clave que cada usuario crea en su cuenta. */
class ItchClient(
    private val http: OkHttpClient,
    private val apiUrl: String = "https://api.itch.io",
) : StoreClient {
    override val store = Store.ITCH

    override fun webLogin(): WebLogin? = null

    /** [code] es la clave. */
    override suspend fun login(code: String): Credentials {
        val key = code.trim()
        val user = get("/profile", key)["user"]
        return Credentials(
            accountId = user["id"].text.ifEmpty { throw StoreException("itch.io no ha reconocido la clave") },
            displayName = user["display_name"].text.ifEmpty { user["username"].text },
            apiKey = key,
        )
    }

    override suspend fun refresh(credentials: Credentials) = credentials

    override suspend fun library(credentials: Credentials, knownIds: Set<String>): StoreLibrary {
        val games = mutableListOf<ExternalGame>()
        var page = 1
        do {
            val keys = get("/profile/owned-keys?page=$page", credentials.apiKey)["owned_keys"].items
            // itch.io vende también libros, música y herramientas.
            keys.map { it["game"] }
                .filter { it["classification"].text in setOf("", "game") && it["title"].text.isNotBlank() }
                .mapTo(games) { ExternalGame(it["id"].text, it["title"].text, it["cover_url"].text.ifBlank { null }) }
            page++
        } while (keys.isNotEmpty())
        val unique = games.distinctBy { it.externalId }
        return StoreLibrary(unique, unique.mapTo(HashSet()) { it.externalId })
    }

    private suspend fun get(path: String, key: String): JsonElement = try {
        http.fetchJson(Request.Builder().url(apiUrl + path).header("Authorization", key).build())
    } catch (e: HttpStatusException) {
        if (e.code in 400..403) throw LoginRequiredException("itch.io ha rechazado la clave")
        throw e
    }
}
