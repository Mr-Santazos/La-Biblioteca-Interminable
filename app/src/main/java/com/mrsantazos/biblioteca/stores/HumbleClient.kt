package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.Store
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.encodeUtf8

/**
 * Juegos que Humble deja descargar directamente. Las claves de Steam y otras tiendas no se cuentan: ya
 * aparecen en la tienda donde se canjean.
 *
 * Desde noviembre de 2026 Humble no tiene API para esto: los datos se leen de los que lleva dentro cada página,
 * como hace https://github.com/federico-moran/humblebundle-downloader.
 */
class HumbleClient(
    private val http: OkHttpClient,
    private val baseUrl: String = "https://www.humblebundle.com",
) : StoreClient {
    override val store = Store.HUMBLE
    override val cookieUrls = listOf("https://www.humblebundle.com", "https://auth.humblebundle.com")

    // Humble enseña la biblioteca unos segundos antes de pedir el código de la verificación en dos pasos.
    override fun webLogin() = WebLogin(LOGIN_URL, settleMillis = 8_000) { url, _ ->
        url.startsWith("https://www.humblebundle.com/home/library")
    }

    override suspend fun login(code: String): Credentials {
        page("/home/library")
        return Credentials(UNKNOWN_ACCOUNT)
    }

    override suspend fun refresh(credentials: Credentials) = credentials

    override suspend fun library(credentials: Credentials, knownIds: Set<String>): StoreLibrary {
        val first = page("/home/library")
        val purchases = first.purchases().toMutableSet()
        val pages = first.objects { it["totalPages"] != null }.maxOfOrNull { it["totalPages"].text.toIntOrNull() ?: 1 } ?: 1
        var complete = true
        for (number in 2..pages) {
            // Si una página no aporta nada nuevo, Humble no deja leer el resto así.
            if (!purchases.addAll(page("/home/library?page=$number").purchases())) {
                complete = false
                break
            }
        }

        val games = purchases.flatMap { path ->
            val purchase = try {
                page(path)
            } catch (e: HttpStatusException) {
                if (e.code != 404) throw e
                complete = false
                return@flatMap emptyList()
            }
            purchase.objects { it["userLibraryItem"] != null }
                .flatMap { it["userLibraryItem"]["entitlements"]["downloads"].items }
                .mapNotNull(::game)
        }.distinctBy { it.externalId }
        // Con la lista a medias no se puede saber si un juego ya no está.
        val owned = games.mapTo(HashSet()) { it.externalId }
        return StoreLibrary(games, if (complete) owned else owned + knownIds)
    }

    private fun game(product: JsonElement): ExternalGame? {
        val download = product["downloads"].items.find {
            it["platform"].text in GAME_PLATFORMS && it["downloadStruct"].items.isNotEmpty()
        } ?: return null
        val id = download["key"].text.removeSuffix("_" + download["platform"].text).ifEmpty { product["id"].text }
        val title = product["title"].text
        return if (id.isEmpty() || title.isBlank()) null else ExternalGame(id, title)
    }

    /** Las filas de datos de una página de Next.js, que van repartidas en trozos dentro de sus scripts. */
    private suspend fun page(path: String): List<JsonElement> {
        val html = http.fetchText(Request.Builder().url(baseUrl + path).build())
        val payload = html.split("self.__next_f.push([1,").drop(1).joinToString("") { script ->
            runCatching { json.decodeFromString<String>(script.substringBefore("])</script>")) }.getOrDefault("")
        }
        val rows = rows(payload)
        // Sin sesión no da error: enseña la página de entrada o lo dice entre los datos.
        if (rows.objects { it["logged_in"] != null }.none { it["logged_in"].text == "true" } && rows.purchases().isEmpty() &&
            rows.objects { it["userLibraryItem"] != null }.isEmpty()
        ) {
            throw LoginRequiredException("Humble pide volver a iniciar sesión")
        }
        return rows
    }

    /** Cada fila es «id:valor» y acaba en un salto de línea, salvo las de texto, «id:Tlongitud,texto», que no llevan. */
    private fun rows(payload: String): List<JsonElement> {
        val bytes = payload.encodeUtf8()
        val rows = mutableListOf<JsonElement>()
        var start = 0
        while (start < bytes.size) {
            val end = bytes.indexOf("\n".encodeUtf8(), start).let { if (it < 0) bytes.size else it }
            val line = bytes.substring(start, end).utf8()
            val text = TEXT_ROW.find(line)
            if (text != null) {
                start += text.value.length + text.groupValues[1].toInt(16)
                continue
            }
            val value = line.substringAfter(':', "")
            if (value.startsWith("[") || value.startsWith("{")) {
                runCatching { json.parseToJsonElement(value) }.onSuccess(rows::add)
            }
            start = end + 1
        }
        return rows
    }

    private fun List<JsonElement>.purchases(): Set<String> =
        objects { it["itemType"].text == "content-entitlement" && it["id"].text.isNotEmpty() }.mapTo(LinkedHashSet()) {
            val link = it["href"].text.substringBefore('?').substringBefore('#')
            if (link.startsWith("/home/library/")) link else "/home/library/${it["id"].text}"
        }

    /** Los objetos que cumplen la condición, estén donde estén: la posición cambia con cada retoque de la web. */
    private fun List<JsonElement>.objects(matches: (JsonObject) -> Boolean): List<JsonObject> {
        val found = mutableListOf<JsonObject>()
        fun visit(element: JsonElement) {
            when (element) {
                is JsonObject -> {
                    if (matches(element)) found += element
                    element.values.forEach(::visit)
                }
                is JsonArray -> element.forEach(::visit)
                else -> Unit
            }
        }
        forEach(::visit)
        return found
    }

    private companion object {
        const val LOGIN_URL = "https://auth.humblebundle.com/self-service/login/browser" +
            "?return_to=https%3A%2F%2Fwww.humblebundle.com%2Fhome%2Flibrary"
        val TEXT_ROW = Regex("^[0-9a-f]+:T([0-9a-f]{1,7}),")
        val GAME_PLATFORMS = setOf("windows", "mac", "linux", "android")
    }
}
