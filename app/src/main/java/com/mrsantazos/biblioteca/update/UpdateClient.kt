package com.mrsantazos.biblioteca.update

import com.mrsantazos.biblioteca.stores.HttpStatusException
import com.mrsantazos.biblioteca.stores.StoreException
import com.mrsantazos.biblioteca.stores.fetchJson
import com.mrsantazos.biblioteca.stores.get
import com.mrsantazos.biblioteca.stores.items
import com.mrsantazos.biblioteca.stores.text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

data class Update(val version: String, val notes: String, val apkUrl: String, val sha256: String)

/** Busca y descarga versiones nuevas de las publicadas en GitHub. */
class UpdateClient(
    private val http: OkHttpClient,
    private val currentVersion: String,
    private val apiUrl: String = "https://api.github.com/repos/Mr-Santazos/La-Biblioteca-Interminable",
) {
    /** Nulo si ya se tiene la última. */
    suspend fun check(): Update? {
        val release = try {
            http.fetchJson(Request.Builder().url("$apiUrl/releases/latest").build())
        } catch (e: HttpStatusException) {
            if (e.code == 404) return null // Aún no hay ninguna publicada, o el repositorio es privado.
            throw e
        }
        val version = release["tag_name"].text.removePrefix("v")
        val apk = release["assets"].items.find { it["name"].text.endsWith(".apk") }
        if (apk == null || !isNewer(version, currentVersion)) return null
        return Update(
            version = version,
            notes = release["body"].text.trim(),
            apkUrl = apk["url"].text,
            sha256 = apk["digest"].text.removePrefix("sha256:"),
        )
    }

    suspend fun download(update: Update, target: File, onProgress: (Float) -> Unit) = runInterruptible(Dispatchers.IO) {
        val request = Request.Builder().url(update.apkUrl).header("Accept", "application/octet-stream").build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HttpStatusException(response.code, request.url.host)
            val total = response.body.contentLength()
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            target.outputStream().use { output ->
                response.body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        done += read
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (update.sha256.isNotEmpty() && actual != update.sha256) {
                target.delete()
                throw StoreException("La descarga ha llegado dañada. Inténtalo otra vez")
            }
        }
    }

    companion object {
        fun isNewer(candidate: String, current: String): Boolean {
            fun parts(version: String): List<Int>? = version.split('.').map { it.toIntOrNull() ?: return null }
            val new = parts(candidate) ?: return false
            val old = parts(current) ?: return false
            for (i in 0 until maxOf(new.size, old.size)) {
                val difference = new.getOrElse(i) { 0 } - old.getOrElse(i) { 0 }
                if (difference != 0) return difference > 0
            }
            return false
        }
    }
}
