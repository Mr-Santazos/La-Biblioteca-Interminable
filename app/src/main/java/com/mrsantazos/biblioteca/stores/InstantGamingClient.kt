package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.TitleNormalizer
import com.mrsantazos.biblioteca.data.Wish
import com.mrsantazos.biblioteca.data.WishSource
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.roundToInt

/**
 * Lista de deseos de Instant Gaming. No tiene API: los juegos se leen de su página, abierta por el usuario, y los
 * precios, de los resultados que lleva dentro su buscador.
 */
class InstantGamingClient(
    private val http: OkHttpClient,
    private val baseUrl: String = "https://www.instant-gaming.com",
    private val pause: suspend (millis: Long) -> Unit = { delay(it) },
) {
    /** Entiende lo que devuelve [READ_SCRIPT]. */
    fun parse(result: String): List<Wish> = parseJson(result, "Instant Gaming").items.mapNotNull { item ->
        val id = item["id"].text
        val title = item["title"].text.trim()
        if (id.isEmpty() || title.isEmpty()) return@mapNotNull null
        Wish(
            source = WishSource.INSTANT_GAMING,
            externalId = id,
            title = title,
            url = item["url"].text,
            coverUrl = item["cover"].text.takeIf { it.startsWith("https:") },
            price = cents(item["price"]),
        )
    }

    /** Los mismos juegos con el precio de ahora. Los que no aparezcan en el buscador conservan el anterior. */
    suspend fun refresh(wishes: List<Wish>): List<Wish> = wishes.mapIndexed { index, wish ->
        if (index > 0) pause(1_500)
        val hit = search(TitleNormalizer.searchable(TitleNormalizer.withoutShop(wish.title))).find { it["prod_id"].text == wish.externalId }
        if (hit == null) {
            wish
        } else {
            val price = cents(hit["price_eur"]) ?: cents(hit["price"])
            wish.copy(
                price = price.takeIf { hit["has_stock"].text !in setOf("false", "0") },
                fullPrice = cents(hit["retail"]) ?: price,
            )
        }
    }

    private suspend fun search(text: String): List<JsonElement> {
        val url = "$baseUrl/es/search/".toHttpUrl().newBuilder().addQueryParameter("query", text).build()
        val html = http.fetchText(Request.Builder().url(url).build())
        val start = html.indexOf(RESULTS).takeIf { it >= 0 }
            ?: throw StoreException("Instant Gaming ha cambiado su buscador y no se pueden leer los precios")
        return parseJson(firstObject(html, start + RESULTS.length), "Instant Gaming")["hits"].items
    }

    /** El objeto JSON que empieza en [start], sin lo que venga detrás. */
    private fun firstObject(text: String, start: Int): String {
        var depth = 0
        var quoted = false
        var index = start
        while (index < text.length) {
            when (val char = text[index]) {
                '\\' -> if (quoted) index++
                '"' -> quoted = !quoted
                '{', '}' -> if (!quoted) {
                    depth += if (char == '{') 1 else -1
                    if (depth == 0) return text.substring(start, index + 1)
                }
            }
            index++
        }
        return ""
    }

    private fun cents(value: JsonElement?): Int? =
        value.text.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }?.let { (it * 100).roundToInt() }

    companion object {
        const val WISHLIST_URL = "https://www.instant-gaming.com/es/wishlist/"
        private const val RESULTS = "window.searchResults = "

        /**
         * Lee los juegos de la página de la lista. Se fija en los enlaces («/es/123-comprar-…/») y en el precio que
         * hay junto a cada uno, y no solo en los nombres de las clases, que pueden cambiar.
         */
        val READ_SCRIPT = """
            (function () {
              function id(a) {
                var m = /\/(\d+)-[^\/?#]+\/?$/.exec(a.pathname);
                return m && /instant-gaming\.com$/.test(a.hostname) ? m[1] : null;
              }
              function links(e) {
                return Array.from(e.querySelectorAll('a[href]')).filter(function (a) {
                  return id(a) && !a.closest('header, nav, footer');
                });
              }
              function ids(e) { return new Set(links(e).map(id)); }
              // Con espacios entre elementos, para que «FC 27» y «40 €» no se lean como «2740 €».
              function words(e) {
                var walker = document.createTreeWalker(e, NodeFilter.SHOW_TEXT), all = [];
                while (walker.nextNode()) all.push(walker.currentNode.nodeValue);
                return all.join(' ');
              }
              var root = document.querySelector('main') || document.body, most = 1;
              document.body.querySelectorAll('[class*="wish" i], [id*="wish" i]').forEach(function (e) {
                var n = ids(e).size;
                if (n > most) { most = n; root = e; }
              });
              var found = {};
              links(root).forEach(function (a) {
                var key = id(a);
                if (found[key]) return;
                var box = a;
                while (box !== root && box.parentElement !== root && ids(box.parentElement).size === 1) box = box.parentElement;
                var title = '';
                ['.title', '.name', '.text'].forEach(function (s) {
                  var e = box.querySelector(s);
                  if (!title && e && !/€/.test(e.textContent)) title = e.textContent.replace(/\s+/g, ' ').trim();
                });
                var image = box.querySelector('img');
                title = title || (image && image.alt) || a.title || a.pathname.replace(/.*\/\d+-|\/$/g, '').replace(/-/g, ' ');
                var prices = [], match, price = /(\d+(?:[.,]\d{1,2})?)\s*€|€\s*(\d+(?:[.,]\d{1,2})?)/g;
                while ((match = price.exec(words(box)))) prices.push(parseFloat((match[1] || match[2]).replace(',', '.')));
                found[key] = {
                  id: key, title: title, url: a.href,
                  cover: image ? (image.getAttribute('data-src') || image.currentSrc || image.src) : '',
                  price: prices.length ? Math.min.apply(null, prices) : null
                };
              });
              return JSON.stringify(Object.values(found));
            })()
        """.trimIndent()
    }
}
