package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.Store
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Tarjetas de juego virtuales de Switch y Switch 2, leídas del portal de la cuenta Nintendo como hace
 * https://github.com/XenorPLxx/playnite-library-nintendo.
 */
class NintendoClient(
    private val http: OkHttpClient,
    private val portalUrl: String = "https://accounts.nintendo.com/portal/vgcs/",
) : StoreClient {
    override val store = Store.NINTENDO
    override val cookieUrls = listOf("https://accounts.nintendo.com", "https://ec.nintendo.com")

    private class Portal(val graphUrl: String, val idToken: String, val clientId: String, val country: String, val lang: String)

    override fun webLogin() = WebLogin("https://accounts.nintendo.com/portal/vgcs/") { url, _ ->
        url.startsWith("https://accounts.nintendo.com/portal/vgcs")
    }

    override suspend fun login(code: String): Credentials {
        portal()
        return Credentials(UNKNOWN_ACCOUNT)
    }

    override suspend fun refresh(credentials: Credentials) = credentials

    /** La página lleva incrustados, como JSON, el permiso de lectura y la región de la cuenta. */
    private suspend fun portal(): Portal {
        val html = http.fetchText(Request.Builder().url(portalUrl).build())
        fun block(id: String): JsonElement? =
            Regex("""<div id="$id" data-json="(.*?)"""", RegexOption.DOT_MATCHES_ALL).find(html)
                ?.let { runCatching { json.parseToJsonElement(unescapeHtml(it.groupValues[1])) }.getOrNull() }

        val data = block("data")
        val state = block("state")
        val countryId = state["user"]["countryId"].text
        return Portal(
            graphUrl = data["shopGraphQLApiUrl"].text,
            idToken = data["idToken"].text.ifEmpty { throw LoginRequiredException("Nintendo pide volver a iniciar sesión") },
            clientId = data["savannaClientId"].text,
            country = block("meta")["countries"].items.find { it["id"].text == countryId }["code"].text.ifEmpty { "ES" },
            lang = state["lang"].text.ifEmpty { "es-ES" },
        )
    }

    override suspend fun library(credentials: Credentials, knownIds: Set<String>): StoreLibrary {
        val portal = portal()
        val games = mutableListOf<ExternalGame>()
        var offset = 0
        do {
            val views = page(portal, offset)
            // Las tarjetas que solo tienen contenido descargable no son un juego.
            views["views"].items.filter { it["hasApplication"].text != "false" && it["applicationName"].text.isNotBlank() }
                .mapTo(games) {
                    val icon = it["icon"]["upgradedIconUrl"].text.ifEmpty { it["icon"]["url"].text }
                    ExternalGame(it["applicationId"].text, it["applicationName"].text, icon.ifBlank { null })
                }
            offset += PAGE
        } while (offset < (views["offsetInfo"]["total"].text.toIntOrNull() ?: 0))
        val unique = games.distinctBy { it.externalId }
        return StoreLibrary(unique, unique.mapTo(HashSet()) { it.externalId })
    }

    private suspend fun page(portal: Portal, offset: Int): JsonElement {
        val content = buildJsonObject {
            put("query", QUERY)
            putJsonObject("variables") {
                put("country", portal.country)
                put("language", portal.lang.take(2))
                put("nasLanguage", nasLanguage(portal.lang))
                put("idToken", portal.idToken)
                put("shopId", 3)
                put("limit", PAGE)
                put("offset", offset)
                put("order", "ASC")
                put("sortBy", "ACTIVATED_DATE")
            }
        }
        val body = http.fetchJson(
            Request.Builder().url(portal.graphUrl)
                .header("x-nintendo-savanna-client-id", portal.clientId)
                .post(jsonBody(content)).build(),
        )
        return body["data"]["account"]["vgc"]["vgcViews"]
            ?: throw StoreException(body["errors"].items.firstOrNull()["message"].text.ifEmpty { "Nintendo no ha devuelto la lista de juegos" })
    }

    /** Nintendo solo distingue la variante regional en estos idiomas. */
    private fun nasLanguage(lang: String) = when (lang.lowercase()) {
        "en-us" -> "en-US"
        "en-gb" -> "en-GB"
        "es-mx" -> "es-419"
        "pt-br" -> "pt-BR"
        "fr-ca" -> "fr-CA"
        else -> lang.take(2)
    }

    private companion object {
        const val PAGE = 300
        const val QUERY = "query getVgcs(\$idToken: String!, \$country: CountryCode!, \$language: LanguageCode!, " +
            "\$shopId: Int!, \$limit: Int!, \$nasLanguage: String!, \$offset: Int!, " +
            "\$order: RequestableVgcViewOrder!, \$sortBy: RequestableVgcViewSortBy!) " +
            "@inContext(country: \$country, language: \$language, shopId: \$shopId) { account { vgc { " +
            "vgcViews: vgcViewsV2(idToken: \$idToken, limit: \$limit, language: \$nasLanguage, offset: \$offset, " +
            "order: \$order, sortBy: \$sortBy, isHidden: false) { offsetInfo { total offset } views { id " +
            "applicationId applicationName icon { url upgradedIconUrl } hasApplication: hasReleasedApplication } } } } }"
    }
}
