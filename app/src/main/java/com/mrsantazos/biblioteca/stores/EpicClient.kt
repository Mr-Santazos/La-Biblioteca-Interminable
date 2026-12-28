package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.Store
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant

/**
 * Biblioteca de Epic Games.
 *
 * Epic no ofrece una API pública para esto. Se usa la misma que su lanzador, con el identificador
 * público que ya emplean Legendary y Heroic (https://github.com/derrod/legendary).
 */
class EpicClient(
    private val http: OkHttpClient,
    private val accountUrl: String = "https://account-public-service-prod03.ol.epicgames.com",
    private val libraryUrl: String = "https://library-service.live.use1a.on.epicgames.com",
    private val catalogUrl: String = "https://catalog-public-service-prod06.ol.epicgames.com",
) : StoreClient {
    override val store = Store.EPIC

    override val cookieUrls = listOf("https://www.epicgames.com", "https://epicgames.com")

    override fun webLogin() = WebLogin(LOGIN_URL, "document.body.innerText") { url, _ ->
        url.startsWith("https://www.epicgames.com/id/api/redirect")
    }

    override suspend fun login(code: String): Credentials {
        val clean = codeFrom(code) ?: throw StoreException("Ese texto no contiene un código de Epic")
        return token("authorization_code", "code", clean)
    }

    override suspend fun refresh(credentials: Credentials): Credentials =
        if (credentials.isFresh()) {
            credentials
        } else {
            token("refresh_token", "refresh_token", credentials.refreshToken)
        }

    private suspend fun token(grant: String, field: String, value: String): Credentials {
        val request = Request.Builder()
            .url("$accountUrl/account/api/oauth/token")
            .header("User-Agent", USER_AGENT)
            .header("Authorization", okhttp3.Credentials.basic(CLIENT_ID, CLIENT_SECRET))
            .post(FormBody.Builder().add("grant_type", grant).add(field, value).add("token_type", "eg1").build())
            .build()
        val body = try {
            http.fetchText(request)
        } catch (e: HttpStatusException) {
            if (e.code in 400..403) throw LoginRequiredException("Epic pide volver a iniciar sesión")
            throw e
        }
        val token = decode<Token>(body, "Epic")
        return Credentials(
            accountId = token.accountId,
            displayName = token.displayName,
            accessToken = token.accessToken,
            refreshToken = token.refreshToken,
            expiresAt = Instant.parse(token.expiresAt).toEpochMilli(),
        )
    }

    override suspend fun library(credentials: Credentials, knownIds: Set<String>): StoreLibrary {
        val records = records(credentials)
        val new = records.filter { it.catalogItemId !in knownIds }
        val limit = Semaphore(PARALLEL_REQUESTS)
        val games = coroutineScope {
            new.map { async { limit.withPermit { details(it, credentials) } } }.awaitAll().filterNotNull()
        }
        return StoreLibrary(games, records.mapTo(HashSet()) { it.catalogItemId })
    }

    private suspend fun records(credentials: Credentials): List<Record> {
        val records = mutableListOf<Record>()
        var cursor: String? = null
        do {
            val url = "$libraryUrl/library/api/public/items".toHttpUrl().newBuilder()
                .addQueryParameter("includeMetadata", "true")
                .apply { cursor?.let { addQueryParameter("cursor", it) } }
                .build()
            val page = decode<LibraryPage>(get(url.toString(), credentials), "Epic")
            records += page.records
            cursor = page.metadata.nextCursor?.ifBlank { null }
        } while (cursor != null)
        return records
            .filter { it.namespace != "ue" && it.sandboxType != "PRIVATE" }
            .filter { it.appName.isNotEmpty() && it.catalogItemId.isNotEmpty() }
            .distinctBy { it.catalogItemId }
    }

    /** Nulo si no es un juego (contenido descargable) o si ya no está en el catálogo. */
    private suspend fun details(record: Record, credentials: Credentials): ExternalGame? {
        val url = "$catalogUrl/catalog/api/shared/namespace".toHttpUrl().newBuilder()
            .addPathSegment(record.namespace)
            .addPathSegments("bulk/items")
            .addQueryParameter("id", record.catalogItemId)
            .addQueryParameter("includeDLCDetails", "false")
            .addQueryParameter("includeMainGameDetails", "true")
            .addQueryParameter("country", "ES")
            .addQueryParameter("locale", "en") // En inglés, para que el título coincida con las demás tiendas.
            .build()
        val body = try {
            get(url.toString(), credentials)
        } catch (e: HttpStatusException) {
            if (e.code == 403 || e.code == 404) return null
            throw e
        }
        val raw = parseJson(body, "Epic").jsonObject[record.catalogItemId] ?: return null
        val item = try {
            json.decodeFromJsonElement<CatalogItem>(raw)
        } catch (e: IllegalArgumentException) {
            return null
        }
        val isAddon = item.mainGameItem != null || item.categories.any { it.path.startsWith("addons") }
        if (isAddon || item.title.isBlank()) return null
        val cover = COVER_TYPES.firstNotNullOfOrNull { type -> item.keyImages.find { it.type == type } }
        return ExternalGame(record.catalogItemId, item.title, cover?.url?.replace(" ", "%20"))
    }

    private suspend fun get(url: String, credentials: Credentials): String = try {
        http.fetchText(
            Request.Builder().url(url)
                .header("User-Agent", USER_AGENT)
                .header("Authorization", "bearer ${credentials.accessToken}")
                .build(),
        )
    } catch (e: HttpStatusException) {
        if (e.code == 401) throw LoginRequiredException("Epic pide volver a iniciar sesión")
        throw e
    }

    @Serializable
    private data class Token(
        @SerialName("access_token") val accessToken: String,
        @SerialName("refresh_token") val refreshToken: String,
        @SerialName("expires_at") val expiresAt: String,
        @SerialName("account_id") val accountId: String,
        val displayName: String = "",
    )

    @Serializable
    private data class LibraryPage(
        val records: List<Record> = emptyList(),
        @SerialName("responseMetadata") val metadata: PageMetadata = PageMetadata(),
    )

    @Serializable private data class PageMetadata(val nextCursor: String? = null)

    @Serializable
    private data class Record(
        val namespace: String = "",
        val catalogItemId: String = "",
        val appName: String = "",
        val sandboxType: String = "",
    )

    @Serializable
    private data class CatalogItem(
        val title: String = "",
        val keyImages: List<KeyImage> = emptyList(),
        val categories: List<Category> = emptyList(),
        val mainGameItem: JsonElement? = null,
    )

    @Serializable private data class KeyImage(val type: String = "", val url: String = "")

    @Serializable private data class Category(val path: String = "")

    companion object {
        private const val CLIENT_ID = "34a02cf8f4414e29b15921876da36f9a"
        private const val CLIENT_SECRET = "daafbccc737745039dffe53d94fc76cf"
        private const val USER_AGENT =
            "UELauncher/11.0.1-14907503+++Portal+Release-Live Windows/10.0.19041.1.256.64bit"
        private const val PARALLEL_REQUESTS = 6
        private val COVER_TYPES = listOf("DieselGameBoxTall", "OfferImageTall", "DieselGameBox", "Thumbnail")

        const val LOGIN_URL = "https://www.epicgames.com/id/login?redirectUrl=" +
            "https%3A%2F%2Fwww.epicgames.com%2Fid%2Fapi%2Fredirect%3FclientId%3D$CLIENT_ID%26responseType%3Dcode"

        /** Acepta el código suelto o todo el texto que muestra la página de Epic. */
        fun codeFrom(text: String): String? {
            val clean = text.trim()
            if (clean.matches(Regex("[0-9a-fA-F]{32}"))) return clean
            return runCatching {
                json.parseToJsonElement(clean).jsonObject["authorizationCode"]?.jsonPrimitive?.contentOrNull
            }.getOrNull()?.ifBlank { null }
        }
    }
}
