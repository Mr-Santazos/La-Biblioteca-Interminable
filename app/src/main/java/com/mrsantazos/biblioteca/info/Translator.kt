package com.mrsantazos.biblioteca.info

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKitException
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Traduce del inglés al castellano en el propio móvil. La primera vez descarga los idiomas, unos 30 MB. */
class Translator {
    private val translator by lazy {
        Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.SPANISH)
                .build(),
        )
    }

    /** Nulo si no se han podido descargar los idiomas. */
    suspend fun toSpanish(text: String): String? = try {
        translator.downloadModelIfNeeded().await()
        translator.translate(text).await()
    } catch (e: MlKitException) {
        null
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { continuation ->
        addOnSuccessListener { continuation.resume(it) }
        addOnFailureListener { continuation.resumeWithException(it) }
    }
}
