package com.mrsantazos.biblioteca.info

import com.mrsantazos.biblioteca.data.TitleNormalizer
import com.mrsantazos.biblioteca.stores.fetchJson
import com.mrsantazos.biblioteca.stores.get
import com.mrsantazos.biblioteca.stores.items
import com.mrsantazos.biblioteca.stores.text
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

data class CoverOption(val title: String, val url: String, val source: String)

/** Busca carátulas por título en las webs de Steam, GOG, Xbox, Nintendo y Wikipedia. Ninguna pide clave. */
class CoverClient(
    private val http: OkHttpClient,
    private val steamUrl: String = "https://store.steampowered.com",
    private val steamApiUrl: String = "https://api.steampowered.com",
    private val gogUrl: String = "https://catalog.gog.com",
    private val xboxUrl: String = "https://displaycatalog.mp.microsoft.com",
    private val nintendoUrl: String = "https://searching.nintendo-europe.com",
    private val wikipediaUrl: String = "https://en.wikipedia.org",
    private val health: SourceHealth = SourceHealth(),
) {
    private val sources: Map<String, suspend (String) -> List<CoverOption>> = mapOf(
        SourceHealth.STEAM to ::steam,
        "GOG" to ::gog,
        "Xbox" to ::xbox,
        "Nintendo" to ::nintendo,
        SourceHealth.WIKIPEDIA to ::wikipedia,
    )

    /**
     * La primera cuyo título coincide. Se prueba con el título completo y después sin plataforma ni edición.
     *
     * Las webs que fallan se saltan. Solo lanza una excepción si no ha contestado ninguna.
     */
    suspend fun find(title: String): String? {
        val variants = TitleNormalizer.searchVariants(title)
        val wanted = variants.map(TitleNormalizer::normalize)
        var answered = false
        var failure: SourceFailedException? = null
        suspend fun ask(name: String, titles: List<String>, search: suspend () -> List<CoverOption>): String? = try {
            val options = health.ask(name, search).orEmpty()
            answered = true
            options.find { TitleNormalizer.normalize(it.title) in titles }?.url
        } catch (e: SourceFailedException) {
            failure = e
            null
        }
        for ((variant, exact) in variants.zip(wanted)) {
            for ((name, search) in sources - SourceHealth.WIKIPEDIA) {
                ask(name, listOf(exact)) { search(variant) }?.let { return it }
            }
        }
        // La última y con una sola consulta, porque es la que menos admite.
        variants.lastOrNull()?.let { shortest ->
            ask(SourceHealth.WIKIPEDIA, wanted) {
                health.wikipediaTurn()
                wikipedia(shortest)
            }?.let { return it }
        }
        if (!answered) failure?.let { throw it }
        return null
    }

    /** Todas las que se parezcan, para que elija el usuario. */
    suspend fun options(text: String): List<CoverOption> = coroutineScope {
        val term = TitleNormalizer.searchable(text)
        if (term.isEmpty()) return@coroutineScope emptyList()
        val found = sources.values.map { search ->
            async {
                try {
                    Result.success(search(term).take(MAX_PER_SOURCE))
                } catch (e: IOException) {
                    Result.failure(e)
                }
            }
        }.awaitAll()
        if (found.all { it.isFailure }) found.first().getOrThrow()
        found.flatMap { it.getOrDefault(emptyList()) }.distinctBy { it.url }
    }

    private suspend fun steam(term: String): List<CoverOption> {
        val found = get("$steamUrl/api/storesearch/") {
            addQueryParameter("term", term)
            addQueryParameter("l", "english")
            addQueryParameter("cc", "ES")
        }["items"].items.filter { it["type"].text.let { type -> type.isEmpty() || type == "app" } }
        if (found.isEmpty()) return emptyList()
        val covers = steamCovers(http, steamApiUrl, found.mapNotNull { it["id"].text.toLongOrNull() })
        return found.mapNotNull { item ->
            covers[item["id"].text.toLongOrNull()]?.let { CoverOption(item["name"].text, it, "Steam") }
        }
    }

    private suspend fun gog(term: String): List<CoverOption> =
        get("$gogUrl/v1/catalog") {
            addQueryParameter("limit", "20")
            addQueryParameter("query", "like:$term")
            addQueryParameter("order", "desc:score")
            addQueryParameter("productType", "in:game,pack")
        }["products"].items.mapNotNull { option(it["title"], it["coverVertical"], "GOG") }

    /** La tienda de Microsoft: juegos de Xbox y de Windows. */
    private suspend fun xbox(term: String): List<CoverOption> {
        val ids = get("$xboxUrl/v7.0/productFamilies/autosuggest") {
            addQueryParameter("market", "ES")
            addQueryParameter("languages", "es-ES")
            addQueryParameter("query", term)
            addQueryParameter("productFamilyNames", "Games")
            addQueryParameter("topProducts", "10")
        }["Results"].items.flatMap { it["Products"].items }.map { it["ProductId"].text }.filter { it.isNotEmpty() }
        if (ids.isEmpty()) return emptyList()
        return get("$xboxUrl/v7.0/products") {
            addQueryParameter("bigIds", ids.joinToString(","))
            addQueryParameter("market", "ES")
            addQueryParameter("languages", "es-ES")
            addQueryParameter("fieldsTemplate", "browse")
        }["Products"].items.mapNotNull { product ->
            val details = product["LocalizedProperties"].items.firstOrNull()
            val poster = details["Images"].items.find { it["ImagePurpose"].text == "Poster" }
            // El original pesa varios megas.
            option(details["ProductTitle"], poster["Uri"], "Xbox")?.let { it.copy(url = "${it.url}?w=600") }
        }
    }

    private suspend fun nintendo(term: String): List<CoverOption> =
        get("$nintendoUrl/es/select") {
            addQueryParameter("q", term)
            addQueryParameter("fq", "type:GAME")
            addQueryParameter("rows", "20")
            addQueryParameter("wt", "json")
        }["response"]["docs"].items.mapNotNull { option(it["title"], it["image_url_sq_s"], "Nintendo") }

    private suspend fun wikipedia(term: String): List<CoverOption> =
        get("$wikipediaUrl/w/api.php") {
            addQueryParameter("action", "query")
            addQueryParameter("format", "json")
            addQueryParameter("formatversion", "2")
            addQueryParameter("generator", "search")
            addQueryParameter("gsrsearch", "$term video game")
            addQueryParameter("gsrlimit", "8")
            addQueryParameter("prop", "pageimages|extracts")
            addQueryParameter("piprop", "thumbnail")
            addQueryParameter("pithumbsize", "600")
            addQueryParameter("pilicense", "any") // Las carátulas son contenido con derechos.
            addQueryParameter("exintro", "1")
            addQueryParameter("explaintext", "1")
            addQueryParameter("exlimit", "max")
        }["query"]["pages"].items
            .filter { it["extract"].text.contains("game", ignoreCase = true) }
            .sortedBy { it["index"].text.toIntOrNull() ?: Int.MAX_VALUE }
            .mapNotNull { option(it["title"], it["thumbnail"]["source"], "Wikipedia") }
            .map { it.copy(title = it.title.replace(Regex(" \\([^)]*\\)$"), "")) }

    private fun option(title: JsonElement?, url: JsonElement?, source: String): CoverOption? {
        val address = url.text.let { if (it.startsWith("//")) "https:$it" else it }
        return if (address.isBlank() || title.text.isBlank()) null else CoverOption(title.text, address, source)
    }

    private suspend fun get(url: String, params: HttpUrl.Builder.() -> Unit) = http.getPublic(url, params = params)

    private companion object {
        const val MAX_PER_SOURCE = 9
    }
}

private const val APP_NAME = "GameLibraryAndroid/1.0"

/** Dirección en la que Wikipedia puede avisar si la aplicación le da problemas. Sin ella contesta con un error 403. */
internal const val WIKIPEDIA_CONTACT = "https://github.com/Mr-Santazos/La-Biblioteca-Interminable"

/** Con qué nombre se presenta la aplicación. El contacto solo se da a Wikipedia, que lo exige. */
internal fun userAgentFor(host: String, contact: String = WIKIPEDIA_CONTACT): String {
    val wikipedia = host.endsWith(".wikipedia.org") || host.endsWith(".wikimedia.org")
    return if (wikipedia) "$APP_NAME ($contact)" else APP_NAME
}

/** Consulta sin sesión, identificada con un nombre genérico. */
internal suspend fun OkHttpClient.getPublic(
    url: String,
    headers: Map<String, String> = emptyMap(),
    params: HttpUrl.Builder.() -> Unit = {},
): JsonElement {
    val address = url.toHttpUrl().newBuilder().apply(params).build()
    val request = Request.Builder().url(address).header("User-Agent", userAgentFor(address.host))
    headers.forEach { (name, value) -> request.header(name, value) }
    return fetchJson(request.build())
}

/** Carátulas verticales. En los juegos recientes su dirección no se puede deducir y hay que preguntarla. */
internal suspend fun steamCovers(http: OkHttpClient, apiUrl: String, appIds: List<Long>): Map<Long, String> {
    val ids = appIds.joinToString(",") { """{"appid":$it}""" }
    return http.getPublic("$apiUrl/IStoreBrowseService/GetItems/v1/") {
        addQueryParameter(
            "input_json",
            """{"ids":[$ids],"context":{"language":"spanish","country_code":"ES"},"data_request":{"include_assets":true}}""",
        )
    }["response"]["store_items"].items.mapNotNull { item ->
        val id = item["appid"].text.toLongOrNull() ?: appIds.singleOrNull()
        steamCover(item)?.let { cover -> id?.let { it to cover } }
    }.toMap()
}

/** La carátula vertical de una respuesta de GetItems. */
internal fun steamCover(item: JsonElement): String? {
    val assets = item["assets"]
    val file = assets["library_capsule_2x"].text.ifEmpty { assets["library_capsule"].text }
    val format = assets["asset_url_format"].text
    if (file.isEmpty() || format.isEmpty()) return null
    return "https://shared.fastly.steamstatic.com/store_item_assets/" + format.replace("\${FILENAME}", file)
}
