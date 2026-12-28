package com.mrsantazos.biblioteca.info

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.webkit.WebSettings
import com.mrsantazos.biblioteca.stores.StoreException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Base64
import java.util.UUID

/** Las carátulas que pone el usuario. Se copian, para no depender de que la foto o la web sigan ahí. */
class CoverFiles(
    private val context: Context,
    private val http: OkHttpClient,
    private val userAgent: () -> String = { WebSettings.getDefaultUserAgent(context) },
) {
    private val folder get() = context.filesDir.resolve("own_covers")

    /** Copia una foto del móvil y devuelve su nueva dirección. */
    suspend fun fromDevice(uri: Uri): String = withContext(Dispatchers.IO) {
        try {
            save(ImageDecoder.createSource(context.contentResolver, uri))
        } catch (e: SecurityException) {
            throw StoreException("No se ha podido leer esa foto.")
        }
    }

    /** Copia una imagen de una web. Puede venir dentro de la propia dirección (data:). */
    suspend fun fromWeb(url: String): String = withContext(Dispatchers.IO) {
        val bytes = if (url.startsWith("data:")) embedded(url) else download(url)
        save(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))
    }

    private fun embedded(url: String): ByteArray = try {
        if (!url.substringBefore(',').endsWith(";base64")) throw StoreException(UNREADABLE)
        Base64.getMimeDecoder().decode(Uri.decode(url.substringAfter(',')))
    } catch (e: IllegalArgumentException) {
        throw StoreException(UNREADABLE)
    }

    private fun download(url: String): ByteArray {
        val address = url.toHttpUrlOrNull() ?: throw StoreException(UNREADABLE)
        // Muchas webs solo dan sus imágenes a un navegador.
        val request = Request.Builder().url(address).header("User-Agent", userAgent()).build()
        return http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw StoreException("Esa web no deja descargar la imagen. Prueba con otra.")
            val source = response.body.source()
            if (source.request(MAX_BYTES + 1)) throw StoreException("La imagen pesa demasiado. Prueba con otra.")
            source.readByteArray()
        }
    }

    private fun save(source: ImageDecoder.Source): String {
        val bitmap = try {
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val scale = minOf(1f, MAX_WIDTH / info.size.width, MAX_HEIGHT / info.size.height)
                decoder.setTargetSize(
                    (info.size.width * scale).toInt().coerceAtLeast(1),
                    (info.size.height * scale).toInt().coerceAtLeast(1),
                )
            }
        } catch (e: IOException) {
            throw StoreException(UNREADABLE)
        }
        folder.mkdirs()
        val file = folder.resolve("${UUID.randomUUID()}.webp")
        @Suppress("DEPRECATION") // WEBP_LOSSY pide Android 11.
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.WEBP, 90, it) }
        return Uri.fromFile(file).toString()
    }

    private companion object {
        const val MAX_BYTES = 25L * 1024 * 1024
        const val MAX_WIDTH = 900f
        const val MAX_HEIGHT = 1350f
        const val UNREADABLE = "No se puede abrir esa imagen. Prueba con otra."
    }
}
