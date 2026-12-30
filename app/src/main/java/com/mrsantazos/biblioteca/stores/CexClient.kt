package com.mrsantazos.biblioteca.stores

import com.mrsantazos.biblioteca.data.Wish
import com.mrsantazos.biblioteca.data.WishSource
import com.mrsantazos.biblioteca.scan.BoxTitle
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.roundToInt

/**
 * Lista de deseos de CeX, la tienda de segunda mano. Los juegos se leen de su página, abierta por el usuario, y los
 * precios, de la ficha pública de cada producto. No es una API oficial: puede cambiar o dejar de contestar.
 */
class CexClient(
    private val http: OkHttpClient,
    private val apiUrl: String = "https://wss2.cex.es.webuy.io",
    private val pause: suspend (millis: Long) -> Unit = { delay(it) },
) {
    /** Entiende lo que devuelve [READ_SCRIPT]. */
    fun parse(result: String): List<Wish> = parseJson(result, "CeX").items.mapNotNull { item ->
        val id = item["id"].text
        val name = item["title"].text.trim()
        if (id.isEmpty() || name.isEmpty()) return@mapNotNull null
        val category = item["category"].text.replace(blanks, " ").trim()
        val console = BoxTitle.platformIn(category).ifEmpty { BoxTitle.platformIn(name) }
        val accessory = notGame.containsMatchIn(category)
        Wish(
            source = WishSource.CEX,
            externalId = id,
            // De un mando no se quita la consola: «Nintendo Wii Oficial Nunchuk» es su nombre.
            title = if (accessory) name else BoxTitle.parse(withoutCondition(name)).title.ifEmpty { name },
            url = item["url"].text.ifEmpty { "$SITE/product-detail?id=$id" },
            coverUrl = item["cover"].text.takeIf { it.startsWith("https:") },
            price = cents(item["price"]),
            platform = listOf(console, if (accessory) "accesorio" else "").filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { null },
        )
    }

    /** Los mismos juegos con el precio de ahora; sin precio si están agotados. Los que ya no existan se quedan igual. */
    suspend fun refresh(wishes: List<Wish>): List<Wish> = wishes.mapIndexed { index, wish ->
        if (index > 0) pause(1_500)
        val answer = try {
            http.fetchJson(Request.Builder().url("$apiUrl/v3/boxes/${wish.externalId}/detail").build())
        } catch (e: HttpStatusException) {
            when (e.code) {
                404 -> null
                401, 403, 429 -> throw StoreException("CeX no deja consultar los precios. Vuelve a importar tu lista para verlos al día")
                else -> throw e
            }
        }
        val box = answer["response"]["data"]["boxDetails"].items.firstOrNull() ?: return@mapIndexed wish
        val price = cents(box["sellPrice"]).takeIf { box["outOfStock"].text !in setOf("1", "true") }
        wish.copy(price = price)
    }

    /** «Super Mario World, Con Caja» es «Super Mario World»: detrás de la última coma va el estado. */
    private fun withoutCondition(name: String): String {
        var current = name
        while (true) current = current.replace(condition, "").also { if (it == current) return it }
    }

    private fun cents(value: JsonElement?): Int? =
        value.text.toDoubleOrNull()?.takeIf { it > 0 }?.let { (it * 100).roundToInt() }

    companion object {
        const val SITE = "https://es.webuy.com"
        // En la dirección de la imagen, los espacios de «Wii U Juegos» pueden ir escritos de otra forma.
        private val blanks = Regex("(?:%20|[\\s\\u00a0_+-])+")
        private val notGame = Regex("\\b(?:accesorios?|accessories|mandos?|controllers?|consolas?|consoles?|hardware)\\b", RegexOption.IGNORE_CASE)
        private val condition = Regex(
            "[,\\s]\\s*\\(?\\d+ dis(?:cos?|cs?|ks?)\\)?\\s*$|,\\s*(?:(?:con|sin|with|without|no|\\+)\\s+[^,]+|(?:un)?boxed|mint|discounted|precintado|cartucho|[ABC])\\s*$",
            RegexOption.IGNORE_CASE,
        )

        /**
         * Lee los productos de la página: el número va en el enlace («product-detail?id=…») o, si la lista no usa
         * enlaces, en el nombre de la imagen. De los precios vale el de venta, no lo que CeX paga por el juego.
         */
        val READ_SCRIPT = """
            (function () {
              var picture = /\/product_images\/([^\/]+)\/([^\/]+)\/([^\/?]+?)_[a-z]+\.\w+/i;
              function source(i) {
                return [i.getAttribute('data-src'), i.currentSrc, i.src].filter(function (s) { return s && !/^data:/.test(s); })[0] || '';
              }
              function link(a) {
                return /(^|\.)webuy\.com$/.test(a.hostname) && /product-?detail/i.test(a.pathname)
                  ? new URL(a.href).searchParams.get('id') : null;
              }
              function image(i) { var m = picture.exec(decodeURIComponent(source(i))); return m && m[3]; }
              function all(e, tag, key) {
                return Array.from(e.querySelectorAll(tag)).filter(function (n) {
                  return key(n) && !n.closest('header, nav, footer');
                });
              }
              var root = document.querySelector('main') || document.body;
              if (!all(root, 'a[href]', link).length && !all(root, 'img', image).length) root = document.body;
              var useLinks = all(root, 'a[href]', link).length > 0;
              var tag = useLinks ? 'a[href]' : 'img', key = useLinks ? link : image;
              function ids(e) { return new Set(all(e, tag, key).map(key)); }
              var most = 0;
              Array.from(root.querySelectorAll('[class*="wish" i], [id*="wish" i]')).forEach(function (e) {
                var n = ids(e).size;
                // El contenedor de la lista, y no el botón de deseos de cada producto.
                if (n > 1 && n > most) { most = n; root = e; }
              });
              // Con espacios entre elementos, para que «FC 27» y «40 €» no se lean como «2740 €».
              function words(e) {
                var walker = document.createTreeWalker(e, NodeFilter.SHOW_TEXT), found = [];
                while (walker.nextNode()) {
                  if (!walker.currentNode.parentElement.closest('del, s, strike, script, style')) found.push(walker.currentNode.nodeValue);
                }
                return found.join(' ').replace(/\s+/g, ' ').trim();
              }
              function prices(text) {
                var found = [], match, price = /(\d+(?:[.,]\d{1,2})?)\s*€|€\s*(\d+(?:[.,]\d{1,2})?)/g;
                while ((match = price.exec(text))) found.push(parseFloat((match[1] || match[2]).replace(',', '.')));
                return found;
              }
              var games = {};
              all(root, tag, key).forEach(function (n) {
                var id = key(n);
                if (games[id]) return;
                var box = n;
                while (box !== root && box.parentElement !== root && ids(box.parentElement).size === 1) box = box.parentElement;
                // Encima de la carátula puede ir la chapa de la garantía.
                var imgs = box.matches('img') ? [box] : Array.from(box.querySelectorAll('img'));
                var img = imgs.filter(image)[0] || imgs.sort(function (a, b) {
                  return b.clientWidth * b.clientHeight - a.clientWidth * a.clientHeight;
                })[0];
                var path = img && picture.exec(decodeURIComponent(source(img)));
                var query = useLinks ? new URL(n.href).searchParams : new URLSearchParams();
                // En la tarjeta van la valoración, la categoría («Wii U Juegos»), el título y el precio.
                var kind = /(^|\s)(juegos|videojuegos|games|software|accesorios|accessories|mandos|controllers|consolas|consoles|hardware)$/i;
                var lines = [];
                Array.from(box.querySelectorAll('*')).forEach(function (e) {
                  var own = Array.from(e.childNodes).some(function (c) { return c.nodeType === 3 && c.nodeValue.trim(); });
                  var text = own && !e.closest('script, style, button') ? words(e) : '';
                  if (text && !/€/.test(text) && !/^[\d.,\s()]+$/.test(text)) lines.push(text);
                });
                var at = lines.findIndex(function (l) { return kind.test(l); });
                var label = at >= 0 ? lines[at] : '';
                var title = lines.slice(at + 1).filter(function (l) { return at >= 0 && l !== label; })[0] || '';
                ['.card-title', '[class*="title" i]', '[class*="name" i]', 'h2, h3, h4, h5'].forEach(function (s) {
                  Array.from(box.querySelectorAll(s)).forEach(function (e) {
                    var text = words(e);
                    if (!title && text && text !== label && !/€/.test(text)) title = text;
                  });
                });
                title = title || query.get('title') || (img && img.alt) || (useLinks && words(n)) || '';
                var main = box.querySelector('.product-main-price, [class*="main-price" i], [class*="sell-price" i], [class*="sellprice" i]');
                var text = words(box), found = main ? prices(words(main)) : [];
                if (!found.length) found = prices(text);
                var sold = /agotad|sin stock|out of stock|no disponible/i.test(text);
                games[id] = {
                  id: id, title: title, url: useLinks ? n.href : '',
                  category: label || query.get('categoryName') || (path && path[2]) || text.replace(title, ' '),
                  cover: img ? source(img) : '',
                  // El de venta siempre es mayor que lo que pagan por el juego.
                  price: found.length && !sold ? Math.max.apply(null, found) : null
                };
              });
              return JSON.stringify(Object.values(games));
            })()
        """.trimIndent()

        /** Pulsa el botón de la página siguiente. Devuelve si lo ha encontrado. */
        val NEXT_SCRIPT = """
            (function () {
              var buttons = Array.from(document.querySelectorAll('a, button, [role="button"], li')).filter(function (e) {
                return e.getClientRects().length && !e.disabled && e.getAttribute('aria-disabled') !== 'true' &&
                  !(e.matches('li') && e.querySelector('a, button')) && !e.closest('.disabled, header, nav[class*="menu" i], ' +
                    '[class*="carousel" i], [class*="swiper" i], [class*="slick" i], [class*="slider" i]');
              });
              function text(e) { return e.textContent.trim(); }
              function named(pattern) {
                return buttons.filter(function (e) {
                  return pattern.test(text(e)) || pattern.test((e.getAttribute('aria-label') || e.title || '').trim());
                })[0];
              }
              function paging(e) { return e.closest('[class*="pagin" i], [class*="pager" i], [aria-label*="pagin" i]'); }
              function following() {
                var numbers = buttons.filter(function (e) { return paging(e) && /^\d+$/.test(text(e)); });
                var current = Array.from(document.querySelectorAll('[aria-current], .active, .selected, [class*="current" i]'))
                  .filter(function (e) { return paging(e) && /^\d+$/.test(text(e)); })[0];
                return current && numbers.filter(function (e) { return +text(e) === +text(current) + 1; })[0];
              }
              // Los números seguidos («1 2 3 … 13») y, a la derecha del último, la flecha, que no lleva texto.
              function arrow() {
                var numbers = Array.from(document.querySelectorAll('body *')).filter(function (e) {
                  return !e.children.length && /^\d+$/.test(text(e)) && e.getClientRects().length && !e.closest('header');
                });
                var row = null;
                numbers.some(function (n) {
                  for (var box = n.parentElement; box && box !== document.body; box = box.parentElement) {
                    if (!/^[\d\s.…‹›<>«»]+$/.test(box.textContent)) break;
                    var inside = numbers.filter(function (o) { return box.contains(o); }).map(function (o) { return +text(o); });
                    if (inside.some(function (v, i) { return inside[i + 1] === v + 1; })) row = box;
                  }
                  return row;
                });
                if (!row) return null;
                var last = numbers.filter(function (n) { return row.contains(n); }).pop(), place = last.getBoundingClientRect();
                return Array.from(row.querySelectorAll('*')).filter(function (e) {
                  var r = e.getBoundingClientRect(), middle = (r.top + r.bottom) / 2;
                  return r.width && r.left >= place.right - 1 && middle > place.top && middle < place.bottom &&
                    !e.disabled && e.getAttribute('aria-disabled') !== 'true' && !e.closest('.disabled');
                })[0];
              }
              var next = arrow() || named(/^[›>→]$/) || named(/^(p[áa]gina )?siguiente( p[áa]gina)?$/i) ||
                named(/^(go to )?next( page)?$/i) || following() ||
                buttons.filter(function (e) { return paging(e) && /(^|[\s_-])next/i.test(String(e.className)); })[0] ||
                named(/^(cargar|mostrar) m[áa]s$/i);
              if (next) {
                // Si es un dibujo, se pulsa el botón que lo contiene. Un «svg» no tiene «click()».
                next = next.closest('a, button, [role="button"]') || next;
                next.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true, view: window }));
              }
              return String(!!next);
            })()
        """.trimIndent()
    }
}
