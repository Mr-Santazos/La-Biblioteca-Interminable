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

    private val articleLast = Regex(
        "^([^,]+(?:,[^,]+)*?)\\s*,\\s*(the|an?|el|la|los|las|una?|le|les|der|die|das|il)(?=\\s*(?:$|[:(\\[+]|[-–—]\\s))",
        RegexOption.IGNORE_CASE,
    )

    /** «Last Guardian, The» es «The Last Guardian», y «Witcher 3, The: Wild Hunt», «The Witcher 3: Wild Hunt». */
    fun articleFirst(title: String): String {
        val match = articleLast.find(title.trim().replace(trademarks, "")) ?: return title
        val (name, article) = match.destructured
        return "$article $name" + title.trim().replace(trademarks, "").substring(match.range.last + 1)
    }

    fun normalize(title: String): String {
        return normalizeWords(articleFirst(title))
    }

    private fun normalizeWords(title: String): String {
        val words = searchable(title.replace(trademarks, ""))
        val base = words.replace(edition, "").ifBlank { words }
        return base.split(' ').joinToString(" ") { roman[it] ?: it }
            .ifBlank { title.trim().lowercase() }
    }

    /**
     * El título y otros cada vez más cortos, para buscar su carátula: sin la plataforma y sin la edición.
     * No sirven para unir juegos, porque una edición puede ser otro juego.
     */
    fun searchVariants(original: String): List<String> {
        val title = articleFirst(original)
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

    /** Como [core] hasta la 0.14.1, que no entendía los títulos con el artículo al final. */
    fun coreBeforeArticles(title: String): String = strip(normalizeWords(title), listOf(edition, editions, platforms), ::withoutThe)

    /** Como [core] en la 0.14.2, que solo quitaba «The» del principio. */
    fun coreWithArticles(title: String): String = strip(normalize(title), listOf(edition, editions, platforms), ::withoutThe)

    private fun withoutThe(title: String) = title.removePrefix("the ").ifEmpty { title }

    /** Además, sin lo que suele indicar otra versión del juego, como «Remastered». Solo sirve para sugerir. */
    fun looseCore(title: String): String = strip(normalize(title), listOf(edition, editions, platforms, reissues))

    private val buy = Regex("^(?:comprar|buy) ", RegexOption.IGNORE_CASE)
    private const val SHOP =
        "pc|steam|epic games(?: store)?|gog(?:\\.com)?|ubisoft connect|uplay|ea app|battle\\.?net|rockstar(?: games launcher)?|" +
            "microsoft store|windows(?: 1[01])?|xbox(?: one| series x\\W?s| series x)?|ps[45]|playstation [45]|nintendo switch|" +
            "europe|emea|eu|worldwide|north america|united states|row|rest of the world"
    /** Palabras que también pueden acabar un título: solo se quitan entre paréntesis, tras un guion o tras otra de estas. */
    private const val SHOP_WORD = "$SHOP|juego|game|key|clave|global|switch|mac|origin|europa|españa|spain|&|and|y"
    private val shopEnding = Regex(
        "(?:\\s+(?:$SHOP)|\\s*[(\\[](?:$SHOP_WORD)[)\\]]|\\s+[-–—|]\\s*(?:$SHOP_WORD))$",
        RegexOption.IGNORE_CASE,
    )
    private val nextShopEnding = Regex("(?:${shopEnding.pattern}|\\s+(?:$SHOP_WORD|[-–—|]))$", RegexOption.IGNORE_CASE)

    /** El título sin lo que añade una tienda de claves: «Elden Ring - PC (Steam) Europe» es «Elden Ring». */
    fun withoutShop(title: String): String {
        val whole = title.trim().replace(buy, "")
        var current = whole.replace(shopEnding, "")
        if (current == whole) return whole
        while (true) {
            val next = current.replace(nextShopEnding, "")
            if (next == current) return current.trim().ifEmpty { whole }
            current = next
        }
    }

    // Con una sola palabra detrás se queda: «La Mulana» o «El Shaddai».
    private val leadingArticle = Regex("^(?:the |(?:an?|el|la|los|las|una?) (?=\\S+ \\S))")

    /** Un título ya reducido, sin el artículo del principio, que unas tiendas escriben y otras no. */
    fun withoutArticle(normalized: String): String = normalized.replace(leadingArticle, "").ifEmpty { normalized }

    private fun strip(title: String, endings: List<Regex>, unarticled: (String) -> String = ::withoutArticle): String {
        var current = title
        while (true) {
            val next = endings.fold(current) { text, ending -> text.replace(ending, "") }.trim()
            if (next.isEmpty() || next == current) return unarticled(current)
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
