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
 * Compras digitales de PS4 y PS5, leídas con la sesión de la web. Los juegos en disco no figuran como compra.
 *
 * El tiempo de juego solo lo da el servicio de la aplicación para móvil, con los datos de acceso que documenta
 * https://github.com/achievements-app/psn-api. Sony los rechaza a veces, así que es opcional.
 */
class PlayStationClient(
    private val http: OkHttpClient,
    private val authUrl: String = "https://ca.account.sony.com/api/authz/v3/oauth",
    private val signInUrl: String = LOGIN_URL,
    private val webUrl: String = "https://web.np.playstation.com/api/graphql/v1/op",
    private val mobileUrl: String = "https://m.np.playstation.com/api",
) : StoreClient {
    override val store = Store.PLAYSTATION
    override val cookieUrls = listOf("https://ca.account.sony.com", "https://my.account.sony.com", "https://web.np.playstation.com")

    // Hay que llegar al final: la cookie de Sony aparece antes que la de la web de PlayStation, que es la que vale.
    override fun webLogin() = WebLogin(LOGIN_URL) { url, _ ->
        url.startsWith("https://www.playstation.com/") || url.startsWith("https://io.playstation.com/")
    }

    override suspend fun login(code: String): Credentials {
        purchased() // Falla aquí si la sesión no vale.
        return Credentials(UNKNOWN_ACCOUNT)
    }

    override suspend fun refresh(credentials: Credentials) = credentials

    /** Con la cookie principal, que dura semanas, esta visita renueva la de la web, que dura mucho menos. */
    private suspend fun renewSession() {
        try {
            http.fetchText(Request.Builder().url(signInUrl).build())
        } catch (e: HttpStatusException) {
            // La página de destino da igual: las cookies llegan antes. Si falta la sesión, se verá al pedir la lista.
        }
    }

    private suspend fun purchased(): List<JsonElement> = try {
        purchasedNow()
    } catch (e: LoginRequiredException) {
        renewSession()
        purchasedNow()
    }

    private suspend fun mobileToken(): String {
        val url = "$authUrl/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("access_type", "offline")
            .addQueryParameter("client_id", CLIENT_ID)
            .addQueryParameter("redirect_uri", REDIRECT_URL)
            .addQueryParameter("response_type", "code")
            .addQueryParameter("scope", "psn:mobile.v2.core psn:clientapp")
            .build()
        // Responde con una redirección a la aplicación oficial; de ahí se saca el código.
        val location = runInterruptible(Dispatchers.IO) {
            http.newBuilder().followRedirects(false).build()
                .newCall(Request.Builder().url(url).build()).execute().use { it.header("Location") }
        }
        val code = location?.substringAfter('?', "")?.split('&')?.find { it.startsWith("code=") }
            ?.removePrefix("code=") ?: throw expired()
        val form = FormBody.Builder().add("grant_type", "authorization_code").add("code", code)
            .add("redirect_uri", REDIRECT_URL).add("token_format", "jwt").build()
        val body = send(
            Request.Builder().url("$authUrl/token")
                .header("Authorization", okhttp3.Credentials.basic(CLIENT_ID, CLIENT_SECRET))
                .post(form),
        )
        return body["access_token"].text.ifEmpty { throw expired() }
    }

    override suspend fun library(credentials: Credentials, knownIds: Set<String>): StoreLibrary {
        val purchased = purchased()
        val minutes = runCatching { playtime(mobileToken()) }.getOrDefault(emptyMap())
        val games = purchased.filter { it["name"].text.isNotBlank() }.map {
            val id = it["titleId"].text.ifEmpty { it["entitlementId"].text }
            ExternalGame(id, it["name"].text, it["image"]["url"].text.ifBlank { null }, minutes[id])
        }.distinctBy { it.externalId }
        return StoreLibrary(games, games.mapTo(HashSet()) { it.externalId })
    }

    private suspend fun purchasedNow(): List<JsonElement> {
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
                Request.Builder().url(url).header("x-apollo-operation-name", "pn_psn"),
            )
            // Sin sesión contesta con normalidad, pero sin la lista.
            val page = body["data"]["purchasedTitlesRetrieve"]["games"]
                ?: throw expired(body["errors"].items.firstOrNull()["message"].text)
            all += page.items
        } while (page.items.size == PAGE)
        return all
    }

    private suspend fun playtime(token: String): Map<String, Int> {
        val minutes = mutableMapOf<String, Int>()
        var offset = 0
        do {
            val body = send(
                Request.Builder()
                    .url("$mobileUrl/gamelist/v2/users/me/titles?categories=ps4_game,ps5_native_game&limit=200&offset=$offset")
                    .header("Authorization", "Bearer $token"),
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
        if (e.code in 400..403) throw expired(e.code.toString())
        throw e
    }

    private fun expired(detail: String = "") = LoginRequiredException(
        "PlayStation pide volver a iniciar sesión" + if (detail.isEmpty()) "" else " ($detail)",
    )

    private companion object {
        const val LOGIN_URL = "https://web.np.playstation.com/api/session/v1/signin?redirect_uri=" +
            "https://io.playstation.com/central/auth/login%3FpostSignInURL=https://www.playstation.com/home" +
            "%26cancelURL=https://www.playstation.com/home&smcid=web:pdc"
        const val CLIENT_ID = "09515159-7237-4370-9b40-3806e67c0891"
        const val CLIENT_SECRET = "ucPjka5tntB2KqsP"
        const val REDIRECT_URL = "com.scee.psxandroid.scecompcall://redirect"
        const val QUERY_HASH = "827a423f6a8ddca4107ac01395af2ec0eafd8396fc7fa204aaf9b7ed2eefa168"
        const val PAGE = 100
    }
}
