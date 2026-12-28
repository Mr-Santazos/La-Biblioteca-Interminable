package com.mrsantazos.biblioteca.info

import com.mrsantazos.biblioteca.data.GameLanguages
import com.mrsantazos.biblioteca.data.Language
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.data.TitleNormalizer
import com.mrsantazos.biblioteca.stores.HttpStatusException
import com.mrsantazos.biblioteca.stores.get
import com.mrsantazos.biblioteca.stores.items
import com.mrsantazos.biblioteca.stores.text
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.Base64
import kotlin.random.Random

/** Idiomas de los juegos que no están en Steam, buscados por título en las webs de otras tiendas. Ninguna pide cuenta. */
class StoreLanguageClient(
    private val http: OkHttpClient,
    private val health: SourceHealth,
    private val gogCatalogUrl: String = "https://catalog.gog.com",
    private val gogUrl: String = "https://api.gog.com",
    private val xboxCatalogUrl: String = "https://displaycatalog.mp.microsoft.com",
    private val xboxUrl: String = "https://emerald.xboxservices.com",
    private val playStationUrl: String = "https://web.np.playstation.com",
    private val nintendoUrl: String = "https://searching.nintendo-europe.com",
) {
    /** Un juego de una tienda. Sus idiomas pueden necesitar otra consulta. */
    private class Candidate(val title: String, val languages: suspend () -> GameLanguages)

    /** @return nulo si la tienda no tiene el juego o no dice sus idiomas. */
    suspend fun find(store: Store, title: String): GameLanguages? = health.ask("Idiomas de ${store.label}") {
        val terms = TitleNormalizer.searchVariants(title).let { listOfNotNull(it.firstOrNull(), it.lastOrNull()) }.distinct()
        terms.firstNotNullOfOrNull { term -> best(title, search(store, term)) }?.copy(source = store.label)
    }

    /** Otra edición del mismo juego también vale, pero antes se mira la que se llama igual. */
    private suspend fun best(title: String, candidates: List<Candidate>): GameLanguages? {
        val exact = TitleNormalizer.normalize(title)
        val core = TitleNormalizer.core(title)
        return candidates.filter { TitleNormalizer.core(it.title) == core }
            .sortedByDescending { TitleNormalizer.normalize(it.title) == exact }
            .take(MAX_CANDIDATES)
            .firstNotNullOfOrNull { candidate ->
                try {
                    candidate.languages().takeUnless { it.isEmpty }
                } catch (e: HttpStatusException) {
                    if (e.code == 404) null else throw e // Ya no se vende: puede haber otra edición.
                }
            }
    }

    private suspend fun search(store: Store, term: String): List<Candidate> = when (store) {
        Store.GOG -> gog(term)
        Store.XBOX -> xbox(term)
        Store.PLAYSTATION -> playStation(term)
        Store.NINTENDO -> nintendo(term)
        else -> emptyList()
    }

    private suspend fun gog(term: String): List<Candidate> =
        http.getPublic("$gogCatalogUrl/v1/catalog") {
            addQueryParameter("limit", "20")
            addQueryParameter("query", "like:$term")
            addQueryParameter("order", "desc:score")
            addQueryParameter("productType", "in:game,pack")
        }["products"].items.map { product ->
            Candidate(product["title"].text) {
                val all = http.getPublic("$gogUrl/v2/games/${product["id"].text}")["_embedded"]["localizations"].items
                fun codes(scope: String) = codes(
                    all.filter { it["_embedded"]["localizationScope"]["type"].text == scope }
                        .map { it["_embedded"]["language"]["code"].text },
                )
                GameLanguages(0, audio = codes("audio"), text = codes("text"))
            }
        }

    private suspend fun xbox(term: String): List<Candidate> {
        val ids = http.getPublic("$xboxCatalogUrl/v7.0/productFamilies/autosuggest") {
            addQueryParameter("market", "ES")
            addQueryParameter("languages", "es-ES")
            addQueryParameter("query", term)
            addQueryParameter("productFamilyNames", "Games")
            addQueryParameter("topProducts", "10")
        }["Results"].items.flatMap { it["Products"].items }.map { it["ProductId"].text }.filter { it.isNotEmpty() }
        if (ids.isEmpty()) return emptyList()
        return http.getPublic("$xboxCatalogUrl/v7.0/products") {
            addQueryParameter("bigIds", ids.joinToString(","))
            addQueryParameter("market", "ES")
            addQueryParameter("languages", "es-ES")
            addQueryParameter("fieldsTemplate", "browse")
        }["Products"].items.map { product ->
            Candidate(product["LocalizedProperties"].items.firstOrNull()["ProductTitle"].text) { xboxLanguages(product["ProductId"].text) }
        }
    }

    private suspend fun xboxLanguages(id: String): GameLanguages {
        val headers = mapOf(
            "X-MS-API-Version" to "1.0",
            "MS-CV" to Base64.getEncoder().encodeToString(Random.nextBytes(12)) + ".0", // Un número al azar por consulta.
        )
        val body = http.getPublic("$xboxUrl/xboxcomfd/products/$id", headers) { addQueryParameter("locale", "es-ES") }
        val product = body["productSummaries"].items.find { it["productId"].text.equals(id, ignoreCase = true) }
        val all = (product["languagesSupported"] as? JsonObject).orEmpty()
        fun codes(field: String) = codes(all.filterValues { it[field].text == "true" }.keys)
        return GameLanguages(0, codes("isAudioSupported"), codes("isInterfaceSupported"), codes("areSubtitlesSupported"))
    }

    private suspend fun playStation(term: String): List<Candidate> {
        val found = playStation("getSearchResults", PLAYSTATION_SEARCH) {
            put("searchTerm", term)
            put("pageSize", 24)
            put("pageOffset", 0)
            put("nextCursor", "")
        }["universalSearch"]["results"].items
        return found.filter { it["__typename"].text == "Product" }.map { result ->
            Candidate(result["name"].text) {
                val product = playStation("metGetProductById", PLAYSTATION_PRODUCT) { put("productId", result["id"].text) }["productRetrieve"]
                GameLanguages(
                    0,
                    audio = codes(product["spokenLanguages"].items.map { it.text }),
                    text = codes(product["screenLanguages"].items.map { it.text }),
                )
            }
        }
    }

    /** La tienda solo contesta a las consultas de su propia web, que se nombran con una clave y pueden cambiar. */
    private suspend fun playStation(
        operation: String,
        hash: String,
        variables: JsonObjectBuilder.() -> Unit,
    ): JsonElement {
        val headers = mapOf("apollo-require-preflight" to "true", "x-psn-store-locale-override" to "es-ES")
        val body = try {
            http.getPublic("$playStationUrl/api/graphql/v1/op", headers) {
                addQueryParameter("operationName", operation)
                addQueryParameter("variables", buildJsonObject(variables).toString())
                addQueryParameter("extensions", """{"persistedQuery":{"version":1,"sha256Hash":"$hash"}}""")
            }
        } catch (e: HttpStatusException) {
            // No es que falte el juego: se deja pendiente en vez de darlo por buscado.
            throw if (e.code == 400) IOException("PlayStation ha cambiado su tienda") else e
        }
        return body["data"] as? JsonObject ?: throw IOException("PlayStation ha cambiado su tienda")
    }

    private suspend fun nintendo(term: String): List<Candidate> =
        http.getPublic("$nintendoUrl/es/select") {
            addQueryParameter("q", term)
            addQueryParameter("fq", "type:GAME")
            addQueryParameter("rows", "20")
            addQueryParameter("wt", "json")
        }["response"]["docs"].items.map { game ->
            Candidate(game["title"].text) {
                // Una lista con un solo texto: «english,french,spanish».
                GameLanguages(0, text = codes(game["language_availability"].items.flatMap { it.text.split(',') }))
            }
        }

    private fun codes(names: Collection<String>) =
        names.mapNotNull(Language::of).distinct().sorted().joinToString(",") { it.code.toString() }

    companion object {
        /** De la que da más detalle a la que da menos. */
        val STORES = listOf(Store.XBOX, Store.GOG, Store.PLAYSTATION, Store.NINTENDO)
        private const val MAX_CANDIDATES = 3
        private const val PLAYSTATION_SEARCH = "4df6284f982e57bec70f23c77e2c219dc792eb19af7fb3d3a81767aa3f1958aa"
        private const val PLAYSTATION_PRODUCT = "a128042177bd93dd831164103d53b73ef790d56f51dae647064cb8f9d9fc9d1a"
    }
}
