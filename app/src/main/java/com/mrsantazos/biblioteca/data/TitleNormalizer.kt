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

    private val brackets = Regex("\\s*[(\\[][^)\\]]*[)\\]]")
    private const val PLATFORM =
        "(?:windows(?: 1[01])?|pc|ps[345]|playstation [345]|xbox(?: one| 360| series x s| series x)?|nintendo switch|switch)"
    private val platforms = Regex(" (?:(?:for|para) )?$PLATFORM(?: (?:and )?$PLATFORM)*(?: (?:edition|version))?$")
    private val anyEdition = Regex(" (?:\\w+ edition|edicion \\w+|(?:cross gen )?bundle|remastered|directors cut)$")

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

    /**
     * El título y otros cada vez más cortos, para buscar su carátula: sin la plataforma y sin la edición.
     * No sirven para unir juegos, porque una edición puede ser otro juego.
     */
    fun searchVariants(title: String): List<String> {
        val full = searchable(title.replace(trademarks, ""))
        val plain = searchable(title.replace(trademarks, "").replace(brackets, "")).replace(platforms, "")
        return listOf(full, plain, plain.replace(edition, ""), plain.replace(anyEdition, ""))
            .filter { it.isNotBlank() }.distinct()
    }

    private val editions = Regex(
        " (?:the )?(?:" +
            "(?:(?:game of the year|goty|digital deluxe|super deluxe|(?:\\d+(?:th|st|nd|rd) )?anniversary|\\w+) edition)|" +
            "edicion (?:juego del ano|\\w+)|(?:\\d+(?:th|st|nd|rd) )anniversary|directors cut|enhanced|" +
            "(?:in |for |para )?(?:vr|psvr2?|oculus(?: rift| quest)?|meta quest|htc vive)(?: (?:edition|version|mode))?" +
            ")$",
    )
    private val reissues = Regex(
        " (?:remastered|remaster|remasterizado|remake|redux|hd|classic|original|collection|coleccion|(?:cross gen )?bundle)$",
    )

    /** El título sin ediciones, plataformas ni «VR»: para reconocer el mismo juego vendido de varias formas. */
    fun core(title: String): String = strip(normalize(title), listOf(edition, editions, platforms))

    /** Además, sin lo que suele indicar otra versión del juego, como «Remastered». Solo sirve para sugerir. */
    fun looseCore(title: String): String = strip(normalize(title), listOf(edition, editions, platforms, reissues))

    private fun strip(title: String, endings: List<Regex>): String {
        var current = title
        while (true) {
            val next = endings.fold(current) { text, ending -> text.replace(ending, "") }.trim()
            if (next.isEmpty() || next == current) return current.removePrefix("the ").ifEmpty { current }
            current = next
        }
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
