package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.Store
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Juegos de Xbox a partir del historial de la cuenta: Microsoft no da la lista de compras, así que solo
 * aparecen los que se han abierto alguna vez. El acceso es el de https://github.com/JosefNemec/PlayniteExtensions.
 */
class XboxClient(
    private val http: OkHttpClient,
    private val liveUrl: String = "https://login.live.com",
    private val userAuthUrl: String = "https://user.auth.xboxlive.com",
    private val xstsUrl: String = "https://xsts.auth.xboxlive.com",
    private val titlesUrl: String = "https://titlehub.xboxlive.com",
    private val statsUrl: String = "https://userstats.xboxlive.com",
) : StoreClient {
    override val store = Store.XBOX
    override val cookieUrls = listOf("https://login.live.com", "https://live.com")

    private class XboxSession(val authorization: String, val xuid: String, val gamertag: String)

    override fun webLogin(): WebLogin {
        val url = "https://login.live.com/oauth20_authorize.srf".toHttpUrl().newBuilder()
            .addQueryParameter("client_id", CLIENT_ID)
            .addQueryParameter("response_type", "code")
            .addQueryParameter("approval_prompt", "auto")
            .addQueryParameter("scope", SCOPE)
            .addQueryParameter("redirect_uri", REDIRECT_URL)
            .build()
        return WebLogin(url.toString()) { page, _ -> page.startsWith(REDIRECT_URL) && codeFrom(page) != null }
    }

    private fun codeFrom(url: String) = url.trim().toHttpUrlOrNull()?.queryParameter("code")?.ifBlank { null }

    override suspend fun login(code: String): Credentials {
        val clean = codeFrom(code) ?: throw StoreException("Esa dirección no contiene un código de Xbox")
        val credentials = token("authorization_code", "code", clean)
        val session = xboxSession(credentials)
        return credentials.copy(accountId = session.xuid, displayName = session.gamertag)
    }

    override suspend fun refresh(credentials: Credentials): Credentials =
        if (credentials.isFresh()) {
            credentials
        } else {
            token("refresh_token", "refresh_token", credentials.refreshToken)
                .copy(accountId = credentials.accountId, displayName = credentials.displayName)
        }

    private suspend fun token(grant: String, field: String, value: String): Credentials {
        val form = FormBody.Builder().add("grant_type", grant).add(field, value).add("scope", SCOPE)
            .add("client_id", CLIENT_ID).add("redirect_uri", REDIRECT_URL).build()
        val body = send(Request.Builder().url("$liveUrl/oauth20_token.srf").post(form))
        return Credentials(
            accountId = "",
            accessToken = body["access_token"].text.ifEmpty { throw expired() },
            refreshToken = body["refresh_token"].text,
            expiresAt = System.currentTimeMillis() + (body["expires_in"].text.toLongOrNull() ?: 3600) * 1000,
        )
    }

    /** La cuenta de Microsoft se cambia por una de usuario de Xbox, y esta por un permiso de lectura. */
    private suspend fun xboxSession(credentials: Credentials): XboxSession {
        val user = authorize("$userAuthUrl/user/authenticate", "http://auth.xboxlive.com") {
            put("AuthMethod", "RPS")
            put("SiteName", "user.auth.xboxlive.com")
            put("RpsTicket", "d=${credentials.accessToken}")
        }
        val access = authorize("$xstsUrl/xsts/authorize", "http://xboxlive.com") {
            put("SandboxId", "RETAIL")
            putJsonArray("UserTokens") { add(user["Token"].text) }
        }
        val claims = access["DisplayClaims"]["xui"].items.firstOrNull()
        val xuid = claims["xid"].text.ifEmpty { throw StoreException("Esta cuenta de Microsoft no tiene perfil de Xbox") }
        return XboxSession("XBL3.0 x=${claims["uhs"].text};${access["Token"].text}", xuid, claims["gtg"].text)
    }

    private suspend fun authorize(
        url: String,
        party: String,
        properties: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit,
    ): JsonElement {
        val content: JsonObject = buildJsonObject {
            put("RelyingParty", party)
            put("TokenType", "JWT")
            putJsonObject("Properties", properties)
        }
        return send(Request.Builder().url(url).header("x-xbl-contract-version", "1").post(jsonBody(content)))
    }

    override suspend fun library(credentials: Credentials, knownIds: Set<String>): StoreLibrary {
        val session = xboxSession(credentials)
        val history = send(
            request("$titlesUrl/users/xuid(${session.xuid})/titles/titlehistory/decoration/detail", session),
        )["titles"] ?: throw StoreException("Xbox no ha devuelto la lista de juegos")
        val titles = history.items.filter { it["type"].text == "Game" && it["name"].text.isNotBlank() }
        val minutes = runCatching { playtime(titles.map { it["titleId"].text }, session) }.getOrDefault(emptyMap())
        val games = titles.map {
            val id = it["titleId"].text
            ExternalGame(
                externalId = id,
                title = it["name"].text,
                coverUrl = it["displayImage"].text.replace("http://", "https://").ifBlank { null },
                playtimeMinutes = minutes[id],
            )
        }.distinctBy { it.externalId }
        return StoreLibrary(games, games.mapTo(HashSet()) { it.externalId })
    }

    private suspend fun playtime(titleIds: List<String>, session: XboxSession): Map<String, Int> {
        val content = buildJsonObject {
            put("arrangebyfield", "xuid")
            putJsonArray("stats") {
                titleIds.forEach { addJsonObject { put("name", "MinutesPlayed"); put("titleid", it) } }
            }
            putJsonArray("xuids") { add(session.xuid) }
        }
        val body = send(request("$statsUrl/batch", session).post(jsonBody(content)))
        return body["statlistscollection"].items.firstOrNull()["stats"].items
            .associate { it["titleid"].text to (it["value"].text.toIntOrNull() ?: 0) }
    }

    private fun request(url: String, session: XboxSession) = Request.Builder().url(url)
        .header("x-xbl-contract-version", "2")
        .header("Authorization", session.authorization)
        .header("Accept-Language", "en-US") // En inglés, para que el título coincida con las demás tiendas.

    private suspend fun send(request: Request.Builder): JsonElement = try {
        http.fetchJson(request.build())
    } catch (e: HttpStatusException) {
        if (e.code in 400..403) throw expired()
        throw e
    }

    private fun expired() = LoginRequiredException("Xbox pide volver a iniciar sesión")

    private companion object {
        const val CLIENT_ID = "38cd2fa8-66fd-4760-afb2-405eb65d5b0c"
        const val REDIRECT_URL = "https://login.live.com/oauth20_desktop.srf"
        const val SCOPE = "Xboxlive.signin Xboxlive.offline_access"
    }
}
