package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.Store
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Biblioteca de GOG.
 *
 * No hay API oficial; se usa la de GOG Galaxy, documentada por la comunidad en
 * https://gogapidocs.readthedocs.io.
 */
class GogClient(
    private val http: OkHttpClient,
    private val authUrl: String = "https://auth.gog.com",
    private val accountUrl: String = "https://embed.gog.com",
) : StoreClient {
    override val store = Store.GOG

    override val cookieUrls = listOf("https://www.gog.com", "https://login.gog.com", "https://auth.gog.com")

    override fun webLogin() = WebLogin(LOGIN_URL) { url, _ -> url.startsWith(REDIRECT_PAGE) && codeFrom(url) != null }

    override suspend fun login(code: String): Credentials {
        val clean = codeFrom(code) ?: throw StoreException("Esa dirección no contiene un código de GOG")
        val credentials = token("authorization_code") {
            addQueryParameter("code", clean)
            addQueryParameter("redirect_uri", REDIRECT_URL)
        }
        val name = runCatching {
            parseJson(get("$accountUrl/userData.json", credentials), "GOG")
                .jsonObject["username"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()
        return credentials.copy(displayName = name.orEmpty())
    }

    override suspend fun refresh(credentials: Credentials): Credentials =
        if (credentials.isFresh()) {
            credentials
        } else {
            token("refresh_token") { addQueryParameter("refresh_token", credentials.refreshToken) }
                .copy(displayName = credentials.displayName)
        }

    private suspend fun token(grant: String, params: okhttp3.HttpUrl.Builder.() -> Unit): Credentials {
        val url = "$authUrl/token".toHttpUrl().newBuilder()
            .addQueryParameter("client_id", CLIENT_ID)
            .addQueryParameter("client_secret", CLIENT_SECRET)
            .addQueryParameter("grant_type", grant)
            .apply(params)
            .build()
        val body = try {
            http.fetchText(Request.Builder().url(url).build())
        } catch (e: HttpStatusException) {
            if (e.code in 400..403) throw LoginRequiredException("GOG pide volver a iniciar sesión")
            throw e
        }
        val token = decode<Token>(body, "GOG")
        return Credentials(
            accountId = token.userId,
            accessToken = token.accessToken,
            refreshToken = token.refreshToken,
            expiresAt = System.currentTimeMillis() + token.expiresIn * 1000,
        )
    }

    override suspend fun library(credentials: Credentials, knownIds: Set<String>): StoreLibrary {
        val products = mutableListOf<Product>()
        var page = 1
        do {
            val body = get("$accountUrl/account/getFilteredProducts?mediaType=1&page=$page", credentials)
            val result = decode<ProductPage>(body, "GOG")
            products += result.products
            page++
        } while (page <= result.totalPages)

        val games = products.filter { it.isGame && it.title.isNotBlank() }.map {
            ExternalGame(
                externalId = it.id.toString(),
                title = it.title,
                coverUrl = it.image.ifBlank { null }?.let { image -> "https:${image.removePrefix("https:")}_196.jpg" },
            )
        }
        return StoreLibrary(games, games.mapTo(HashSet()) { it.externalId })
    }

    private suspend fun get(url: String, credentials: Credentials): String {
        val body = try {
            http.fetchText(
                Request.Builder().url(url).header("Authorization", "Bearer ${credentials.accessToken}").build(),
            )
        } catch (e: HttpStatusException) {
            if (e.code == 401 || e.code == 403) throw LoginRequiredException("GOG pide volver a iniciar sesión")
            throw e
        }
        // Sin sesión válida, GOG redirige a su página de acceso en vez de dar un error.
        if (body.trimStart().startsWith("<")) throw LoginRequiredException("GOG pide volver a iniciar sesión")
        return body
    }

    @Serializable
    private data class Token(
        @SerialName("access_token") val accessToken: String,
        @SerialName("refresh_token") val refreshToken: String,
        @SerialName("expires_in") val expiresIn: Long,
        @SerialName("user_id") val userId: String,
    )

    @Serializable
    private data class ProductPage(val totalPages: Int = 1, val products: List<Product> = emptyList())

    @Serializable
    private data class Product(
        val id: Long,
        val title: String = "",
        val image: String = "",
        val isGame: Boolean = true,
    )

    companion object {
        private const val CLIENT_ID = "46899977096215655"
        private const val CLIENT_SECRET = "9d85c43b1482497dbbce61f6e4aa173a433796eeae2ca8c5f6129f2dc4de46d9"

        private const val REDIRECT_PAGE = "https://embed.gog.com/on_login_success"
        const val REDIRECT_URL = "https://embed.gog.com/on_login_success?origin=client"
        const val LOGIN_URL = "https://auth.gog.com/auth?client_id=$CLIENT_ID" +
            "&redirect_uri=https%3A%2F%2Fembed.gog.com%2Fon_login_success%3Forigin%3Dclient" +
            "&response_type=code&layout=client2"

        /** Acepta el código suelto o la dirección completa en la que termina el acceso. */
        fun codeFrom(text: String): String? {
            val clean = text.trim()
            clean.toHttpUrlOrNull()?.let { return it.queryParameter("code")?.ifBlank { null } }
            return clean.takeIf { it.matches(Regex("[\\w-]{20,}")) }
        }
    }
}
