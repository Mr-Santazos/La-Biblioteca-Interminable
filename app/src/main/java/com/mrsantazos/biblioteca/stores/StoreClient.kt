package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** Sesión de una tienda. Se guarda cifrada en [CredentialStore]. */
@Serializable
data class Credentials(
    val accountId: String,
    val displayName: String = "",
    val accessToken: String = "",
    val refreshToken: String = "",
    val expiresAt: Long = 0,
    /** Clave que da la propia tienda (Steam, itch.io): alternativa al inicio de sesión que no caduca. */
    val apiKey: String = "",
    /** Identificador de sesión adicional que piden algunas tiendas. */
    val sessionId: String = "",
)

data class ExternalGame(
    val externalId: String,
    val title: String,
    val coverUrl: String? = null,
    /** Nulo si la tienda no informa del tiempo de juego. */
    val playtimeMinutes: Int? = null,
    val steamAppId: Long? = null,
)

/**
 * @property games juegos con sus datos; puede omitir los que ya se conocían.
 * @property ownedIds todos los que siguen en la cuenta, para detectar los que desaparecen.
 */
data class StoreLibrary(val games: List<ExternalGame>, val ownedIds: Set<String>)

/** La sesión ya no vale y hay que volver a iniciarla. */
class LoginRequiredException(message: String) : IOException(message)

/**
 * @property body principio de la respuesta, por si la tienda explica en ella el motivo.
 * @property retryAfterSeconds cuánto pide esperar la web antes de volver a preguntar.
 */
class HttpStatusException(
    val code: Int,
    host: String,
    val body: String = "",
    val retryAfterSeconds: Long? = null,
) : IOException("$host respondió con un error $code")

/** La tienda ha contestado algo que no se entiende o que impide sincronizar. */
class StoreException(message: String) : IOException(message)

/**
 * Cómo reconocer que se ha iniciado sesión en la web de una tienda.
 *
 * Al cumplirse [isDone], el código que recibe [StoreClient.login] es el resultado de [script] o, si no
 * hay, la propia dirección.
 *
 * @property blankPage dirección que se sustituye por una página vacía. Sirve cuando la tienda termina en una
 * página que da error: el navegador la cambiaría por la suya y [script] ya no vería los datos de la tienda.
 * @property settleMillis tiempo que hay que seguir en la página final antes de darla por buena. Sirve cuando la
 * tienda la enseña un momento y después pide el segundo paso de la verificación.
 */
class WebLogin(
    val url: String,
    val script: String? = null,
    val blankPage: String? = null,
    val settleMillis: Long = 0,
    val isDone: (url: String, cookies: SessionCookies) -> Boolean,
)

interface StoreClient {
    val store: Store

    /** Página en la que se inicia sesión, o nulo si solo se entra con una clave. */
    fun webLogin(): WebLogin?

    /** Páginas cuyas cookies hay que borrar para poder entrar con otra cuenta. */
    val cookieUrls: List<String> get() = emptyList()

    /** Cambia lo que devuelve la página de inicio de sesión por una sesión. */
    suspend fun login(code: String): Credentials

    /** Renueva la sesión si está a punto de caducar. */
    suspend fun refresh(credentials: Credentials): Credentials

    suspend fun library(credentials: Credentials, knownIds: Set<String>): StoreLibrary
}

internal val json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

internal suspend fun OkHttpClient.fetchText(request: Request): String = runInterruptible(Dispatchers.IO) {
    newCall(request).execute().use { response ->
        if (!response.isSuccessful) {
            throw HttpStatusException(
                response.code,
                request.url.host,
                response.peekBody(2_000).string(),
                response.header("Retry-After")?.trim()?.toLongOrNull(),
            )
        }
        response.body.string()
    }
}

internal suspend fun OkHttpClient.fetchJson(request: Request): JsonElement =
    parseJson(fetchText(request), request.url.host)

internal fun parseJson(text: String, host: String): JsonElement = try {
    json.parseToJsonElement(text)
} catch (e: IllegalArgumentException) {
    throw StoreException("$host ha devuelto una respuesta inesperada")
}

internal inline fun <reified T> decode(text: String, host: String): T = try {
    json.decodeFromString<T>(text)
} catch (e: IllegalArgumentException) {
    throw StoreException("$host ha devuelto una respuesta inesperada")
}

internal const val EXPIRY_MARGIN_MS = 5 * 60 * 1000L

/** Para las tiendas que no dicen qué cuenta ha entrado. */
internal const val UNKNOWN_ACCOUNT = "web"

internal fun Credentials.isFresh() = expiresAt > System.currentTimeMillis() + EXPIRY_MARGIN_MS

// Acceso tolerante a respuestas no documentadas: lo que falta da nulo en vez de un fallo.
internal operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)
internal val JsonElement?.items: List<JsonElement> get() = (this as? JsonArray).orEmpty()
internal val JsonElement?.text: String get() = (this as? JsonPrimitive)?.contentOrNull.orEmpty()

internal fun jsonBody(content: JsonElement) = content.toString().toRequestBody("application/json".toMediaType())
