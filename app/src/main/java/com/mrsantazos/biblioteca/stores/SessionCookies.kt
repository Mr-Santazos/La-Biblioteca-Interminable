package com.mrsantazos.biblioteca.stores

import android.webkit.CookieManager
import android.webkit.WebStorage
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/** Cookies de las sesiones iniciadas en la web de cada tienda. */
interface SessionCookies {
    fun get(url: String): String?
    fun clear(urls: List<String>)
}

/** Comparte las cookies entre el navegador integrado y las peticiones de la aplicación. */
class WebViewCookies : SessionCookies, CookieJar {
    private val manager by lazy { CookieManager.getInstance() }

    override fun get(url: String): String? = manager.getCookie(url)

    override fun clear(urls: List<String>) {
        for (url in urls) {
            val host = url.substringAfter("://").substringBefore('/')
            // Las cookies de una ruta solo se ven, y solo se borran, desde ella.
            val paths = setOf("/", "/" + url.substringAfter("://").substringAfter('/', ""))
            WebStorage.getInstance().deleteOrigin("https://$host")
            val names = get(url).orEmpty().split(';').map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }
            // No se sabe en qué dominio se creó cada una, así que se caducan en todos los posibles.
            val domains = generateSequence(host) { it.substringAfter('.', "") }.takeWhile { '.' in it }
            for (name in names) {
                for (path in paths) {
                    manager.setCookie(url, "$name=; Max-Age=0; Path=$path; Secure")
                    domains.forEach { manager.setCookie(url, "$name=; Max-Age=0; Path=$path; Domain=$it; Secure") }
                }
            }
        }
        manager.flush()
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> =
        get(url.toString()).orEmpty().split("; ").mapNotNull { Cookie.parse(url, it) }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        cookies.forEach { manager.setCookie(url.toString(), it.toString()) }
        manager.flush()
    }
}
