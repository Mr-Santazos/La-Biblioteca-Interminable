package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Duration

/**
 * Compras digitales de PS4 y PS5, con los datos de acceso de la aplicación oficial para móvil, tal y como
 * los documenta https://github.com/achievements-app/psn-api. Los juegos en disco no figuran como compra.
 */
class PlayStationClient(
    private val http: OkHttpClient,
    private val authUrl: String = "https://ca.account.sony.com/api/authz/v3/oauth",
    private val webUrl: String = "https://web.np.playstation.com/api/graphql/v1/op",
    private val mobileUrl: String = "https://m.np.playstation.com/api",
) : StoreClient {
    override val store = Store.PLAYSTATION
    override val cookieUrls = listOf("https://ca.account.sony.com", "https://my.account.sony.com", "https://web.np.playstation.com")

    override fun webLogin() = WebLogin(LOGIN_URL) { _, cookies ->
        cookies.get("https://ca.account.sony.com/api/v1/ssocookie")?.contains("npsso=") == true
    }

    override suspend fun login(code: String): Credentials {
        val url = "$authUrl/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("access_type", "offline")
            .addQueryParameter("client_id", CLIENT_ID)
            .addQueryParameter("redirect_uri", REDIRECT_URL)
            .addQueryParameter("response_type", "code")
            .addQueryParameter("scope", SCOPE)
            .build()
        // Responde con una redirección a la aplicación oficial; de ahí se saca el código.
        val location = runInterruptible(Dispatchers.IO) {
            http.newBuilder().followRedirects(false).build()
                .newCall(Request.Builder().url(url).build()).execute().use { it.header("Location") }
        }
        val access = location?.substringAfter('?', "")?.split('&')?.find { it.startsWith("code=") }
            ?.removePrefix("code=") ?: throw expired()
        return token("authorization_code", "code", access)
    }

    override suspend fun refresh(credentials: Credentials): Credentials =
        if (credentials.isFresh()) {
            credentials
        } else {
            token("refresh_token", "refresh_token", credentials.refreshToken).copy(accountId = credentials.accountId)
        }

    private suspend fun token(grant: String, field: String, value: String): Credentials {
        val form = FormBody.Builder().add("grant_type", grant).add(field, value).add("token_format", "jwt")
            .add(if (field == "code") "redirect_uri" else "scope", if (field == "code") REDIRECT_URL else SCOPE)
            .build()
        val body = send(
            Request.Builder().url("$authUrl/token")
                .header("Authorization", okhttp3.Credentials.basic(CLIENT_ID, CLIENT_SECRET))
                .post(form),
        )
        return Credentials(
            accountId = UNKNOWN_ACCOUNT,
            accessToken = body["access_token"].text.ifEmpty { throw expired() },
            refreshToken = body["refresh_token"].text,
            expiresAt = System.currentTimeMillis() + (body["expires_in"].text.toLongOrNull() ?: 3600) * 1000,
        )
    }

    override suspend fun library(credentials: Credentials, knownIds: Set<String>): StoreLibrary {
        val purchased = purchased(credentials)
        val minutes = runCatching { playtime(credentials) }.getOrDefault(emptyMap())
        val games = purchased.filter { it["name"].text.isNotBlank() }.map {
            val id = it["titleId"].text.ifEmpty { it["entitlementId"].text }
            ExternalGame(id, it["name"].text, it["image"]["url"].text.ifBlank { null }, minutes[id])
        }.distinctBy { it.externalId }
        return StoreLibrary(games, games.mapTo(HashSet()) { it.externalId })
    }

    private suspend fun purchased(credentials: Credentials): List<JsonElement> {
        val all = mutableListOf<JsonElement>()
        do {
            val url = webUrl.toHttpUrl().newBuilder()
                .addQueryParameter("operationName", "getPurchasedGameList")
                .addQueryParameter(
                    "variables",
                    """{"isActive":true,"platform":["ps4","ps5"],"size":$PAGE,"start":${all.size},""" +
                        """"sortBy":"ACTIVE_DATE","sortDirection":"desc"}""",
                )
                .addQueryParameter("extensions", """{"persistedQuery":{"version":1,"sha256Hash":"$QUERY_HASH"}}""")
                .build()
            val body = send(
                Request.Builder().url(url).header("x-apollo-operation-name", "pn_psn")
                    .header("Authorization", "Bearer ${credentials.accessToken}"),
            )
            val page = body["data"]["purchasedTitlesRetrieve"]["games"]
                ?: throw StoreException("PlayStation no ha devuelto la lista de juegos")
            all += page.items
        } while (page.items.size == PAGE)
        return all
    }

    private suspend fun playtime(credentials: Credentials): Map<String, Int> {
        val minutes = mutableMapOf<String, Int>()
        var offset = 0
        do {
            val body = send(
                Request.Builder()
                    .url("$mobileUrl/gamelist/v2/users/me/titles?categories=ps4_game,ps5_native_game&limit=200&offset=$offset")
                    .header("Authorization", "Bearer ${credentials.accessToken}"),
            )
            body["titles"].items.forEach { title ->
                val played = runCatching { Duration.parse(title["playDuration"].text).toMinutes().toInt() }
                minutes[title["titleId"].text] = played.getOrDefault(0)
            }
            val next = body["nextOffset"].text.toIntOrNull() ?: 0
            val more = next > offset
            offset = next
        } while (more)
        return minutes
    }

    private suspend fun send(request: Request.Builder): JsonElement = try {
        http.fetchJson(request.build())
    } catch (e: HttpStatusException) {
        if (e.code in 400..403) throw expired()
        throw e
    }

    private fun expired() = LoginRequiredException("PlayStation pide volver a iniciar sesión")

    private companion object {
        const val LOGIN_URL = "https://web.np.playstation.com/api/session/v1/signin?redirect_uri=" +
            "https://io.playstation.com/central/auth/login%3FpostSignInURL=https://www.playstation.com/home" +
            "%26cancelURL=https://www.playstation.com/home&smcid=web:pdc"
        const val CLIENT_ID = "09515159-7237-4370-9b40-3806e67c0891"
        const val CLIENT_SECRET = "ucPjka5tntB2KqsP"
        const val REDIRECT_URL = "com.scee.psxandroid.scecompcall://redirect"
        const val SCOPE = "psn:mobile.v2.core psn:clientapp"
        const val QUERY_HASH = "827a423f6a8ddca4107ac01395af2ec0eafd8396fc7fa204aaf9b7ed2eefa168"
        const val PAGE = 100
    }
}
