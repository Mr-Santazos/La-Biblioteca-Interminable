package com.mrsantazos.biblioteca.data

import java.text.Normalizer

/**
 * Reduce un título a una clave comparable entre tiendas.
 *
 * Quita marcas, acentos, puntuación y las coletillas de edición que venden el mismo juego.
 * "Definitive", "Remastered" o "Enhanced" se conservan porque suelen ser juegos distintos.
 */
object TitleNormalizer {
    private val trademarks = Regex("[™®©]|\\((?:tm|r|c)\\)", RegexOption.IGNORE_CASE)
    private val accents = Regex("\\p{Mn}+")
    private val apostrophes = Regex("['’‘`´]")
    private val separators = Regex("[^\\p{L}\\p{N}]+")
    private val edition = Regex(
        " (?:the )?(?:(?:game of the year|goty|complete|standard|digital deluxe|deluxe|gold|ultimate|premium)" +
            "(?: edition)?|edicion (?:estandar|deluxe|completa|oro|premium))$",
    )

    // Se omite el 1 (la "I" puede ser una palabra) y el 10 (la "X" suele ser parte del nombre).
    private val roman = mapOf(
        "ii" to "2", "iii" to "3", "iv" to "4", "v" to "5", "vi" to "6", "vii" to "7",
        "viii" to "8", "ix" to "9", "xi" to "11", "xii" to "12", "xiii" to "13",
        "xiv" to "14", "xv" to "15", "xvi" to "16",
    )

    fun normalize(title: String): String {
        val words = searchable(title.replace(trademarks, ""))
        val base = words.replace(edition, "").ifBlank { words }
        return base.split(' ').joinToString(" ") { roman[it] ?: it }
            .ifBlank { title.trim().lowercase() }
    }

    /** Minúsculas, sin acentos ni puntuación: para el buscador. */
    fun searchable(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(accents, "")
            .replace(apostrophes, "")
            .lowercase()
            .replace("&", " and ")
            .replace(separators, " ")
            .trim()
}
