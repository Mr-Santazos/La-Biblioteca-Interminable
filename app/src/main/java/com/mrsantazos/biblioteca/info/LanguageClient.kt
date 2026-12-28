package com.mrsantazos.biblioteca.info

import com.mrsantazos.biblioteca.data.GameLanguages
import com.mrsantazos.biblioteca.data.LibraryRepository
import com.mrsantazos.biblioteca.stores.StoreException
import com.mrsantazos.biblioteca.stores.get
import com.mrsantazos.biblioteca.stores.items
import com.mrsantazos.biblioteca.stores.text
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import okhttp3.OkHttpClient
import java.io.IOException

/** Idiomas de las voces, los textos y los subtítulos, según la tienda de Steam. */
class LanguageClient(
    private val http: OkHttpClient,
    private val health: SourceHealth,
    private val apiUrl: String = "https://api.steampowered.com",
) {
    /** @return los idiomas de cada juego por su número de Steam, con `gameId` a cero. */
    suspend fun find(appIds: List<Long>): Map<Long, GameLanguages> = health.ask(SourceHealth.STEAM) {
        val ids = appIds.joinToString(",") { """{"appid":$it}""" }
        http.getPublic("$apiUrl/IStoreBrowseService/GetItems/v1/") {
            addQueryParameter(
                "input_json",
                """{"ids":[$ids],"context":{"language":"spanish","country_code":"ES"},""" +
                    """"data_request":{"include_supported_languages":true}}""",
            )
        }["response"]["store_items"].items.mapNotNull { item ->
            (item["appid"].text.toLongOrNull() ?: appIds.singleOrNull())?.let { it to languages(item) }
        }.toMap()
    } ?: throw StoreException("Steam no ha dado los idiomas")

    private fun languages(item: JsonElement): GameLanguages {
        val all = item["supported_languages"].items
        // Steam puede omitir el número si es cero, que es el inglés.
        fun codes(kind: String) = all.filter { it[kind].text == "true" }.joinToString(",") { it["elanguage"].text.ifEmpty { "0" } }
        return GameLanguages(0, audio = codes("full_audio"), text = codes("supported"), subtitles = codes("subtitles"))
    }
}

/** Completa las fichas de la biblioteca con los idiomas y con la descripción en castellano. */
class SpanishDetails(
    private val repository: LibraryRepository,
    private val findLanguages: suspend (appIds: List<Long>) -> Map<Long, GameLanguages>,
    private val translate: suspend (text: String) -> String?,
    private val pause: suspend (millis: Long) -> Unit = { delay(it) },
) {
    /** Lo que falle queda pendiente para la próxima vez. */
    suspend fun refresh() {
        try {
            repository.withoutLanguages().chunked(50).forEach { games ->
                val found = findLanguages(games.map { it.steamAppId })
                games.forEach { repository.saveLanguages((found[it.steamAppId] ?: GameLanguages(0)).copy(gameId = it.gameId)) }
                pause(1_600)
            }
        } catch (e: IOException) {
            // Steam no contesta: las traducciones no dependen de él.
        }
        for (info in repository.untranslated().filter { looksEnglish(it.description) }) {
            repository.setSpanish(info, translate(info.description) ?: return)
        }
    }
}

private val english = setOf("the", "and", "of", "to", "in", "with", "your", "you", "is", "for", "from", "an", "on", "by", "this", "are", "it")
private val spanish = setOf("el", "la", "los", "las", "de", "del", "y", "en", "con", "tu", "un", "una", "que", "por", "para", "se", "es")

/** Si hay que traducir el texto. Algunas fichas de Steam y de Wikipedia solo existen en inglés. */
fun looksEnglish(text: String): Boolean {
    val words = text.lowercase().split(Regex("[^\\p{L}]+"))
    val inEnglish = words.count { it in english }
    return inEnglish > 0 && inEnglish > words.count { it in spanish }
}
