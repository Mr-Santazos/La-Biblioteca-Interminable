package com.mrsantazos.biblioteca.scan

import com.mrsantazos.biblioteca.info.getPublic
import com.mrsantazos.biblioteca.stores.HttpStatusException
import com.mrsantazos.biblioteca.stores.get
import com.mrsantazos.biblioteca.stores.items
import com.mrsantazos.biblioteca.stores.text
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import java.io.IOException

/** Se han gastado las consultas gratuitas del día. */
class BarcodeLimitException : IOException("Hoy no se pueden buscar más códigos")

/**
 * Busca a qué producto corresponde un código de barras, en Open Products Facts y en UPCitemdb.
 *
 * Ninguna pide clave. La segunda conoce más juegos, pero solo admite 6 consultas por minuto y 100 al día.
 */
class BarcodeClient(
    private val http: OkHttpClient,
    private val openUrl: String = "https://world.openproductsfacts.org",
    private val upcUrl: String = "https://api.upcitemdb.com",
    private val now: () -> Long = System::currentTimeMillis,
    private val pause: suspend (millis: Long) -> Unit = { delay(it) },
) {
    private val turn = Mutex()
    private var next = 0L
    private var limitedUntil = 0L

    /** Nulo si ninguna lo conoce. */
    internal suspend fun find(code: String): BoxTitle? {
        val open = try {
            openProducts(code)
        } catch (e: IOException) {
            null
        }
        return (open ?: upcItem(code))?.let(BoxTitle::parse)?.takeIf { it.title.isNotEmpty() }
    }

    private suspend fun openProducts(code: String): String? = orNullIfUnknown {
        val product = http.getPublic("$openUrl/api/v2/product/$code.json") {
            addQueryParameter("fields", "product_name,product_name_es,product_name_en")
        }["product"]
        listOf("product_name_es", "product_name", "product_name_en").map { product[it].text.trim() }
            // Hay fichas a medias que solo dicen «game».
            .find { it.length > 1 && BoxTitle.parse(it).title.lowercase() !in listOf("", "game", "juego", "jeu") }
    }

    private suspend fun upcItem(code: String): String? = turn.withLock {
        repeat(2) { attempt ->
            if (now() < limitedUntil) throw BarcodeLimitException()
            (next - now()).takeIf { it > 0 }?.let { pause(it) }
            next = now() + INTERVAL
            try {
                return orNullIfUnknown {
                    http.getPublic("$upcUrl/prod/trial/lookup") {
                        // Los códigos americanos tienen 12 cifras.
                        addQueryParameter("upc", if (code.length == 13) code.removePrefix("0") else code)
                    }["items"].items.firstOrNull()["title"].text.ifBlank { null }
                }
            } catch (e: HttpStatusException) {
                if (e.code != 429) throw e
                if ("TOO_FAST" !in e.body || attempt == 1) {
                    limitedUntil = now() + (e.retryAfterSeconds ?: 3_600) * 1_000
                    throw BarcodeLimitException()
                }
                pause(INTERVAL)
            }
        }
        null
    }

    private suspend fun orNullIfUnknown(question: suspend () -> String?): String? = try {
        question()
    } catch (e: HttpStatusException) {
        if (e.code == 404 || e.code == 400) null else throw e
    }

    companion object {
        private const val INTERVAL = 10_000L

        /** El código con 13 cifras, o nulo si no es de un producto o está mal leído. */
        fun normalize(raw: String): String? {
            val code = raw.trim().padStart(13, '0')
            if (code.length != 13 || raw.trim().length < 12 || !code.all(Char::isDigit)) return null
            val sum = code.dropLast(1).mapIndexed { index, digit -> digit.digitToInt() * if (index % 2 == 0) 1 else 3 }.sum()
            return code.takeIf { (10 - sum % 10) % 10 == code.last().digitToInt() }
        }
    }
}
