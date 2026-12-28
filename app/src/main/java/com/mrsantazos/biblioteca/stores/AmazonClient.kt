package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.Store
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

/** Juegos de Amazon y Prime Gaming con la API de su lanzador, como hace https://github.com/imLinguin/nile. */
class AmazonClient(
    private val http: OkHttpClient,
    private val authUrl: String = "https://api.amazon.com",
    private val gamesUrl: String = "https://gaming.amazon.com/api/distribution/entitlements",
) : StoreClient {
    override val store = Store.AMAZON
    override val cookieUrls = listOf("https://www.amazon.com")

    // El código que da la web solo sirve junto a estos dos valores, generados al abrirla.
    private var serial = ""
    private var verifier = ""

    override fun webLogin(): WebLogin {
        serial = UUID.randomUUID().toString().replace("-", "").uppercase()
        verifier = base64(ByteArray(32).also(SecureRandom()::nextBytes))
        val url = "https://www.amazon.com/ap/signin".toHttpUrl().newBuilder().apply {
            val openId = "http://specs.openid.net/auth/2.0"
            addQueryParameter("openid.ns", openId)
            addQueryParameter("openid.claimed_id", "$openId/identifier_select")
            addQueryParameter("openid.identity", "$openId/identifier_select")
            addQueryParameter("openid.mode", "checkid_setup")
            addQueryParameter("openid.oa2.scope", "device_auth_access")
            addQueryParameter("openid.ns.oa2", "http://www.amazon.com/ap/ext/oauth/2")
            addQueryParameter("openid.oa2.response_type", "code")
            addQueryParameter("openid.oa2.code_challenge_method", "S256")
            addQueryParameter("openid.oa2.client_id", "device:${clientId()}")
            addQueryParameter("language", "es_ES")
            addQueryParameter("marketPlaceId", "ATVPDKIKX0DER")
            addQueryParameter("openid.return_to", "https://www.amazon.com")
            addQueryParameter("openid.pape.max_auth_age", "0")
            addQueryParameter("openid.assoc_handle", "amzn_sonic_games_launcher")
            addQueryParameter("pageId", "amzn_sonic_games_launcher")
            addQueryParameter("openid.oa2.code_challenge", base64(sha256(verifier)))
        }.build()
        return WebLogin(url.toString()) { page, _ -> codeFrom(page) != null }
    }

    private fun codeFrom(url: String) =
        url.trim().toHttpUrlOrNull()?.queryParameter("openid.oa2.authorization_code")?.ifBlank { null }

    override suspend fun login(code: String): Credentials {
        val clean = codeFrom(code) ?: throw StoreException("Esa dirección no contiene un código de Amazon")
        val body = post(
            Request.Builder().url("$authUrl/auth/register"),
            buildJsonObject {
                putJsonObject("auth_data") {
                    put("authorization_code", clean)
                    put("client_domain", "DeviceLegacy")
                    put("client_id", clientId())
                    put("code_algorithm", "SHA-256")
                    put("code_verifier", verifier)
                    put("use_global_authentication", false)
                }
                putJsonObject("registration_data") {
                    put("app_name", APP_NAME)
                    put("app_version", "1.0.0")
                    put("device_model", "Windows")
                    put("device_name", JsonNull)
                    put("device_serial", serial)
                    put("device_type", DEVICE_TYPE)
                    put("domain", "Device")
                    put("os_version", "10.0.19044.0")
                }
                putJsonArray("requested_extensions") { add("customer_info"); add("device_info") }
                putJsonArray("requested_token_type") { add("bearer"); add("mac_dms") }
                putJsonObject("user_context_map") { }
            },
        )["response"]["success"]
        val bearer = body["tokens"]["bearer"]
        val customer = body["extensions"]["customer_info"]
        return Credentials(
            accountId = customer["user_id"].text.ifEmpty { UNKNOWN_ACCOUNT },
            displayName = customer["given_name"].text,
            accessToken = bearer["access_token"].text.ifEmpty { throw expired() },
            refreshToken = bearer["refresh_token"].text,
            expiresAt = expiry(bearer),
            sessionId = serial,
        )
    }

    override suspend fun refresh(credentials: Credentials): Credentials {
        if (credentials.isFresh()) return credentials
        val body = post(
            Request.Builder().url("$authUrl/auth/token"),
            buildJsonObject {
                put("source_token", credentials.refreshToken)
                put("source_token_type", "refresh_token")
                put("requested_token_type", "access_token")
                put("app_name", APP_NAME)
                put("app_version", "1.0.0")
            },
        )
        return credentials.copy(
            accessToken = body["access_token"].text.ifEmpty { throw expired() },
            expiresAt = expiry(body),
        )
    }

    override suspend fun library(credentials: Credentials, knownIds: Set<String>): StoreLibrary {
        val games = mutableListOf<ExternalGame>()
        var next: String? = null
        do {
            val body = post(
                Request.Builder().url(gamesUrl)
                    .header("X-Amz-Target", "$TARGET.GetEntitlements")
                    .header("x-amzn-token", credentials.accessToken)
                    .header("User-Agent", "com.amazon.agslauncher.win/3.0.9202.1")
                    .header("Content-Encoding", "amz-1.0"),
                buildJsonObject {
                    put("Operation", "GetEntitlements")
                    put("clientId", "Sonic")
                    put("syncPoint", JsonNull)
                    put("nextToken", next?.let(::JsonPrimitive) ?: JsonNull)
                    put("maxResults", 50)
                    put("productIdFilter", JsonNull)
                    put("keyId", "d5dc8b8b-86c8-4fc4-ae93-18c0def5314d")
                    put("hardwareHash", sha256(credentials.sessionId).joinToString("") { "%02X".format(it) })
                },
            )
            val page = body["entitlements"] ?: throw StoreException("Amazon no ha devuelto la lista de juegos")
            page.items.map { it["product"] }
                .filter { it["productLine"].text != "Twitch:FuelEntitlement" && it["title"].text.isNotBlank() }
                .mapTo(games) {
                    ExternalGame(it["id"].text, it["title"].text, it["productDetail"]["iconUrl"].text.ifBlank { null })
                }
            next = body["nextToken"].text.ifEmpty { null }
        } while (next != null)
        val unique = games.distinctBy { it.externalId }
        return StoreLibrary(unique, unique.mapTo(HashSet()) { it.externalId })
    }

    private suspend fun post(request: Request.Builder, content: JsonObject): JsonElement = try {
        http.fetchJson(request.post(jsonBody(content)).build())
    } catch (e: HttpStatusException) {
        if (e.code in 400..403) throw expired()
        throw e
    }

    private fun expiry(token: JsonElement?) =
        System.currentTimeMillis() + (token["expires_in"].text.toLongOrNull() ?: 3600) * 1000

    private fun expired() = LoginRequiredException("Amazon pide volver a iniciar sesión")

    private fun clientId() = "$serial#$DEVICE_TYPE".toByteArray().joinToString("") { "%02x".format(it) }
    private fun sha256(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
    private fun base64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private companion object {
        const val DEVICE_TYPE = "A2UMVHOX7UP4V7"
        const val APP_NAME = "AGSLauncher for Windows"
        const val TARGET = "com.amazon.animusdistributionservice.entitlement.AnimusEntitlementsService"
    }
}
